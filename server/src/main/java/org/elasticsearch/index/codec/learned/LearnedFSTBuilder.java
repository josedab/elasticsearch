/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.codec.learned;

import org.apache.lucene.util.BytesRef;
import org.apache.lucene.util.fst.FST;
import org.elasticsearch.index.codec.learned.RMIModelTrainer.TermOffsetPair;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Builder for creating LearnedFST instances.
 *
 * This class orchestrates the training and construction of learned index structures:
 * 1. Samples terms from the full term list for training
 * 2. Trains a root model (layer-0) that routes to layer-1 models
 * 3. Partitions terms into regions based on root model predictions
 * 4. Trains specialized layer-1 models for each region
 * 5. Constructs the final LearnedFST
 *
 * Based on "The Case for Learned Index Structures" (Kraska et al., 2018)
 */
public class LearnedFSTBuilder {

    /** Default number of training samples */
    public static final int DEFAULT_TRAINING_SAMPLES = 10000;

    /** Default number of layer-1 models */
    public static final int DEFAULT_NUM_LAYER1_MODELS = 100;

    /** Default search window size */
    public static final int DEFAULT_WINDOW_SIZE = 100;

    private int numTrainingSamples = DEFAULT_TRAINING_SAMPLES;
    private int numLayer1Models = DEFAULT_NUM_LAYER1_MODELS;
    private int windowSize = DEFAULT_WINDOW_SIZE;
    private FST<BytesRef> fallbackFST = null;
    private Random random = new Random(42); // Fixed seed for reproducibility

    /**
     * Sets the number of training samples to use.
     *
     * More samples generally lead to better accuracy but increase build time.
     *
     * @param numTrainingSamples the number of samples (must be positive)
     * @return this builder
     */
    public LearnedFSTBuilder setNumTrainingSamples(int numTrainingSamples) {
        if (numTrainingSamples <= 0) {
            throw new IllegalArgumentException("Number of training samples must be positive");
        }
        this.numTrainingSamples = numTrainingSamples;
        return this;
    }

    /**
     * Sets the number of layer-1 models.
     *
     * More models allow for finer-grained specialization but increase memory usage.
     *
     * @param numLayer1Models the number of layer-1 models (must be positive)
     * @return this builder
     */
    public LearnedFSTBuilder setNumLayer1Models(int numLayer1Models) {
        if (numLayer1Models <= 0) {
            throw new IllegalArgumentException("Number of layer-1 models must be positive");
        }
        this.numLayer1Models = numLayer1Models;
        return this;
    }

    /**
     * Sets the search window size around predictions.
     *
     * Larger windows are more forgiving of prediction errors but slower.
     *
     * @param windowSize the window size (must be positive)
     * @return this builder
     */
    public LearnedFSTBuilder setWindowSize(int windowSize) {
        if (windowSize <= 0) {
            throw new IllegalArgumentException("Window size must be positive");
        }
        this.windowSize = windowSize;
        return this;
    }

    /**
     * Sets an optional fallback FST for terms not found in the predicted range.
     *
     * @param fallbackFST the fallback FST (can be null)
     * @return this builder
     */
    public LearnedFSTBuilder setFallbackFST(FST<BytesRef> fallbackFST) {
        this.fallbackFST = fallbackFST;
        return this;
    }

    /**
     * Sets the random number generator for reproducible builds.
     *
     * @param random the random number generator
     * @return this builder
     */
    public LearnedFSTBuilder setRandom(Random random) {
        if (random == null) {
            throw new IllegalArgumentException("Random cannot be null");
        }
        this.random = random;
        return this;
    }

    /**
     * Builds a LearnedFST from the given sorted terms and their offsets.
     *
     * @param sortedTerms the sorted list of terms
     * @param termOffsets the corresponding offsets for each term
     * @return a trained LearnedFST
     */
    public LearnedFST build(List<BytesRef> sortedTerms, long[] termOffsets) {
        if (sortedTerms == null || termOffsets == null) {
            throw new IllegalArgumentException("sortedTerms and termOffsets cannot be null");
        }
        if (sortedTerms.size() != termOffsets.length) {
            throw new IllegalArgumentException("sortedTerms and termOffsets must have the same length");
        }
        if (sortedTerms.isEmpty()) {
            throw new IllegalArgumentException("Cannot build LearnedFST from empty term list");
        }

        // Step 1: Sample terms for training
        List<TermOffsetPair> samples = sampleTerms(sortedTerms, termOffsets, numTrainingSamples);

        // Step 2: Train root model (layer-0)
        // The root model predicts which of the N layer-1 models to use
        List<TermOffsetPair> rootTrainingSamples = createRootTrainingSamples(samples, numLayer1Models);
        RMIModel rootModel = RMIModelTrainer.train(rootTrainingSamples);

        // Step 3: Partition samples into regions based on root predictions
        List<List<TermOffsetPair>> regions = partitionByRootPrediction(samples, rootModel, numLayer1Models);

        // Step 4: Train layer-1 models (one per region)
        RMIModel[] layer1Models = new RMIModel[numLayer1Models];
        for (int i = 0; i < numLayer1Models; i++) {
            List<TermOffsetPair> regionSamples = regions.get(i);
            if (regionSamples.isEmpty()) {
                // If a region has no samples, create a dummy model
                layer1Models[i] = createDummyModel(i, numLayer1Models, sortedTerms.size());
            } else {
                layer1Models[i] = RMIModelTrainer.train(regionSamples);
            }
        }

        // Step 5: Convert terms to array for fast lookup
        BytesRef[] termsArray = new BytesRef[sortedTerms.size()];
        for (int i = 0; i < sortedTerms.size(); i++) {
            termsArray[i] = BytesRef.deepCopyOf(sortedTerms.get(i));
        }

        // Step 6: Build and return the LearnedFST
        return new LearnedFST(rootModel, layer1Models, termsArray, termOffsets, windowSize, fallbackFST);
    }

    /**
     * Samples terms uniformly from the full term list.
     *
     * @param sortedTerms the full list of sorted terms
     * @param termOffsets the corresponding offsets
     * @param numSamples the number of samples to take
     * @return a list of sampled term-offset pairs
     */
    private List<TermOffsetPair> sampleTerms(List<BytesRef> sortedTerms, long[] termOffsets, int numSamples) {
        int n = sortedTerms.size();
        int actualSamples = Math.min(numSamples, n);

        List<TermOffsetPair> samples = new ArrayList<>(actualSamples);

        if (actualSamples == n) {
            // Use all terms if we have fewer than requested samples
            for (int i = 0; i < n; i++) {
                samples.add(new TermOffsetPair(sortedTerms.get(i), termOffsets[i]));
            }
        } else {
            // Uniform sampling
            double samplingRate = (double) actualSamples / n;
            for (int i = 0; i < n; i++) {
                if (random.nextDouble() < samplingRate && samples.size() < actualSamples) {
                    samples.add(new TermOffsetPair(sortedTerms.get(i), termOffsets[i]));
                }
            }

            // If we didn't get enough samples, add more
            while (samples.size() < actualSamples) {
                int index = random.nextInt(n);
                samples.add(new TermOffsetPair(sortedTerms.get(index), termOffsets[index]));
            }
        }

        return samples;
    }

    /**
     * Creates training samples for the root model.
     *
     * The root model predicts which layer-1 model (0 to numModels-1) should handle each term.
     *
     * @param samples the original term-offset samples
     * @param numModels the number of layer-1 models
     * @return training samples with modified offsets (0 to numModels-1)
     */
    private List<TermOffsetPair> createRootTrainingSamples(List<TermOffsetPair> samples, int numModels) {
        if (samples.isEmpty()) {
            return samples;
        }

        // Find the range of offsets
        long minOffset = samples.get(0).offset;
        long maxOffset = samples.get(0).offset;
        for (TermOffsetPair sample : samples) {
            minOffset = Math.min(minOffset, sample.offset);
            maxOffset = Math.max(maxOffset, sample.offset);
        }

        // Map each offset to a model index [0, numModels-1]
        List<TermOffsetPair> rootSamples = new ArrayList<>(samples.size());
        long range = maxOffset - minOffset;

        for (TermOffsetPair sample : samples) {
            // Map offset to model index
            long normalizedOffset = sample.offset - minOffset;
            int modelIndex = range > 0 ? (int) ((normalizedOffset * numModels) / range) : 0;
            modelIndex = Math.min(modelIndex, numModels - 1);

            rootSamples.add(new TermOffsetPair(sample.term, modelIndex));
        }

        return rootSamples;
    }

    /**
     * Partitions training samples into regions based on root model predictions.
     *
     * @param samples the training samples
     * @param rootModel the trained root model
     * @param numRegions the number of regions (layer-1 models)
     * @return a list of regions, each containing samples for that region
     */
    private List<List<TermOffsetPair>> partitionByRootPrediction(
        List<TermOffsetPair> samples,
        RMIModel rootModel,
        int numRegions
    ) {
        List<List<TermOffsetPair>> regions = new ArrayList<>(numRegions);
        for (int i = 0; i < numRegions; i++) {
            regions.add(new ArrayList<>());
        }

        for (TermOffsetPair sample : samples) {
            long prediction = rootModel.predict(sample.term);
            int regionIndex = (int) Math.min(prediction, numRegions - 1);
            regionIndex = Math.max(0, regionIndex);
            regions.get(regionIndex).add(sample);
        }

        return regions;
    }

    /**
     * Creates a dummy model for regions with no training samples.
     *
     * This model simply predicts the middle of its assigned range.
     *
     * @param modelIndex the index of this model
     * @param numModels the total number of models
     * @param totalTerms the total number of terms
     * @return a simple model for this region
     */
    private RMIModel createDummyModel(int modelIndex, int numModels, int totalTerms) {
        long regionSize = totalTerms / numModels;
        long regionStart = modelIndex * regionSize;
        long regionEnd = (modelIndex == numModels - 1) ? totalTerms - 1 : (modelIndex + 1) * regionSize - 1;
        long midpoint = (regionStart + regionEnd) / 2;

        // Create a simple model that always predicts the midpoint
        double[] weights = new double[4]; // bias + 3 features
        weights[0] = midpoint; // Bias set to midpoint
        weights[1] = 0.0;      // No contribution from features
        weights[2] = 0.0;
        weights[3] = 0.0;

        return new RMIModel(weights, regionStart, regionEnd);
    }
}

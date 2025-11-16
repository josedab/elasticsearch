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

import java.io.IOException;
import java.util.Arrays;

/**
 * Recursive Model Index (RMI) Model for predicting term offsets.
 *
 * This class implements a linear regression model that predicts the offset
 * of a term in a sorted term dictionary based on extracted features from the term.
 *
 * The model uses features such as:
 * - Term hash code (normalized)
 * - Prefix hash (first 2 bytes, normalized)
 * - Term length (normalized)
 *
 * Based on "The Case for Learned Index Structures" (Kraska et al., 2018)
 *
 * @see <a href="https://arxiv.org/abs/1712.01208">Kraska et al., 2018</a>
 */
public class RMIModel {

    private static final int DEFAULT_INPUT_DIMS = 3;
    private static final int PREFIX_HASH_LENGTH = 2;
    private static final double MAX_TERM_LENGTH_NORMALIZATION = 100.0;

    private final double[] weights;
    private final int inputDims;
    private final long minOffset;
    private final long maxOffset;

    /**
     * Creates a new RMIModel with the given weights and offset bounds.
     *
     * @param weights the model weights (length = inputDims + 1, where weights[0] is the bias term)
     * @param minOffset the minimum offset this model should predict
     * @param maxOffset the maximum offset this model should predict
     */
    public RMIModel(double[] weights, long minOffset, long maxOffset) {
        if (weights == null || weights.length < 2) {
            throw new IllegalArgumentException("Weights must have at least 2 elements (bias + 1 feature)");
        }
        this.weights = Arrays.copyOf(weights, weights.length);
        this.inputDims = weights.length - 1; // First weight is bias
        this.minOffset = minOffset;
        this.maxOffset = maxOffset;
    }

    /**
     * Creates a new RMIModel with default input dimensions.
     *
     * @param weights the model weights (length = DEFAULT_INPUT_DIMS + 1)
     * @param minOffset the minimum offset this model should predict
     * @param maxOffset the maximum offset this model should predict
     */
    public static RMIModel create(double[] weights, long minOffset, long maxOffset) {
        return new RMIModel(weights, minOffset, maxOffset);
    }

    /**
     * Predicts the offset for a given term.
     *
     * The prediction is computed as: offset = w0 + w1*f1 + w2*f2 + ... + wN*fN
     * where w0 is the bias term and f1...fN are the extracted features.
     *
     * @param term the term to predict the offset for
     * @return the predicted offset, clamped to [minOffset, maxOffset]
     */
    public long predict(BytesRef term) {
        double[] features = extractFeatures(term);

        // Linear model: prediction = bias + sum(weight_i * feature_i)
        double prediction = weights[0]; // Bias term
        for (int i = 0; i < inputDims && i < features.length; i++) {
            prediction += weights[i + 1] * features[i];
        }

        // Clamp to valid range
        long offset = (long) prediction;
        return Math.max(minOffset, Math.min(maxOffset, offset));
    }

    /**
     * Extracts features from a term for use in prediction.
     *
     * Features extracted:
     * 1. Normalized hash code of the entire term
     * 2. Normalized hash code of the term prefix (first 2 bytes)
     * 3. Normalized term length
     *
     * @param term the term to extract features from
     * @return an array of normalized feature values
     */
    private double[] extractFeatures(BytesRef term) {
        double[] features = new double[DEFAULT_INPUT_DIMS];

        // Feature 1: Full term hash (normalized to [0, 1])
        features[0] = normalizeHash(hashCode(term));

        // Feature 2: Prefix hash (first 2 bytes, normalized to [0, 1])
        features[1] = normalizeHash(prefixHash(term, PREFIX_HASH_LENGTH));

        // Feature 3: Term length (normalized)
        features[2] = term.length / MAX_TERM_LENGTH_NORMALIZATION;

        return features;
    }

    /**
     * Computes a hash code for the given BytesRef.
     *
     * This uses a simple polynomial rolling hash to ensure consistent
     * hash values that preserve lexicographic ordering properties.
     */
    private int hashCode(BytesRef term) {
        int hash = 0;
        final int end = term.offset + term.length;
        for (int i = term.offset; i < end; i++) {
            hash = 31 * hash + (term.bytes[i] & 0xFF);
        }
        return hash;
    }

    /**
     * Computes a hash code for the prefix of the given BytesRef.
     *
     * @param term the term to hash
     * @param prefixLength the number of bytes to include in the prefix
     * @return hash code of the prefix
     */
    private int prefixHash(BytesRef term, int prefixLength) {
        int hash = 0;
        final int end = Math.min(term.offset + prefixLength, term.offset + term.length);
        for (int i = term.offset; i < end; i++) {
            hash = 31 * hash + (term.bytes[i] & 0xFF);
        }
        return hash;
    }

    /**
     * Normalizes a hash code to the range [0, 1].
     *
     * @param hash the hash code to normalize
     * @return normalized value in [0, 1]
     */
    private double normalizeHash(int hash) {
        // Convert to unsigned and normalize to [0, 1]
        return (hash & 0xFFFFFFFFL) / (double) 0x100000000L;
    }

    /**
     * Returns the number of input dimensions for this model.
     */
    public int getInputDims() {
        return inputDims;
    }

    /**
     * Returns a copy of the model weights.
     */
    public double[] getWeights() {
        return Arrays.copyOf(weights, weights.length);
    }

    /**
     * Returns the minimum offset this model predicts.
     */
    public long getMinOffset() {
        return minOffset;
    }

    /**
     * Returns the maximum offset this model predicts.
     */
    public long getMaxOffset() {
        return maxOffset;
    }

    @Override
    public String toString() {
        return "RMIModel{" +
            "inputDims=" + inputDims +
            ", weights=" + Arrays.toString(weights) +
            ", minOffset=" + minOffset +
            ", maxOffset=" + maxOffset +
            '}';
    }
}

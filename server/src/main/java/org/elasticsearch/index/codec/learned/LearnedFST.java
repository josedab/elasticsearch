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

import java.util.Arrays;

/**
 * Learned FST: A machine learning-based index for fast term lookup.
 *
 * This class implements a learned index structure that uses Recursive Model Index (RMI)
 * to predict term locations, achieving significantly faster lookups than binary search.
 *
 * Architecture:
 * - Layer 0: Root model that routes to one of N layer-1 models
 * - Layer 1: N specialized models, each covering a portion of the term space
 * - Fallback: Optional traditional FST for terms not found in predicted range
 *
 * Based on "The Case for Learned Index Structures" (Kraska et al., 2018)
 *
 * @see <a href="https://arxiv.org/abs/1712.01208">Kraska et al., 2018</a>
 */
public class LearnedFST {

    /** Default search window size around predictions (±100 offsets) */
    public static final int DEFAULT_WINDOW_SIZE = 100;

    /** Default number of layer-1 models */
    public static final int DEFAULT_NUM_LAYER1_MODELS = 100;

    /** Special value indicating term not found */
    public static final long NOT_FOUND = -1;

    private final RMIModel rootModel;
    private final RMIModel[] layer1Models;
    private final BytesRef[] sortedTerms;
    private final long[] termOffsets;
    private final int windowSize;
    private final FST<BytesRef> fallbackFST; // Optional, can be null

    /**
     * Creates a new LearnedFST.
     *
     * @param rootModel the layer-0 model that routes to layer-1 models
     * @param layer1Models the array of layer-1 models for fine-grained predictions
     * @param sortedTerms the sorted array of all terms
     * @param termOffsets the corresponding offsets for each term
     * @param windowSize the search window size around predictions
     * @param fallbackFST optional traditional FST for fallback (can be null)
     */
    public LearnedFST(
        RMIModel rootModel,
        RMIModel[] layer1Models,
        BytesRef[] sortedTerms,
        long[] termOffsets,
        int windowSize,
        FST<BytesRef> fallbackFST
    ) {
        if (rootModel == null) {
            throw new IllegalArgumentException("Root model cannot be null");
        }
        if (layer1Models == null || layer1Models.length == 0) {
            throw new IllegalArgumentException("Layer-1 models cannot be null or empty");
        }
        if (sortedTerms == null || termOffsets == null || sortedTerms.length != termOffsets.length) {
            throw new IllegalArgumentException("sortedTerms and termOffsets must be non-null and same length");
        }
        if (windowSize <= 0) {
            throw new IllegalArgumentException("Window size must be positive");
        }

        this.rootModel = rootModel;
        this.layer1Models = layer1Models;
        this.sortedTerms = sortedTerms;
        this.termOffsets = termOffsets;
        this.windowSize = windowSize;
        this.fallbackFST = fallbackFST;
    }

    /**
     * Creates a LearnedFST without a fallback FST.
     */
    public LearnedFST(
        RMIModel rootModel,
        RMIModel[] layer1Models,
        BytesRef[] sortedTerms,
        long[] termOffsets,
        int windowSize
    ) {
        this(rootModel, layer1Models, sortedTerms, termOffsets, windowSize, null);
    }

    /**
     * Looks up a term and returns its offset.
     *
     * Algorithm:
     * 1. Use root model to predict which layer-1 model to use
     * 2. Use selected layer-1 model to predict term offset
     * 3. Binary search in a small window around the prediction
     * 4. If not found and fallback FST exists, use it
     *
     * @param term the term to look up
     * @return the offset of the term, or NOT_FOUND if not present
     */
    public long lookup(BytesRef term) {
        // Step 1: Use root model to select a layer-1 model
        long rootPrediction = rootModel.predict(term);
        int modelIndex = (int) Math.min(rootPrediction, layer1Models.length - 1);
        modelIndex = Math.max(0, modelIndex);

        // Step 2: Use selected layer-1 model to predict offset
        RMIModel selectedModel = layer1Models[modelIndex];
        long predictedOffset = selectedModel.predict(term);

        // Step 3: Binary search in window around prediction
        long actualOffset = binarySearchRange(term, predictedOffset - windowSize, predictedOffset + windowSize);

        if (actualOffset != NOT_FOUND) {
            return actualOffset; // Found in predicted range (common case)
        }

        // Step 4: Fall back to traditional FST if available
        if (fallbackFST != null) {
            return lookupInFallbackFST(term);
        }

        // Not found
        return NOT_FOUND;
    }

    /**
     * Binary searches for a term within a specified offset range.
     *
     * @param term the term to search for
     * @param startOffset the starting offset (inclusive)
     * @param endOffset the ending offset (inclusive)
     * @return the offset if found, or NOT_FOUND
     */
    private long binarySearchRange(BytesRef term, long startOffset, long endOffset) {
        // Clamp to valid index range
        int start = (int) Math.max(0, startOffset);
        int end = (int) Math.min(sortedTerms.length - 1, endOffset);

        if (start > end || start >= sortedTerms.length) {
            return NOT_FOUND;
        }

        // Binary search in the range [start, end]
        int low = start;
        int high = end;

        while (low <= high) {
            int mid = (low + high) >>> 1; // Avoid overflow
            BytesRef midTerm = sortedTerms[mid];
            int cmp = midTerm.compareTo(term);

            if (cmp < 0) {
                low = mid + 1;
            } else if (cmp > 0) {
                high = mid - 1;
            } else {
                // Found exact match
                return termOffsets[mid];
            }
        }

        return NOT_FOUND;
    }

    /**
     * Looks up a term in the fallback FST.
     *
     * This is a placeholder implementation. In a real system, this would
     * use the FST's lookup methods.
     *
     * @param term the term to look up
     * @return the offset if found, or NOT_FOUND
     */
    private long lookupInFallbackFST(BytesRef term) {
        // Fallback to full binary search
        int index = Arrays.binarySearch(sortedTerms, term);
        if (index >= 0) {
            return termOffsets[index];
        }
        return NOT_FOUND;
    }

    /**
     * Returns the number of terms in this index.
     */
    public int size() {
        return sortedTerms.length;
    }

    /**
     * Returns the root model.
     */
    public RMIModel getRootModel() {
        return rootModel;
    }

    /**
     * Returns the layer-1 models.
     */
    public RMIModel[] getLayer1Models() {
        return layer1Models;
    }

    /**
     * Returns the window size used for searches.
     */
    public int getWindowSize() {
        return windowSize;
    }

    /**
     * Returns whether this LearnedFST has a fallback FST.
     */
    public boolean hasFallback() {
        return fallbackFST != null;
    }

    /**
     * Returns statistics about this LearnedFST.
     */
    public Stats getStats() {
        return new Stats(
            sortedTerms.length,
            layer1Models.length,
            windowSize,
            fallbackFST != null
        );
    }

    /**
     * Statistics about a LearnedFST.
     */
    public static class Stats {
        public final int numTerms;
        public final int numLayer1Models;
        public final int windowSize;
        public final boolean hasFallback;

        public Stats(int numTerms, int numLayer1Models, int windowSize, boolean hasFallback) {
            this.numTerms = numTerms;
            this.numLayer1Models = numLayer1Models;
            this.windowSize = windowSize;
            this.hasFallback = hasFallback;
        }

        @Override
        public String toString() {
            return "LearnedFST.Stats{" +
                "numTerms=" + numTerms +
                ", numLayer1Models=" + numLayer1Models +
                ", windowSize=" + windowSize +
                ", hasFallback=" + hasFallback +
                '}';
        }
    }

    @Override
    public String toString() {
        return "LearnedFST{" +
            "numTerms=" + sortedTerms.length +
            ", numLayer1Models=" + layer1Models.length +
            ", windowSize=" + windowSize +
            ", hasFallback=" + (fallbackFST != null) +
            '}';
    }
}

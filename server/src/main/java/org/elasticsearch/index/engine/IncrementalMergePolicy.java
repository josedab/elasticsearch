/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.engine;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.lucene.index.FilterMergePolicy;
import org.apache.lucene.index.MergePolicy;
import org.apache.lucene.index.MergeTrigger;
import org.apache.lucene.index.SegmentInfos;

import java.io.IOException;
import java.util.Map;

/**
 * A merge policy that implements incremental segment merging to reduce I/O amplification.
 * Instead of rewriting entire segments during merge, this policy reuses unchanged blocks
 * from source segments, significantly reducing disk I/O for time-series and append-mostly workloads.
 *
 * <p>Key features:
 * <ul>
 *   <li>Analyzes each merge to determine the ratio of unchanged data</li>
 *   <li>Uses incremental merging when unchanged ratio exceeds threshold (default: 50%)</li>
 *   <li>Tracks reference depth to prevent excessive chaining</li>
 *   <li>Falls back to traditional merge when incremental merging is not beneficial</li>
 * </ul>
 *
 * <p>This implementation provides the framework for incremental merging. The actual block-level
 * segment reuse requires deeper integration with Lucene's merge implementation and codec layer.
 */
public class IncrementalMergePolicy extends FilterMergePolicy {

    private static final Logger logger = LogManager.getLogger(IncrementalMergePolicy.class);

    /**
     * Default minimum ratio of unchanged data to trigger incremental merging.
     * Set to 0.5 (50%) - only use incremental merging if at least half the data is unchanged.
     */
    public static final double DEFAULT_UNCHANGED_RATIO_THRESHOLD = 0.5;

    /**
     * Default maximum reference depth to prevent excessive chaining.
     * Set to 5 levels - this prevents performance degradation from following too many references.
     */
    public static final int DEFAULT_MAX_REFERENCE_DEPTH = 5;

    private volatile double unchangedRatioThreshold;
    private volatile int maxReferenceDepth;
    private volatile boolean enabled;

    /**
     * Creates a new IncrementalMergePolicy wrapping the given merge policy.
     *
     * @param in the underlying merge policy to wrap
     */
    public IncrementalMergePolicy(MergePolicy in) {
        this(in, DEFAULT_UNCHANGED_RATIO_THRESHOLD, DEFAULT_MAX_REFERENCE_DEPTH, true);
    }

    /**
     * Creates a new IncrementalMergePolicy with custom settings.
     *
     * @param in the underlying merge policy to wrap
     * @param unchangedRatioThreshold minimum ratio of unchanged data to use incremental merging (0.0 to 1.0)
     * @param maxReferenceDepth maximum allowed reference depth
     * @param enabled whether incremental merging is enabled
     */
    public IncrementalMergePolicy(MergePolicy in, double unchangedRatioThreshold, int maxReferenceDepth, boolean enabled) {
        super(in);
        setUnchangedRatioThreshold(unchangedRatioThreshold);
        setMaxReferenceDepth(maxReferenceDepth);
        this.enabled = enabled;
    }

    /**
     * Sets the minimum unchanged ratio threshold for incremental merging.
     *
     * @param threshold the threshold (0.0 to 1.0)
     */
    public void setUnchangedRatioThreshold(double threshold) {
        if (threshold < 0.0 || threshold > 1.0) {
            throw new IllegalArgumentException("unchangedRatioThreshold must be between 0.0 and 1.0, got: " + threshold);
        }
        this.unchangedRatioThreshold = threshold;
    }

    /**
     * @return the current unchanged ratio threshold
     */
    public double getUnchangedRatioThreshold() {
        return unchangedRatioThreshold;
    }

    /**
     * Sets the maximum reference depth.
     *
     * @param depth the maximum depth
     */
    public void setMaxReferenceDepth(int depth) {
        if (depth < 0) {
            throw new IllegalArgumentException("maxReferenceDepth must be non-negative, got: " + depth);
        }
        this.maxReferenceDepth = depth;
    }

    /**
     * @return the current maximum reference depth
     */
    public int getMaxReferenceDepth() {
        return maxReferenceDepth;
    }

    /**
     * Enables or disables incremental merging.
     *
     * @param enabled true to enable, false to disable
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * @return whether incremental merging is enabled
     */
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public MergeSpecification findMerges(MergeTrigger mergeTrigger, SegmentInfos segmentInfos, MergeContext mergeContext)
        throws IOException {
        MergeSpecification baseSpec = in.findMerges(mergeTrigger, segmentInfos, mergeContext);

        if (baseSpec == null || enabled == false) {
            return baseSpec;
        }

        // Analyze each merge and annotate with incremental merge decision
        for (OneMerge merge : baseSpec.merges) {
            try {
                MergeAnalysis analysis = MergeAnalysis.analyze(merge);

                if (analysis.shouldUseIncrementalMerge(unchangedRatioThreshold, maxReferenceDepth)) {
                    // Mark this merge for incremental merging
                    // In a full implementation, this would set flags that the merge process
                    // and codec layer would use to implement block-level reuse
                    logger.debug("Merge eligible for incremental merging: {}", analysis);

                    // Store analysis in merge info for later use
                    merge.setMergeInfo(Map.of("incremental", true, "analysis", analysis.toString()));
                } else {
                    logger.debug("Merge not eligible for incremental merging: {}", analysis);
                    merge.setMergeInfo(Map.of("incremental", false, "analysis", analysis.toString()));
                }
            } catch (IOException e) {
                logger.warn("Failed to analyze merge, falling back to traditional merge", e);
                merge.setMergeInfo(Map.of("incremental", false, "error", e.getMessage()));
            }
        }

        return baseSpec;
    }

    @Override
    public MergeSpecification findForcedMerges(
        SegmentInfos segmentInfos,
        int maxSegmentCount,
        Map<?, ?> segmentsToMerge,
        MergeContext mergeContext
    ) throws IOException {
        // For forced merges, we typically want full merges to achieve maximum compaction
        // So we don't apply incremental merging logic here
        return in.findForcedMerges(segmentInfos, maxSegmentCount, segmentsToMerge, mergeContext);
    }

    @Override
    public MergeSpecification findForcedDeletesMerges(SegmentInfos segmentInfos, MergeContext mergeContext) throws IOException {
        // For delete merges, we want to reclaim space, so use traditional merge
        return in.findForcedDeletesMerges(segmentInfos, mergeContext);
    }

    @Override
    public String toString() {
        return "IncrementalMergePolicy("
            + "in="
            + in
            + ", enabled="
            + enabled
            + ", unchangedRatioThreshold="
            + unchangedRatioThreshold
            + ", maxReferenceDepth="
            + maxReferenceDepth
            + ")";
    }
}

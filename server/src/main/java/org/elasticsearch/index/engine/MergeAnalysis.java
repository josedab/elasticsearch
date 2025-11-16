/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.engine;

import org.apache.lucene.index.MergePolicy.OneMerge;
import org.apache.lucene.index.SegmentCommitInfo;

import java.io.IOException;
import java.util.Objects;

/**
 * Analyzes a merge operation to determine the potential benefits of incremental merging.
 * Calculates metrics like unchanged ratio, I/O savings, and reference depth.
 */
public class MergeAnalysis {
    private final OneMerge merge;
    private final double unchangedRatio;
    private final long totalSize;
    private final long unchangedSize;
    private final int maxReferenceDepth;

    private MergeAnalysis(OneMerge merge, double unchangedRatio, long totalSize, long unchangedSize, int maxReferenceDepth) {
        this.merge = Objects.requireNonNull(merge, "merge must not be null");
        this.unchangedRatio = unchangedRatio;
        this.totalSize = totalSize;
        this.unchangedSize = unchangedSize;
        this.maxReferenceDepth = maxReferenceDepth;
    }

    /**
     * Analyzes a merge to determine if incremental merging would be beneficial.
     *
     * @param merge the merge to analyze
     * @return the analysis result
     */
    public static MergeAnalysis analyze(OneMerge merge) throws IOException {
        long totalSize = 0;
        long unchangedSize = 0;
        int maxReferenceDepth = 0;

        for (SegmentCommitInfo info : merge.segments) {
            long segSize = info.sizeInBytes();
            totalSize += segSize;

            // Calculate unchanged size based on delete ratio
            // Segments with no deletes are considered fully unchanged
            int maxDoc = info.info.maxDoc();
            int delCount = info.getDelCount();
            double liveRatio = maxDoc > 0 ? (double) (maxDoc - delCount) / maxDoc : 1.0;

            // For now, we consider a segment unchanged if it has < 10% deletes
            // In a full implementation, this would involve more sophisticated analysis
            // including checking for updates, time-range overlaps, etc.
            if (liveRatio >= 0.9) {
                unchangedSize += segSize;
            }

            // Track reference depth from segment metadata if available
            // For now, we assume depth 0 (new segments)
            // In a full implementation, this would read from SegmentMetadata
            maxReferenceDepth = Math.max(maxReferenceDepth, 0);
        }

        double unchangedRatio = totalSize > 0 ? (double) unchangedSize / totalSize : 0.0;

        return new MergeAnalysis(merge, unchangedRatio, totalSize, unchangedSize, maxReferenceDepth);
    }

    /**
     * @return the ratio of unchanged data (0.0 to 1.0)
     */
    public double getUnchangedRatio() {
        return unchangedRatio;
    }

    /**
     * @return the total size of all segments being merged in bytes
     */
    public long getTotalSize() {
        return totalSize;
    }

    /**
     * @return the size of unchanged data in bytes
     */
    public long getUnchangedSize() {
        return unchangedSize;
    }

    /**
     * @return the maximum reference depth among segments being merged
     */
    public int getMaxReferenceDepth() {
        return maxReferenceDepth;
    }

    /**
     * @return the merge being analyzed
     */
    public OneMerge getMerge() {
        return merge;
    }

    /**
     * Estimates the I/O savings from using incremental merging.
     *
     * @return estimated I/O savings in bytes
     */
    public long estimateIOSavings() {
        // I/O savings = unchanged data that won't be rewritten
        // Traditional merge: read all + write all = 2 * totalSize
        // Incremental merge: read all + write changed = totalSize + (totalSize - unchangedSize)
        // Savings: 2 * totalSize - (totalSize + (totalSize - unchangedSize)) = unchangedSize
        return unchangedSize;
    }

    /**
     * Determines if incremental merging should be used based on analysis.
     *
     * @param threshold the minimum unchanged ratio to use incremental merging (0.0 to 1.0)
     * @param maxDepth the maximum allowed reference depth
     * @return true if incremental merging should be used
     */
    public boolean shouldUseIncrementalMerge(double threshold, int maxDepth) {
        return unchangedRatio >= threshold && maxReferenceDepth < maxDepth;
    }

    @Override
    public String toString() {
        return "MergeAnalysis{"
            + "unchangedRatio="
            + String.format("%.2f%%", unchangedRatio * 100)
            + ", totalSize="
            + totalSize
            + ", unchangedSize="
            + unchangedSize
            + ", maxReferenceDepth="
            + maxReferenceDepth
            + ", estimatedIOSavings="
            + estimateIOSavings()
            + '}';
    }
}

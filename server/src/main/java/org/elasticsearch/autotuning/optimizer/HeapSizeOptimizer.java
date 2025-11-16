/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.optimizer;

import org.elasticsearch.autotuning.metrics.NodeMetrics;
import org.elasticsearch.common.unit.ByteSizeValue;

/**
 * Optimizes heap size for Elasticsearch nodes based on cluster state,
 * query load, and node role.
 */
public class HeapSizeOptimizer {

    // Memory allocation per index for master nodes
    private static final long MASTER_MEMORY_PER_100_INDICES = 1024 * 1024; // 1MB per 100 indices

    // Memory allocation per shard for master nodes
    private static final long MASTER_MEMORY_PER_SHARD = 100 * 1024; // 100KB per shard

    // Minimum heap for master nodes
    private static final long MASTER_MIN_HEAP = 2L * 1024 * 1024 * 1024; // 2GB

    // Base heap for data nodes
    private static final long DATA_NODE_BASE_HEAP = 4L * 1024 * 1024 * 1024; // 4GB

    // Memory per shard for data nodes
    private static final long DATA_NODE_MEMORY_PER_SHARD = 50L * 1024 * 1024; // 50MB

    // Memory per concurrent query
    private static final long MEMORY_PER_CONCURRENT_QUERY = 100L * 1024 * 1024; // 100MB

    // CompressedOops threshold (never exceed this)
    private static final long COMPRESSED_OOPS_THRESHOLD = 31L * 1024 * 1024 * 1024; // 31GB

    // Minimum concurrent queries to account for
    private static final long MIN_CONCURRENT_QUERIES = 10;

    /**
     * Recommends the optimal heap size for a node based on its metrics.
     *
     * @param metrics the node metrics
     * @return recommended heap size
     */
    public ByteSizeValue recommendHeapSize(NodeMetrics metrics) {
        long heapBytes = 0;

        // Master node: Based on cluster state size
        if (metrics.isMasterNode()) {
            long totalIndices = metrics.getIndexCount();
            long totalShards = metrics.getTotalShards();

            // Memory for indices
            heapBytes += (totalIndices / 100) * MASTER_MEMORY_PER_100_INDICES;

            // Memory for shards
            heapBytes += totalShards * MASTER_MEMORY_PER_SHARD;

            // Ensure minimum
            heapBytes = Math.max(heapBytes, MASTER_MIN_HEAP);
        }

        // Data node: Based on query load and shard count
        if (metrics.isDataNode()) {
            // Base heap for data node operations
            heapBytes += DATA_NODE_BASE_HEAP;

            // Per shard overhead
            heapBytes += metrics.getShardsOnNode() * DATA_NODE_MEMORY_PER_SHARD;

            // Query concurrency buffer
            long queryRate = metrics.getQueryRate();
            long concurrentQueries = Math.max(queryRate / 10, MIN_CONCURRENT_QUERIES);
            heapBytes += concurrentQueries * MEMORY_PER_CONCURRENT_QUERY;
        }

        // Critical: Cap at 31GB (CompressedOops threshold)
        heapBytes = Math.min(heapBytes, COMPRESSED_OOPS_THRESHOLD);

        return ByteSizeValue.ofBytes(heapBytes);
    }

    /**
     * Provides a detailed explanation for the recommended heap size.
     *
     * @param metrics the node metrics
     * @return explanation string
     */
    public String explainRecommendation(NodeMetrics metrics) {
        ByteSizeValue recommended = recommendHeapSize(metrics);

        StringBuilder explanation = new StringBuilder();
        explanation.append(String.format("Recommended heap size: %s. ", recommended));

        if (metrics.isMasterNode()) {
            explanation.append(String.format(
                "Master node requires heap for %d indices and %d shards in cluster state. ",
                metrics.getIndexCount(),
                metrics.getTotalShards()
            ));
        }

        if (metrics.isDataNode()) {
            long queryRate = metrics.getQueryRate();
            long concurrentQueries = Math.max(queryRate / 10, MIN_CONCURRENT_QUERIES);

            explanation.append(String.format(
                "Data node requires heap for %d shards and ~%d concurrent queries (based on %d QPS). ",
                metrics.getShardsOnNode(),
                concurrentQueries,
                queryRate
            ));
        }

        if (recommended.getBytes() == COMPRESSED_OOPS_THRESHOLD) {
            explanation.append(
                "Capped at 31GB to stay below CompressedOops threshold for optimal memory efficiency. " +
                "Going above 31GB would reduce effective heap due to pointer size increase."
            );
        }

        return explanation.toString();
    }

    /**
     * Checks if the current heap size is optimal.
     *
     * @param metrics the node metrics
     * @return true if heap size needs adjustment
     */
    public boolean needsHeapAdjustment(NodeMetrics metrics) {
        ByteSizeValue recommended = recommendHeapSize(metrics);
        long currentHeap = metrics.getMaxHeapBytes();
        long recommendedHeap = recommended.getBytes();

        // If difference is more than 20%, suggest adjustment
        double difference = Math.abs(currentHeap - recommendedHeap) / (double) currentHeap;
        return difference > 0.20;
    }
}

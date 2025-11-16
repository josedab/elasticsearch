/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.optimizer;

import org.elasticsearch.autotuning.metrics.IndexMetrics;
import org.elasticsearch.cluster.service.ClusterService;

/**
 * Optimizes shard count for indices based on data size, write rate,
 * search rate, and cluster topology.
 */
public class ShardCountOptimizer {
    private final ClusterService clusterService;

    // Target shard size: 20-50GB, optimal is 30GB
    private static final long TARGET_SHARD_SIZE_BYTES = 30L * 1024 * 1024 * 1024;

    // Target write load: <5000 docs/sec per shard
    private static final long TARGET_WRITE_RATE_PER_SHARD = 5000;

    // Target search load: <50 QPS per shard
    private static final long TARGET_SEARCH_RATE_PER_SHARD = 50;

    // Shards per node multiplier
    private static final int SHARDS_PER_NODE_MULTIPLIER = 2;

    // Minimum and maximum shard counts
    private static final int MIN_SHARD_COUNT = 1;
    private static final int MAX_SHARD_COUNT = 100;

    public ShardCountOptimizer(ClusterService clusterService) {
        this.clusterService = clusterService;
    }

    /**
     * Recommends the optimal shard count for an index based on its metrics.
     *
     * @param metrics the index metrics
     * @return recommended shard count
     */
    public int recommendShardCount(IndexMetrics metrics) {
        long expectedDataSize = metrics.getExpectedDataSizeBytes();
        long writeRate = metrics.getIndexingRateDocsPerSec();
        long searchRate = metrics.getSearchRateQPS();
        int nodeCount = clusterService.state().nodes().getDataNodes().size();

        // Calculate shards needed based on different factors
        int shardsBySize = calculateShardsBySize(expectedDataSize);
        int shardsByWrite = calculateShardsByWriteRate(writeRate);
        int shardsBySearch = calculateShardsBySearchRate(searchRate);
        int shardsByNodes = calculateShardsByNodes(nodeCount);

        // Take the maximum (bottleneck determines shard count)
        int recommended = Math.max(
            Math.max(shardsBySize, shardsByWrite),
            Math.max(shardsBySearch, shardsByNodes)
        );

        // Clamp to reasonable range
        return Math.min(Math.max(recommended, MIN_SHARD_COUNT), MAX_SHARD_COUNT);
    }

    private int calculateShardsBySize(long expectedDataSize) {
        if (expectedDataSize == 0) {
            return MIN_SHARD_COUNT;
        }
        return (int) Math.max(1, expectedDataSize / TARGET_SHARD_SIZE_BYTES);
    }

    private int calculateShardsByWriteRate(long writeRate) {
        if (writeRate == 0) {
            return MIN_SHARD_COUNT;
        }
        return (int) Math.max(1, Math.ceil((double) writeRate / TARGET_WRITE_RATE_PER_SHARD));
    }

    private int calculateShardsBySearchRate(long searchRate) {
        if (searchRate == 0) {
            return MIN_SHARD_COUNT;
        }
        return (int) Math.max(1, Math.ceil((double) searchRate / TARGET_SEARCH_RATE_PER_SHARD));
    }

    private int calculateShardsByNodes(int nodeCount) {
        if (nodeCount == 0) {
            return MIN_SHARD_COUNT;
        }
        return nodeCount * SHARDS_PER_NODE_MULTIPLIER;
    }

    /**
     * Provides a detailed explanation for the recommended shard count.
     *
     * @param metrics the index metrics
     * @return explanation string
     */
    public String explainRecommendation(IndexMetrics metrics) {
        int recommended = recommendShardCount(metrics);
        long expectedDataSize = metrics.getExpectedDataSizeBytes();
        long writeRate = metrics.getIndexingRateDocsPerSec();
        long searchRate = metrics.getSearchRateQPS();
        int nodeCount = clusterService.state().nodes().getDataNodes().size();

        return String.format(
            "Recommended %d shards based on: data size %.1fGB, write rate %d docs/sec, " +
            "search rate %d QPS, %d data nodes. Target shard size: 30GB, " +
            "target write rate: %d docs/sec/shard, target search rate: %d QPS/shard.",
            recommended,
            expectedDataSize / (1024.0 * 1024 * 1024),
            writeRate,
            searchRate,
            nodeCount,
            TARGET_WRITE_RATE_PER_SHARD,
            TARGET_SEARCH_RATE_PER_SHARD
        );
    }
}

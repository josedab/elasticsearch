/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices;

import org.elasticsearch.action.admin.indices.shardsizing.IndexCreationContext;
import org.elasticsearch.action.admin.indices.shardsizing.ShardRecommendation;
import org.elasticsearch.action.admin.indices.shardsizing.WorkloadType;
import org.elasticsearch.cluster.service.ClusterService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Engine that calculates optimal shard count recommendations based on expected data size,
 * write patterns, query load, and cluster topology.
 */
public class ShardSizingRecommendationEngine {

    // Target shard sizes based on workload type
    private static final long DEFAULT_TARGET_SHARD_SIZE_BYTES = 30L * 1024 * 1024 * 1024; // 30 GB
    private static final long LOGS_TARGET_SHARD_SIZE_BYTES = 50L * 1024 * 1024 * 1024; // 50 GB
    private static final long METRICS_TARGET_SHARD_SIZE_BYTES = 50L * 1024 * 1024 * 1024; // 50 GB
    private static final long SEARCH_TARGET_SHARD_SIZE_BYTES = 20L * 1024 * 1024 * 1024; // 20 GB
    private static final long ANALYTICS_TARGET_SHARD_SIZE_BYTES = 40L * 1024 * 1024 * 1024; // 40 GB

    // Performance targets
    private static final long MAX_DOCS_PER_SHARD_PER_SEC = 5000;
    private static final long MAX_QPS_PER_SHARD = 50;

    // Shard count limits
    private static final int MIN_SHARDS = 1;
    private static final int MAX_SHARDS = 100;
    private static final int DEFAULT_SHARDS_PER_NODE = 2;

    private final ClusterService clusterService;

    public ShardSizingRecommendationEngine(ClusterService clusterService) {
        this.clusterService = clusterService;
    }

    /**
     * Calculate shard sizing recommendation based on the provided context.
     *
     * @param context Index creation context with expected workload characteristics
     * @return Shard recommendation with rationale and alternatives
     */
    public ShardRecommendation recommend(IndexCreationContext context) {
        // Collect inputs
        long expectedDataSizeBytes = context.getExpectedDataSize();
        long writeRateDocsPerSec = context.getWriteRate();
        long searchRateQPS = context.getSearchRate();
        int nodeCount = context.getNodeCount();
        WorkloadType workloadType = context.getWorkloadType();

        // Calculate constraints
        int shardsBySize = calculateByDataSize(expectedDataSizeBytes, workloadType);
        int shardsByWriteLoad = calculateByWriteLoad(writeRateDocsPerSec, workloadType);
        int shardsBySearchLoad = calculateBySearchLoad(searchRateQPS);
        int shardsByTopology = calculateByTopology(nodeCount);

        // Take maximum (limiting factor)
        int recommendedShards = Math.max(
            Math.max(shardsBySize, shardsByWriteLoad),
            Math.max(shardsBySearchLoad, shardsByTopology)
        );

        // Apply workload-specific adjustments
        recommendedShards = applyWorkloadAdjustments(recommendedShards, workloadType);

        // Clamp to reasonable range
        recommendedShards = Math.min(Math.max(recommendedShards, MIN_SHARDS), MAX_SHARDS);

        // Calculate confidence
        ShardRecommendation.Confidence confidence = calculateConfidence(context);

        // Build rationale
        Map<String, String> rationale = buildRationale(
            shardsBySize,
            shardsByWriteLoad,
            shardsBySearchLoad,
            shardsByTopology,
            recommendedShards,
            expectedDataSizeBytes,
            writeRateDocsPerSec,
            searchRateQPS,
            nodeCount,
            workloadType
        );

        // Calculate alternatives
        List<ShardRecommendation.Alternative> alternatives = calculateAlternatives(recommendedShards, nodeCount);

        return new ShardRecommendation(recommendedShards, confidence, rationale, alternatives);
    }

    private int calculateByDataSize(long expectedDataSizeBytes, WorkloadType workloadType) {
        if (expectedDataSizeBytes <= 0) {
            return MIN_SHARDS;
        }

        long targetShardSizeBytes = getTargetShardSize(workloadType);
        return (int) Math.ceil((double) expectedDataSizeBytes / targetShardSizeBytes);
    }

    private long getTargetShardSize(WorkloadType workloadType) {
        return switch (workloadType) {
            case LOGS -> LOGS_TARGET_SHARD_SIZE_BYTES;
            case METRICS -> METRICS_TARGET_SHARD_SIZE_BYTES;
            case SEARCH -> SEARCH_TARGET_SHARD_SIZE_BYTES;
            case ANALYTICS -> ANALYTICS_TARGET_SHARD_SIZE_BYTES;
            default -> DEFAULT_TARGET_SHARD_SIZE_BYTES;
        };
    }

    private int calculateByWriteLoad(long writeRateDocsPerSec, WorkloadType workloadType) {
        if (writeRateDocsPerSec <= 0) {
            return MIN_SHARDS;
        }

        // Adjust max docs per shard based on workload type
        long maxDocsPerShardPerSec = MAX_DOCS_PER_SHARD_PER_SEC;
        if (workloadType == WorkloadType.LOGS || workloadType == WorkloadType.METRICS) {
            // Logs and metrics can handle higher write rates per shard
            maxDocsPerShardPerSec *= 2;
        }

        return (int) Math.ceil((double) writeRateDocsPerSec / maxDocsPerShardPerSec);
    }

    private int calculateBySearchLoad(long searchRateQPS) {
        if (searchRateQPS <= 0) {
            return MIN_SHARDS;
        }

        return (int) Math.ceil((double) searchRateQPS / MAX_QPS_PER_SHARD);
    }

    private int calculateByTopology(int nodeCount) {
        if (nodeCount <= 0) {
            return MIN_SHARDS;
        }

        // Target: 1-2 shards per node for even distribution
        return nodeCount * DEFAULT_SHARDS_PER_NODE;
    }

    private int applyWorkloadAdjustments(int shards, WorkloadType workloadType) {
        // Apply workload-specific adjustments
        if (workloadType == WorkloadType.SEARCH) {
            // Search workloads benefit from more parallelism
            return Math.max(shards, 3);
        } else if (workloadType == WorkloadType.LOGS || workloadType == WorkloadType.METRICS) {
            // Time-series data can use fewer shards if size-constrained
            return shards;
        }
        return shards;
    }

    private ShardRecommendation.Confidence calculateConfidence(IndexCreationContext context) {
        int inputsProvided = 0;
        int totalInputs = 4; // data size, write rate, search rate, node count

        if (context.getExpectedDataSize() > 0) {
            inputsProvided++;
        }
        if (context.getWriteRate() > 0) {
            inputsProvided++;
        }
        if (context.getSearchRate() > 0) {
            inputsProvided++;
        }
        if (context.getNodeCount() > 0) {
            inputsProvided++;
        }

        double confidenceScore = (double) inputsProvided / totalInputs;

        if (confidenceScore >= 0.9) {
            return ShardRecommendation.Confidence.VERY_HIGH;
        } else if (confidenceScore >= 0.7) {
            return ShardRecommendation.Confidence.HIGH;
        } else if (confidenceScore >= 0.5) {
            return ShardRecommendation.Confidence.MEDIUM;
        } else {
            return ShardRecommendation.Confidence.LOW;
        }
    }

    private Map<String, String> buildRationale(
        int shardsBySize,
        int shardsByWriteLoad,
        int shardsBySearchLoad,
        int shardsByTopology,
        int recommendedShards,
        long expectedDataSizeBytes,
        long writeRateDocsPerSec,
        long searchRateQPS,
        int nodeCount,
        WorkloadType workloadType
    ) {
        Map<String, String> rationale = new HashMap<>();

        // Data size rationale
        if (expectedDataSizeBytes > 0) {
            long targetSizeGB = getTargetShardSize(workloadType) / (1024L * 1024 * 1024);
            long expectedSizeGB = expectedDataSizeBytes / (1024L * 1024 * 1024);
            rationale.put(
                "by_data_size",
                String.format(Locale.ROOT, "%dGB ÷ %dGB target = %d shards", expectedSizeGB, targetSizeGB, shardsBySize)
            );
        }

        // Write load rationale
        if (writeRateDocsPerSec > 0) {
            long maxDocs = MAX_DOCS_PER_SHARD_PER_SEC;
            if (workloadType == WorkloadType.LOGS || workloadType == WorkloadType.METRICS) {
                maxDocs *= 2;
            }
            rationale.put(
                "by_write_load",
                String.format(Locale.ROOT, "%d docs/sec ÷ %d max/shard = %d shards", writeRateDocsPerSec, maxDocs, shardsByWriteLoad)
            );
        }

        // Search load rationale
        if (searchRateQPS > 0) {
            rationale.put(
                "by_search_load",
                String.format(Locale.ROOT, "%d QPS ÷ %d max/shard = %d shards", searchRateQPS, MAX_QPS_PER_SHARD, shardsBySearchLoad)
            );
        }

        // Topology rationale
        if (nodeCount > 0) {
            rationale.put(
                "by_topology",
                String.format(Locale.ROOT, "%d nodes × %d = %d shards", nodeCount, DEFAULT_SHARDS_PER_NODE, shardsByTopology)
            );
        }

        // Determine limiting factor
        String limitingFactor = "topology";
        int maxConstraint = shardsByTopology;

        if (shardsBySize > maxConstraint) {
            limitingFactor = "data_size";
            maxConstraint = shardsBySize;
        }
        if (shardsByWriteLoad > maxConstraint) {
            limitingFactor = "write_load";
            maxConstraint = shardsByWriteLoad;
        }
        if (shardsBySearchLoad > maxConstraint) {
            limitingFactor = "search_load";
        }

        rationale.put("limiting_factor", limitingFactor);
        rationale.put(
            "explanation",
            String.format(
                Locale.ROOT,
                "Recommended %d shards based on %s constraints",
                recommendedShards,
                limitingFactor.replace('_', ' ')
            )
        );

        return rationale;
    }

    private List<ShardRecommendation.Alternative> calculateAlternatives(int recommendedShards, int nodeCount) {
        List<ShardRecommendation.Alternative> alternatives = new ArrayList<>();

        // Calculate minimum viable configuration (1 shard per node)
        if (nodeCount > 0 && recommendedShards > nodeCount) {
            alternatives.add(
                new ShardRecommendation.Alternative(
                    nodeCount,
                    "Minimum viable (1 shard per node)",
                    "Lower parallelism, potential hotspots"
                )
            );
        }

        // Calculate higher parallelism option
        int higherShards = (int) Math.ceil(recommendedShards * 1.5);
        if (higherShards <= MAX_SHARDS && higherShards != recommendedShards) {
            alternatives.add(
                new ShardRecommendation.Alternative(
                    higherShards,
                    String.format(Locale.ROOT, "Higher parallelism (%d shards)", higherShards),
                    "More overhead, better for high query load"
                )
            );
        }

        // Calculate lower shard count option if recommended is high
        if (recommendedShards > 10) {
            int lowerShards = Math.max(MIN_SHARDS, recommendedShards / 2);
            alternatives.add(
                new ShardRecommendation.Alternative(
                    lowerShards,
                    String.format(Locale.ROOT, "Fewer shards (%d shards)", lowerShards),
                    "Less cluster overhead, larger shard sizes"
                )
            );
        }

        return alternatives;
    }
}

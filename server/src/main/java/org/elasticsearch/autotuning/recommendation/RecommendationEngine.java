/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.recommendation;

import org.elasticsearch.autotuning.metrics.CircuitBreakerMetrics;
import org.elasticsearch.autotuning.metrics.IndexMetrics;
import org.elasticsearch.autotuning.metrics.NodeMetrics;
import org.elasticsearch.autotuning.optimizer.CircuitBreakerOptimizer;
import org.elasticsearch.autotuning.optimizer.HeapSizeOptimizer;
import org.elasticsearch.autotuning.optimizer.RefreshIntervalOptimizer;
import org.elasticsearch.autotuning.optimizer.ReplicaCountOptimizer;
import org.elasticsearch.autotuning.optimizer.ShardCountOptimizer;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.core.TimeValue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Generates configuration recommendations based on metrics.
 * Coordinates the various optimizers to produce actionable recommendations.
 */
public class RecommendationEngine {
    private final ShardCountOptimizer shardCountOptimizer;
    private final ReplicaCountOptimizer replicaCountOptimizer;
    private final RefreshIntervalOptimizer refreshIntervalOptimizer;
    private final HeapSizeOptimizer heapSizeOptimizer;
    private final CircuitBreakerOptimizer circuitBreakerOptimizer;

    public RecommendationEngine(ClusterService clusterService) {
        this.shardCountOptimizer = new ShardCountOptimizer(clusterService);
        this.replicaCountOptimizer = new ReplicaCountOptimizer(clusterService);
        this.refreshIntervalOptimizer = new RefreshIntervalOptimizer();
        this.heapSizeOptimizer = new HeapSizeOptimizer();
        this.circuitBreakerOptimizer = new CircuitBreakerOptimizer();
    }

    /**
     * Generates recommendations for an index based on its metrics.
     *
     * @param metrics the index metrics
     * @param enabledComponents the components enabled for auto-tuning
     * @return list of recommendations
     */
    public List<ConfigurationRecommendation> generateIndexRecommendations(
        IndexMetrics metrics,
        List<String> enabledComponents
    ) {
        List<ConfigurationRecommendation> recommendations = new ArrayList<>();

        // Shard count recommendation
        if (enabledComponents.contains("shards")) {
            ConfigurationRecommendation shardRec = generateShardCountRecommendation(metrics);
            if (shardRec != null) {
                recommendations.add(shardRec);
            }
        }

        // Replica count recommendation
        if (enabledComponents.contains("replicas")) {
            ConfigurationRecommendation replicaRec = generateReplicaCountRecommendation(metrics);
            if (replicaRec != null) {
                recommendations.add(replicaRec);
            }
        }

        // Refresh interval recommendation
        if (enabledComponents.contains("refresh_interval")) {
            ConfigurationRecommendation refreshRec = generateRefreshIntervalRecommendation(metrics);
            if (refreshRec != null) {
                recommendations.add(refreshRec);
            }
        }

        return recommendations;
    }

    private ConfigurationRecommendation generateShardCountRecommendation(IndexMetrics metrics) {
        int currentShardCount = metrics.getCurrentShardCount();
        int recommendedShardCount = shardCountOptimizer.recommendShardCount(metrics);

        // Only recommend if there's a significant difference
        if (currentShardCount == recommendedShardCount) {
            return null;
        }

        String reason = shardCountOptimizer.explainRecommendation(metrics);

        // Changing shard count requires reindex - high impact, requires approval
        return new ConfigurationRecommendation(
            UUID.randomUUID().toString(),
            metrics.getIndexName(),
            "index.number_of_shards",
            currentShardCount,
            recommendedShardCount,
            reason,
            ConfigurationRecommendation.Impact.HIGH,
            ConfigurationRecommendation.Confidence.HIGH,
            false, // Never auto-apply shard count changes
            true,  // Always require approval
            Instant.now()
        );
    }

    private ConfigurationRecommendation generateReplicaCountRecommendation(IndexMetrics metrics) {
        int currentReplicaCount = metrics.getCurrentReplicaCount();
        int recommendedReplicaCount = replicaCountOptimizer.recommendReplicaCount(metrics);

        // Only recommend if there's a difference
        if (currentReplicaCount == recommendedReplicaCount) {
            return null;
        }

        String reason = replicaCountOptimizer.explainRecommendation(metrics);

        // Replica changes are dynamic but require rebalancing - medium impact
        return new ConfigurationRecommendation(
            UUID.randomUUID().toString(),
            metrics.getIndexName(),
            "index.number_of_replicas",
            currentReplicaCount,
            recommendedReplicaCount,
            reason,
            ConfigurationRecommendation.Impact.MEDIUM,
            ConfigurationRecommendation.Confidence.HIGH,
            false, // Can be auto-applied if enabled
            true,  // Require approval by default
            Instant.now()
        );
    }

    private ConfigurationRecommendation generateRefreshIntervalRecommendation(IndexMetrics metrics) {
        TimeValue recommended = refreshIntervalOptimizer.recommendRefreshInterval(metrics);
        TimeValue current = TimeValue.timeValueSeconds(1); // Default, should get from index settings

        // Only recommend if different
        if (current.equals(recommended)) {
            return null;
        }

        String reason = refreshIntervalOptimizer.explainRecommendation(metrics);

        // Refresh interval is dynamic - low impact
        return new ConfigurationRecommendation(
            UUID.randomUUID().toString(),
            metrics.getIndexName(),
            "index.refresh_interval",
            current.toString(),
            recommended.toString(),
            reason,
            ConfigurationRecommendation.Impact.LOW,
            ConfigurationRecommendation.Confidence.VERY_HIGH,
            true,  // Safe to auto-apply
            false, // No approval needed
            Instant.now()
        );
    }

    /**
     * Generates recommendations for a node based on its metrics.
     *
     * @param metrics the node metrics
     * @return list of recommendations
     */
    public List<ConfigurationRecommendation> generateNodeRecommendations(NodeMetrics metrics) {
        List<ConfigurationRecommendation> recommendations = new ArrayList<>();

        // Heap size recommendation
        if (heapSizeOptimizer.needsHeapAdjustment(metrics)) {
            ConfigurationRecommendation heapRec = generateHeapSizeRecommendation(metrics);
            if (heapRec != null) {
                recommendations.add(heapRec);
            }
        }

        return recommendations;
    }

    private ConfigurationRecommendation generateHeapSizeRecommendation(NodeMetrics metrics) {
        var recommended = heapSizeOptimizer.recommendHeapSize(metrics);
        String reason = heapSizeOptimizer.explainRecommendation(metrics);

        // Heap size changes require restart - critical impact
        return new ConfigurationRecommendation(
            UUID.randomUUID().toString(),
            null, // Node-level setting
            "node.heap_size",
            metrics.getMaxHeapBytes() + " bytes",
            recommended.toString(),
            reason,
            ConfigurationRecommendation.Impact.CRITICAL,
            ConfigurationRecommendation.Confidence.HIGH,
            false, // Never auto-apply
            true,  // Always require approval
            Instant.now()
        );
    }

    /**
     * Generates circuit breaker recommendations based on metrics.
     *
     * @param metrics the circuit breaker metrics
     * @return list of recommendations
     */
    public List<ConfigurationRecommendation> generateCircuitBreakerRecommendations(CircuitBreakerMetrics metrics) {
        List<ConfigurationRecommendation> recommendations = new ArrayList<>();

        // Request breaker
        String requestExplanation = circuitBreakerOptimizer.explainRecommendation(metrics, "request");
        if (requestExplanation != null) {
            double recommendedLimit = circuitBreakerOptimizer.recommendBreakerLimit(metrics, "request");
            recommendations.add(
                new ConfigurationRecommendation(
                    UUID.randomUUID().toString(),
                    null,
                    "indices.breaker.request.limit",
                    "60%", // Default value
                    String.format("%.0f%%", recommendedLimit * 100),
                    requestExplanation,
                    ConfigurationRecommendation.Impact.LOW,
                    ConfigurationRecommendation.Confidence.MEDIUM,
                    false,
                    true,
                    Instant.now()
                )
            );
        }

        return recommendations;
    }
}

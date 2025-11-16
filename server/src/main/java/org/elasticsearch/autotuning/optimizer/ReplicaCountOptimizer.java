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
 * Optimizes replica count for indices based on search rate,
 * criticality, and cluster topology.
 */
public class ReplicaCountOptimizer {
    private final ClusterService clusterService;

    // High query load threshold (QPS)
    private static final long HIGH_QUERY_LOAD_THRESHOLD = 100;

    // Default replica count for critical indices
    private static final int CRITICAL_INDEX_REPLICAS = 2;

    // Default replica count for normal indices
    private static final int DEFAULT_REPLICAS = 1;

    public ReplicaCountOptimizer(ClusterService clusterService) {
        this.clusterService = clusterService;
    }

    /**
     * Recommends the optimal replica count for an index based on its metrics.
     *
     * @param metrics the index metrics
     * @return recommended replica count
     */
    public int recommendReplicaCount(IndexMetrics metrics) {
        long searchRate = metrics.getSearchRateQPS();
        boolean isCritical = metrics.isCriticalIndex();
        int nodeCount = clusterService.state().nodes().getDataNodes().size();

        // Single node cluster - no replicas
        if (nodeCount <= 1) {
            return 0;
        }

        // High query load → more replicas for read scaling
        if (searchRate > HIGH_QUERY_LOAD_THRESHOLD) {
            return Math.min(CRITICAL_INDEX_REPLICAS, nodeCount - 1);
        }

        // Critical data → more replicas for durability
        if (isCritical) {
            return Math.min(CRITICAL_INDEX_REPLICAS, nodeCount - 1);
        }

        // Default: 1 replica (balance of durability and resource usage)
        return Math.min(DEFAULT_REPLICAS, nodeCount - 1);
    }

    /**
     * Provides a detailed explanation for the recommended replica count.
     *
     * @param metrics the index metrics
     * @return explanation string
     */
    public String explainRecommendation(IndexMetrics metrics) {
        int recommended = recommendReplicaCount(metrics);
        long searchRate = metrics.getSearchRateQPS();
        boolean isCritical = metrics.isCriticalIndex();
        int nodeCount = clusterService.state().nodes().getDataNodes().size();

        StringBuilder explanation = new StringBuilder();
        explanation.append(String.format("Recommended %d replica(s). ", recommended));

        if (nodeCount <= 1) {
            explanation.append("Single node cluster, no replicas needed.");
        } else if (searchRate > HIGH_QUERY_LOAD_THRESHOLD) {
            explanation.append(String.format(
                "High search rate (%d QPS) requires additional replicas for read scaling.",
                searchRate
            ));
        } else if (isCritical) {
            explanation.append("Critical index requires additional replicas for durability.");
        } else {
            explanation.append("Standard replica count for balanced durability and resource usage.");
        }

        return explanation.toString();
    }
}

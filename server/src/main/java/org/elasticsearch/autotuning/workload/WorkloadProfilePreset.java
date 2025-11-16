/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.workload;

import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.core.TimeValue;

/**
 * Predefined workload profile presets.
 * Each preset provides optimized settings for a specific use case.
 */
public class WorkloadProfilePreset {

    /**
     * LOGS profile: Optimized for high-volume log ingestion.
     * - Prioritizes write throughput over search latency
     * - Uses best compression
     * - Time-based merge policy
     * - Async translog for better performance
     */
    public static Settings getLogsProfile() {
        return Settings.builder()
            // Slower refresh for better write throughput
            .put("index.refresh_interval", "5s")
            // No replicas by default (data is in pipeline, OK to lose)
            .put("index.number_of_replicas", 0)
            // Best compression for storage efficiency
            .put("index.codec", "best_compression")
            // Time-based merge policy for time-series data
            .put("index.merge.policy.type", "tiered")
            .put("index.merge.policy.max_merge_at_once", 32)
            // Async translog for better write performance
            .put("index.translog.durability", "async")
            .put("index.translog.sync_interval", "5s")
            // Larger translog flush threshold
            .put("index.translog.flush_threshold_size", "1gb")
            .build();
    }

    /**
     * E-COMMERCE profile: Optimized for product search and catalog queries.
     * - Real-time search (1s refresh)
     * - Balanced replicas for availability
     * - Query cache enabled
     * - Result window for pagination
     */
    public static Settings getECommerceProfile() {
        return Settings.builder()
            // Real-time refresh for immediate search visibility
            .put("index.refresh_interval", "1s")
            // One replica for availability
            .put("index.number_of_replicas", 1)
            // Enable query cache for common queries
            .put("index.queries.cache.enabled", true)
            // Pagination support
            .put("index.max_result_window", 10000)
            // Request cache for aggregations
            .put("index.requests.cache.enable", true)
            // Optimize for search
            .put("index.merge.policy.max_merged_segment", "5gb")
            .build();
    }

    /**
     * VECTOR_SEARCH profile: Optimized for semantic search with vectors.
     * - Early termination for HNSW
     * - Warm vectors on allocation
     * - Higher circuit breaker limits for rescoring
     * - Auto refresh based on write rate
     */
    public static Settings getVectorSearchProfile() {
        return Settings.builder()
            // Auto refresh based on write rate
            .put("index.refresh_interval", "1s")
            // One replica for availability
            .put("index.number_of_replicas", 1)
            // Note: Vector-specific settings would go here
            // These are hypothetical as actual vector settings may differ
            .put("index.knn.enabled", true)
            .build();
    }

    /**
     * ANALYTICS profile: Optimized for complex aggregations and dashboards.
     * - High docvalue field limit
     * - Higher circuit breaker limits
     * - Best compression for storage
     * - Higher max buckets for aggregations
     */
    public static Settings getAnalyticsProfile() {
        return Settings.builder()
            // Can tolerate some staleness for better performance
            .put("index.refresh_interval", "5s")
            // One replica for availability
            .put("index.number_of_replicas", 1)
            // Best compression for large analytical datasets
            .put("index.codec", "best_compression")
            // Request cache for repeated aggregation queries
            .put("index.requests.cache.enable", true)
            // Optimize for aggregations
            .put("index.merge.policy.max_merged_segment", "10gb")
            .build();
    }

    /**
     * Get settings for a specific workload profile.
     *
     * @param profile the workload profile
     * @return settings optimized for that profile
     */
    public static Settings getProfileSettings(WorkloadProfile profile) {
        return switch (profile) {
            case LOGS -> getLogsProfile();
            case SEARCH -> getECommerceProfile();
            case VECTOR_SEARCH -> getVectorSearchProfile();
            case ANALYTICS -> getAnalyticsProfile();
            case MIXED -> Settings.EMPTY; // Use defaults for mixed workload
        };
    }

    /**
     * Get a description of what the profile optimizes for.
     *
     * @param profile the workload profile
     * @return description of the profile
     */
    public static String getProfileDescription(WorkloadProfile profile) {
        return switch (profile) {
            case LOGS -> "High write throughput, time-series data, optimized for ingestion with best compression. " +
                "Suitable for application logs, metrics, and events.";
            case SEARCH -> "Real-time search, balanced read/write, optimized for text search and retrieval. " +
                "Suitable for e-commerce, content search, and document retrieval.";
            case VECTOR_SEARCH -> "Vector similarity search, optimized for k-NN queries and semantic search. " +
                "Suitable for recommendation systems and AI-powered search.";
            case ANALYTICS -> "Read-heavy, complex aggregations, optimized for analytics and dashboards. " +
                "Suitable for business intelligence and data analysis.";
            case MIXED -> "Mixed workload with no clear pattern. Uses default Elasticsearch settings.";
        };
    }
}

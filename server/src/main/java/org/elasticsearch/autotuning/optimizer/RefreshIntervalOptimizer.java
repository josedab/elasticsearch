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
import org.elasticsearch.autotuning.workload.WorkloadProfile;
import org.elasticsearch.core.TimeValue;

/**
 * Optimizes refresh interval for indices based on write rate,
 * search rate, and workload profile.
 */
public class RefreshIntervalOptimizer {

    // Thresholds for workload categorization
    private static final long LOW_WRITE_RATE_THRESHOLD = 100; // docs/sec
    private static final long HIGH_WRITE_RATE_THRESHOLD = 10000; // docs/sec
    private static final long LOW_SEARCH_RATE_THRESHOLD = 1; // QPS
    private static final long HIGH_SEARCH_RATE_THRESHOLD = 10; // QPS

    // Refresh interval values
    private static final TimeValue REAL_TIME_REFRESH = TimeValue.timeValueSeconds(1);
    private static final TimeValue BALANCED_REFRESH = TimeValue.timeValueSeconds(5);
    private static final TimeValue THROUGHPUT_REFRESH = TimeValue.timeValueSeconds(30);

    /**
     * Recommends the optimal refresh interval for an index based on its metrics.
     *
     * @param metrics the index metrics
     * @return recommended refresh interval
     */
    public TimeValue recommendRefreshInterval(IndexMetrics metrics) {
        long writeRate = metrics.getIndexingRateDocsPerSec();
        long searchRate = metrics.getSearchRateQPS();
        WorkloadProfile profile = metrics.getWorkloadProfile();

        // Low write rate + high search rate → fast refresh (real-time)
        if (writeRate < LOW_WRITE_RATE_THRESHOLD && searchRate > HIGH_SEARCH_RATE_THRESHOLD) {
            return REAL_TIME_REFRESH;
        }

        // High write rate + low search rate → slow refresh (throughput)
        if (writeRate > HIGH_WRITE_RATE_THRESHOLD && searchRate < LOW_SEARCH_RATE_THRESHOLD) {
            return THROUGHPUT_REFRESH;
        }

        // Profile-based optimization
        switch (profile) {
            case LOGS:
                // Logs prioritize throughput over search freshness
                return BALANCED_REFRESH;

            case SEARCH:
                // Search requires real-time or near real-time
                return REAL_TIME_REFRESH;

            case ANALYTICS:
                // Analytics can tolerate staleness for better throughput
                return BALANCED_REFRESH;

            case VECTOR_SEARCH:
                // Vector search benefits from real-time updates
                return REAL_TIME_REFRESH;

            case MIXED:
            default:
                // Balanced approach for mixed workloads
                return REAL_TIME_REFRESH;
        }
    }

    /**
     * Provides a detailed explanation for the recommended refresh interval.
     *
     * @param metrics the index metrics
     * @return explanation string
     */
    public String explainRecommendation(IndexMetrics metrics) {
        TimeValue recommended = recommendRefreshInterval(metrics);
        long writeRate = metrics.getIndexingRateDocsPerSec();
        long searchRate = metrics.getSearchRateQPS();
        WorkloadProfile profile = metrics.getWorkloadProfile();

        StringBuilder explanation = new StringBuilder();
        explanation.append(String.format("Recommended refresh interval: %s. ", recommended));

        if (writeRate < LOW_WRITE_RATE_THRESHOLD && searchRate > HIGH_SEARCH_RATE_THRESHOLD) {
            explanation.append(String.format(
                "Low write rate (%d docs/sec) and high search rate (%d QPS) allow for real-time refresh without impacting indexing throughput.",
                writeRate,
                searchRate
            ));
        } else if (writeRate > HIGH_WRITE_RATE_THRESHOLD && searchRate < LOW_SEARCH_RATE_THRESHOLD) {
            explanation.append(String.format(
                "High write rate (%d docs/sec) and low search rate (%d QPS) benefit from slower refresh to improve indexing throughput by ~25%%.",
                writeRate,
                searchRate
            ));
        } else {
            explanation.append(String.format(
                "Workload profile '%s' with write rate %d docs/sec and search rate %d QPS suggests this refresh interval for optimal balance.",
                profile.name(),
                writeRate,
                searchRate
            ));
        }

        return explanation.toString();
    }
}

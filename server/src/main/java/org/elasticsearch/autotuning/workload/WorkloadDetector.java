/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.workload;

import org.elasticsearch.autotuning.metrics.IndexMetrics;

/**
 * Detects and classifies workload patterns for Elasticsearch indices.
 * Analyzes index metrics to determine the optimal workload profile.
 */
public class WorkloadDetector {

    // Threshold constants for workload classification
    private static final long HIGH_WRITE_RATE_THRESHOLD = 1000; // docs/sec
    private static final long LOW_SEARCH_RATE_THRESHOLD = 10; // QPS
    private static final float HIGH_AGGREGATION_RATIO_THRESHOLD = 0.5f;
    private static final float LOW_AGGREGATION_RATIO_THRESHOLD = 0.1f;
    private static final int READ_HEAVY_MULTIPLIER = 2;

    /**
     * Detects the workload profile based on index metrics.
     *
     * @param metrics the index metrics to analyze
     * @return the detected workload profile
     */
    public WorkloadProfile detectProfile(IndexMetrics metrics) {
        if (metrics == null) {
            return WorkloadProfile.MIXED;
        }

        long writeRate = metrics.getIndexingRateDocsPerSec();
        long searchRate = metrics.getSearchRateQPS();
        float aggRatio = metrics.getAggregationRatio();
        boolean hasVectors = metrics.hasVectorFields();
        boolean isTimeSeries = metrics.isTimeSeries();

        // Logs: High write rate, time-series, low search rate
        if (isTimeSeries && writeRate > HIGH_WRITE_RATE_THRESHOLD && searchRate < LOW_SEARCH_RATE_THRESHOLD) {
            return WorkloadProfile.LOGS;
        }

        // Vector Search: Has vector fields and low aggregation ratio
        if (hasVectors && aggRatio < LOW_AGGREGATION_RATIO_THRESHOLD) {
            return WorkloadProfile.VECTOR_SEARCH;
        }

        // Analytics: High aggregation ratio
        if (aggRatio > HIGH_AGGREGATION_RATIO_THRESHOLD) {
            return WorkloadProfile.ANALYTICS;
        }

        // Search: Read-heavy (search rate > 2× write rate)
        if (searchRate > writeRate * READ_HEAVY_MULTIPLIER) {
            return WorkloadProfile.SEARCH;
        }

        // Default to mixed if no clear pattern
        return WorkloadProfile.MIXED;
    }

    /**
     * Determines if the workload pattern has changed significantly.
     *
     * @param previous the previous workload profile
     * @param current the current workload profile
     * @return true if the workload has changed significantly
     */
    public boolean hasWorkloadChanged(WorkloadProfile previous, WorkloadProfile current) {
        if (previous == null || current == null) {
            return false;
        }
        // MIXED profile changes are not significant
        if (previous == WorkloadProfile.MIXED || current == WorkloadProfile.MIXED) {
            return false;
        }
        return previous != current;
    }
}

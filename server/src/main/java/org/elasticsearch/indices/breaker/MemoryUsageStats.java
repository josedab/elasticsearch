/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

/**
 * Statistical analysis of memory usage patterns over time.
 * Used by the adaptive circuit breaker to determine optimal limits.
 */
public record MemoryUsageStats(
    long p50UsageBytes,
    long p95UsageBytes,
    long p99UsageBytes,
    int tripsLast24h,
    int tripsLast7d,
    MemoryTrend trend
) {

    public enum MemoryTrend {
        INCREASING,
        STABLE,
        DECREASING
    }

    /**
     * Creates memory usage statistics.
     *
     * @param p50UsageBytes 50th percentile (median) memory usage in bytes
     * @param p95UsageBytes 95th percentile memory usage in bytes
     * @param p99UsageBytes 99th percentile memory usage in bytes
     * @param tripsLast24h number of circuit breaker trips in the last 24 hours
     * @param tripsLast7d number of circuit breaker trips in the last 7 days
     * @param trend the detected memory usage trend
     */
    public MemoryUsageStats {
        if (p50UsageBytes < 0) {
            throw new IllegalArgumentException("p50UsageBytes must be non-negative");
        }
        if (p95UsageBytes < 0) {
            throw new IllegalArgumentException("p95UsageBytes must be non-negative");
        }
        if (p99UsageBytes < 0) {
            throw new IllegalArgumentException("p99UsageBytes must be non-negative");
        }
        if (tripsLast24h < 0) {
            throw new IllegalArgumentException("tripsLast24h must be non-negative");
        }
        if (tripsLast7d < 0) {
            throw new IllegalArgumentException("tripsLast7d must be non-negative");
        }
        if (trend == null) {
            throw new IllegalArgumentException("trend cannot be null");
        }
    }

    /**
     * Returns true if there have been recent circuit breaker trips.
     *
     * @return true if trips occurred in the last 24 hours
     */
    public boolean hasRecentTrips() {
        return tripsLast24h > 0;
    }

    /**
     * Returns true if the memory usage is trending upward.
     *
     * @return true if trend is increasing
     */
    public boolean isIncreasing() {
        return trend == MemoryTrend.INCREASING;
    }

    /**
     * Returns true if the memory usage is stable.
     *
     * @return true if trend is stable
     */
    public boolean isStable() {
        return trend == MemoryTrend.STABLE;
    }

    /**
     * Returns true if the memory usage is trending downward.
     *
     * @return true if trend is decreasing
     */
    public boolean isDecreasing() {
        return trend == MemoryTrend.DECREASING;
    }
}

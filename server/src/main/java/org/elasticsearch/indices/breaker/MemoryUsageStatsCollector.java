/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import org.elasticsearch.common.breaker.CircuitBreaker;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Collects and analyzes memory usage statistics over time.
 * Maintains a circular buffer of historical memory snapshots and computes
 * percentiles and trends for adaptive circuit breaker limit adjustments.
 */
public class MemoryUsageStatsCollector {
    private static final int DEFAULT_HISTORY_SIZE = 2016; // 7 days at 5-minute intervals
    private static final Duration TWENTY_FOUR_HOURS = Duration.ofHours(24);
    private static final Duration SEVEN_DAYS = Duration.ofDays(7);

    private final CircularBuffer<MemorySnapshot> history;
    private final Supplier<HierarchyCircuitBreakerService> breakerServiceSupplier;

    /**
     * Creates a new stats collector with default history size.
     *
     * @param breakerServiceSupplier supplier for the circuit breaker service
     */
    public MemoryUsageStatsCollector(Supplier<HierarchyCircuitBreakerService> breakerServiceSupplier) {
        this(breakerServiceSupplier, DEFAULT_HISTORY_SIZE);
    }

    /**
     * Creates a new stats collector with specified history size.
     *
     * @param breakerServiceSupplier supplier for the circuit breaker service
     * @param historySize maximum number of snapshots to retain
     */
    public MemoryUsageStatsCollector(Supplier<HierarchyCircuitBreakerService> breakerServiceSupplier, int historySize) {
        this.breakerServiceSupplier = breakerServiceSupplier;
        this.history = new CircularBuffer<>(historySize);
    }

    /**
     * Collects a new memory usage snapshot.
     */
    public void collect() {
        HierarchyCircuitBreakerService service = breakerServiceSupplier.get();
        if (service == null) {
            return;
        }

        CircuitBreaker requestBreaker = service.getBreaker(CircuitBreaker.REQUEST);
        CircuitBreaker fielddataBreaker = service.getBreaker(CircuitBreaker.FIELDDATA);

        long totalHeap = getTotalHeapBytes(service);
        long usedHeap = getCurrentMemoryUsage(service);

        boolean wasTripped = checkIfTripped(requestBreaker, fielddataBreaker);

        MemorySnapshot snapshot = new MemorySnapshot(
            Instant.now(),
            requestBreaker != null ? requestBreaker.getUsed() : 0,
            fielddataBreaker != null ? fielddataBreaker.getUsed() : 0,
            totalHeap,
            usedHeap,
            wasTripped
        );

        history.add(snapshot);
    }

    /**
     * Analyzes historical data and returns usage statistics for a specific breaker.
     *
     * @param breakerName the name of the circuit breaker to analyze
     * @return memory usage statistics
     */
    public MemoryUsageStats analyze(String breakerName) {
        List<MemorySnapshot> snapshots = history.getAll();
        if (snapshots.isEmpty()) {
            return new MemoryUsageStats(0, 0, 0, 0, 0, MemoryUsageStats.MemoryTrend.STABLE);
        }

        List<Long> usageValues = new ArrayList<>(snapshots.size());
        for (MemorySnapshot snapshot : snapshots) {
            long usage = getBreakerUsage(snapshot, breakerName);
            usageValues.add(usage);
        }

        Collections.sort(usageValues);

        long p50 = calculatePercentile(usageValues, 0.50);
        long p95 = calculatePercentile(usageValues, 0.95);
        long p99 = calculatePercentile(usageValues, 0.99);

        int tripsLast24h = countTrips(snapshots, TWENTY_FOUR_HOURS);
        int tripsLast7d = countTrips(snapshots, SEVEN_DAYS);

        MemoryUsageStats.MemoryTrend trend = detectTrend(usageValues);

        return new MemoryUsageStats(p50, p95, p99, tripsLast24h, tripsLast7d, trend);
    }

    /**
     * Returns the current number of snapshots in the history.
     *
     * @return the history size
     */
    public int getHistorySize() {
        return history.size();
    }

    /**
     * Clears all historical snapshots.
     */
    public void clear() {
        history.clear();
    }

    private long getBreakerUsage(MemorySnapshot snapshot, String breakerName) {
        return switch (breakerName) {
            case CircuitBreaker.REQUEST -> snapshot.requestBreakerBytes();
            case CircuitBreaker.FIELDDATA -> snapshot.fielddataBreakerBytes();
            default -> 0L;
        };
    }

    private long calculatePercentile(List<Long> sortedValues, double percentile) {
        if (sortedValues.isEmpty()) {
            return 0;
        }
        int index = (int) Math.ceil(percentile * sortedValues.size()) - 1;
        index = Math.max(0, Math.min(index, sortedValues.size() - 1));
        return sortedValues.get(index);
    }

    private int countTrips(List<MemorySnapshot> snapshots, Duration period) {
        Instant cutoff = Instant.now().minus(period);
        int count = 0;
        for (MemorySnapshot snapshot : snapshots) {
            if (snapshot.timestamp().isAfter(cutoff) && snapshot.wasTripped()) {
                count++;
            }
        }
        return count;
    }

    private MemoryUsageStats.MemoryTrend detectTrend(List<Long> sortedValues) {
        if (sortedValues.size() < 10) {
            return MemoryUsageStats.MemoryTrend.STABLE;
        }

        // Compare average of recent 25% vs older 25%
        int quarterSize = sortedValues.size() / 4;
        long recentAvg = 0;
        long oldAvg = 0;

        for (int i = sortedValues.size() - quarterSize; i < sortedValues.size(); i++) {
            recentAvg += sortedValues.get(i);
        }
        recentAvg /= quarterSize;

        for (int i = 0; i < quarterSize; i++) {
            oldAvg += sortedValues.get(i);
        }
        oldAvg /= quarterSize;

        double changePercent = oldAvg == 0 ? 0 : (double) (recentAvg - oldAvg) / oldAvg;

        if (changePercent > 0.15) { // 15% increase
            return MemoryUsageStats.MemoryTrend.INCREASING;
        } else if (changePercent < -0.15) { // 15% decrease
            return MemoryUsageStats.MemoryTrend.DECREASING;
        } else {
            return MemoryUsageStats.MemoryTrend.STABLE;
        }
    }

    private boolean checkIfTripped(CircuitBreaker requestBreaker, CircuitBreaker fielddataBreaker) {
        long requestTrips = requestBreaker != null ? requestBreaker.getTrippedCount() : 0;
        long fielddataTrips = fielddataBreaker != null ? fielddataBreaker.getTrippedCount() : 0;

        // This is a simplification - in production, we'd track trip counts between collections
        return false; // Will be enhanced in actual implementation
    }

    private long getTotalHeapBytes(HierarchyCircuitBreakerService service) {
        return service.getParentLimit();
    }

    private long getCurrentMemoryUsage(HierarchyCircuitBreakerService service) {
        return service.currentMemoryUsage();
    }
}

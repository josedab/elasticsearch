/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.optimizer;

import org.elasticsearch.autotuning.metrics.CircuitBreakerMetrics;
import org.elasticsearch.logging.LogManager;
import org.elasticsearch.logging.Logger;

/**
 * Optimizes circuit breaker limits based on actual memory usage patterns.
 * Adjusts breaker limits to balance between preventing OOM and allowing
 * legitimate memory usage.
 */
public class CircuitBreakerOptimizer {
    private static final Logger logger = LogManager.getLogger(CircuitBreakerOptimizer.class);

    // Minimum sample count before making adjustments
    private static final long MIN_SAMPLE_COUNT = 1000;

    // Thresholds for headroom detection
    private static final double LOW_USAGE_THRESHOLD = 0.4; // 40% of heap
    private static final double HIGH_USAGE_THRESHOLD = 0.55; // 55% of heap

    // Trip count threshold
    private static final int HIGH_TRIP_COUNT_THRESHOLD = 10;

    // Adjustment factors
    private static final double INCREASE_FACTOR = 1.5;
    private static final double DECREASE_FACTOR = 0.95;

    // Breaker limit bounds
    private static final double MIN_BREAKER_LIMIT = 0.5; // 50%
    private static final double MAX_BREAKER_LIMIT = 0.7; // 70%

    /**
     * Calculates the optimal circuit breaker limit based on metrics.
     *
     * @param metrics the circuit breaker metrics
     * @param breakerType the type of breaker (request, field_data, etc.)
     * @return recommended breaker limit as fraction of heap (0.0-1.0)
     */
    public double recommendBreakerLimit(CircuitBreakerMetrics metrics, String breakerType) {
        // Need sufficient samples before making recommendations
        if (metrics.getSampleCount() < MIN_SAMPLE_COUNT) {
            logger.debug("Insufficient samples ({}) for circuit breaker optimization", metrics.getSampleCount());
            return -1.0; // Indicate no recommendation
        }

        long peakUsage = getBreakerPeakUsage(metrics, breakerType);
        long totalHeap = metrics.getTotalHeapBytes();
        int tripCount = metrics.getTripCount();

        if (totalHeap == 0) {
            return -1.0;
        }

        double peakRatio = peakUsage / (double) totalHeap;

        // If consistent headroom (>20%), consider increasing limits
        if (peakRatio < LOW_USAGE_THRESHOLD) {
            double newLimit = Math.min(MAX_BREAKER_LIMIT, peakRatio * INCREASE_FACTOR);
            logger.debug(
                "Circuit breaker {} has significant headroom (peak: {:.1f}%), recommending increase to {:.1f}%",
                breakerType,
                peakRatio * 100,
                newLimit * 100
            );
            return newLimit;
        }

        // If frequent trips near limit, decrease slightly for safety margin
        if (tripCount > HIGH_TRIP_COUNT_THRESHOLD && peakRatio > HIGH_USAGE_THRESHOLD) {
            double newLimit = Math.max(MIN_BREAKER_LIMIT, peakRatio * DECREASE_FACTOR);
            logger.debug(
                "Circuit breaker {} has frequent trips ({} trips, peak: {:.1f}%), recommending decrease to {:.1f}%",
                breakerType,
                tripCount,
                peakRatio * 100,
                newLimit * 100
            );
            return newLimit;
        }

        // Current limit is appropriate
        return -1.0;
    }

    private long getBreakerPeakUsage(CircuitBreakerMetrics metrics, String breakerType) {
        return switch (breakerType) {
            case "request" -> metrics.getRequestBreakerPeakBytes();
            case "field_data", "fielddata" -> metrics.getFieldDataBreakerPeakBytes();
            default -> {
                logger.warn("Unknown breaker type: {}", breakerType);
                yield 0L;
            }
        };
    }

    /**
     * Provides a detailed explanation for the recommended breaker limit.
     *
     * @param metrics the circuit breaker metrics
     * @param breakerType the type of breaker
     * @return explanation string, or null if no recommendation
     */
    public String explainRecommendation(CircuitBreakerMetrics metrics, String breakerType) {
        double recommended = recommendBreakerLimit(metrics, breakerType);

        if (recommended < 0) {
            return null; // No recommendation
        }

        long peakUsage = getBreakerPeakUsage(metrics, breakerType);
        long totalHeap = metrics.getTotalHeapBytes();
        double peakRatio = peakUsage / (double) totalHeap;
        int tripCount = metrics.getTripCount();

        StringBuilder explanation = new StringBuilder();
        explanation.append(String.format(
            "Recommended %s circuit breaker limit: %.1f%% of heap. ",
            breakerType,
            recommended * 100
        ));

        if (peakRatio < LOW_USAGE_THRESHOLD) {
            explanation.append(String.format(
                "Peak usage is only %.1f%% of heap with %d samples. Consistent headroom suggests limit can be increased.",
                peakRatio * 100,
                metrics.getSampleCount()
            ));
        } else if (tripCount > HIGH_TRIP_COUNT_THRESHOLD) {
            explanation.append(String.format(
                "Breaker has tripped %d times with peak usage at %.1f%% of heap. Adding safety margin to prevent OOM.",
                tripCount,
                peakRatio * 100
            ));
        }

        return explanation.toString();
    }
}

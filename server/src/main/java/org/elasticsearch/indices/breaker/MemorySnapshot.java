/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import java.time.Instant;

/**
 * A snapshot of memory usage at a specific point in time.
 * Used for tracking historical memory patterns for adaptive circuit breaker adjustments.
 */
public record MemorySnapshot(
    Instant timestamp,
    long requestBreakerBytes,
    long fielddataBreakerBytes,
    long totalHeapBytes,
    long usedHeapBytes,
    boolean wasTripped
) {

    /**
     * Creates a new memory snapshot.
     *
     * @param timestamp the time when the snapshot was taken
     * @param requestBreakerBytes bytes used by the request circuit breaker
     * @param fielddataBreakerBytes bytes used by the fielddata circuit breaker
     * @param totalHeapBytes total heap size
     * @param usedHeapBytes currently used heap bytes
     * @param wasTripped whether any circuit breaker was tripped at this time
     */
    public MemorySnapshot {
        if (timestamp == null) {
            throw new IllegalArgumentException("timestamp cannot be null");
        }
        if (requestBreakerBytes < 0) {
            throw new IllegalArgumentException("requestBreakerBytes must be non-negative");
        }
        if (fielddataBreakerBytes < 0) {
            throw new IllegalArgumentException("fielddataBreakerBytes must be non-negative");
        }
        if (totalHeapBytes < 0) {
            throw new IllegalArgumentException("totalHeapBytes must be non-negative");
        }
        if (usedHeapBytes < 0) {
            throw new IllegalArgumentException("usedHeapBytes must be non-negative");
        }
    }

    /**
     * Returns the percentage of heap used at this snapshot.
     *
     * @return heap usage percentage (0.0 to 1.0)
     */
    public double getHeapUsagePercent() {
        if (totalHeapBytes == 0) {
            return 0.0;
        }
        return (double) usedHeapBytes / totalHeapBytes;
    }

    /**
     * Returns the percentage of the request breaker limit being used.
     *
     * @return request breaker usage percentage relative to total heap
     */
    public double getRequestBreakerPercent() {
        if (totalHeapBytes == 0) {
            return 0.0;
        }
        return (double) requestBreakerBytes / totalHeapBytes;
    }

    /**
     * Returns the percentage of the fielddata breaker limit being used.
     *
     * @return fielddata breaker usage percentage relative to total heap
     */
    public double getFielddataBreakerPercent() {
        if (totalHeapBytes == 0) {
            return 0.0;
        }
        return (double) fielddataBreakerBytes / totalHeapBytes;
    }
}

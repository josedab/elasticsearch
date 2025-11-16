/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.search.aggregations;

import org.elasticsearch.common.breaker.CircuitBreaker;
import org.elasticsearch.common.breaker.CircuitBreakingException;
import org.elasticsearch.common.unit.ByteSizeValue;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Wrapper for streaming aggregation reducers that enforces memory bounds.
 *
 * <p>This wrapper tracks memory usage of the underlying reducer and:
 * <ul>
 *   <li>Triggers pruning when memory usage exceeds a threshold</li>
 *   <li>Throws CircuitBreakingException if memory limit is exceeded even after pruning</li>
 *   <li>Provides memory usage monitoring for the reduction process</li>
 * </ul>
 *
 * <p><b>Memory Tracking</b>: Uses {@link InternalAggregation#getSerializedSize()} as a proxy
 * for memory usage. This is an approximation but provides reasonable bounds.
 *
 * <p><b>Example Usage</b>:
 * <pre>{@code
 * StreamingAggregatorReducer baseReducer = aggregation.createStreamingReducer(context);
 * StreamingAggregatorReducer bounded = new MemoryBoundedStreamingReducer(
 *     baseReducer,
 *     ByteSizeValue.ofMb(500),  // Max 500MB
 *     0.8                        // Prune at 80% threshold
 * );
 *
 * try {
 *     for (InternalAggregation result : shardResults) {
 *         bounded.accept(result);  // Automatically prunes if needed
 *     }
 *     return bounded.getFinalResult();
 * } finally {
 *     bounded.close();
 * }
 * }</pre>
 */
public class MemoryBoundedStreamingReducer implements StreamingAggregatorReducer {
    private final StreamingAggregatorReducer delegate;
    private final long maxMemoryBytes;
    private final double pruneThresholdRatio;
    private final AtomicLong currentMemoryBytes;
    private final AtomicLong acceptedCount;
    private final AtomicLong pruneCount;

    /**
     * Create a memory-bounded streaming reducer.
     *
     * @param delegate the underlying reducer to wrap
     * @param maxMemory the maximum memory allowed for this reducer
     * @param pruneThresholdRatio ratio (0.0-1.0) at which to trigger pruning (e.g., 0.8 = 80%)
     */
    public MemoryBoundedStreamingReducer(StreamingAggregatorReducer delegate, ByteSizeValue maxMemory, double pruneThresholdRatio) {
        this.delegate = delegate;
        this.maxMemoryBytes = maxMemory.getBytes();
        this.pruneThresholdRatio = Math.max(0.0, Math.min(1.0, pruneThresholdRatio));
        this.currentMemoryBytes = new AtomicLong(0);
        this.acceptedCount = new AtomicLong(0);
        this.pruneCount = new AtomicLong(0);
    }

    /**
     * Convenience constructor with default prune threshold of 0.8 (80%).
     */
    public MemoryBoundedStreamingReducer(StreamingAggregatorReducer delegate, ByteSizeValue maxMemory) {
        this(delegate, maxMemory, 0.8);
    }

    @Override
    public void accept(InternalAggregation aggregation) {
        // Estimate memory usage of this aggregation
        long aggSize = estimateMemoryUsage(aggregation);

        // Check if we're approaching memory limit
        long currentMemory = currentMemoryBytes.get();
        long pruneThreshold = (long) (maxMemoryBytes * pruneThresholdRatio);

        if (currentMemory + aggSize > pruneThreshold) {
            // Aggressively prune before accepting
            synchronized (this) {
                delegate.prune();
                pruneCount.incrementAndGet();

                // Re-estimate current memory after pruning
                InternalAggregation partial = delegate.getPartialResult();
                if (partial != null) {
                    currentMemory = estimateMemoryUsage(partial);
                    currentMemoryBytes.set(currentMemory);
                }
            }
        }

        // Check if we would still exceed hard limit after pruning
        if (currentMemory + aggSize > maxMemoryBytes) {
            throw new CircuitBreakingException(
                "Streaming aggregation reduction would exceed memory limit. "
                    + "Current: "
                    + ByteSizeValue.ofBytes(currentMemory)
                    + ", Adding: "
                    + ByteSizeValue.ofBytes(aggSize)
                    + ", Limit: "
                    + ByteSizeValue.ofBytes(maxMemoryBytes),
                aggSize,
                maxMemoryBytes,
                CircuitBreaker.Durability.TRANSIENT
            );
        }

        // Accept the aggregation
        delegate.accept(aggregation);
        currentMemoryBytes.addAndGet(aggSize);
        acceptedCount.incrementAndGet();
    }

    @Override
    public InternalAggregation getPartialResult() {
        return delegate.getPartialResult();
    }

    @Override
    public InternalAggregation getFinalResult() {
        return delegate.getFinalResult();
    }

    @Override
    public void prune() {
        synchronized (this) {
            delegate.prune();
            pruneCount.incrementAndGet();

            // Update memory estimate after pruning
            InternalAggregation partial = delegate.getPartialResult();
            if (partial != null) {
                currentMemoryBytes.set(estimateMemoryUsage(partial));
            }
        }
    }

    @Override
    public void close() {
        delegate.close();
    }

    /**
     * Get current estimated memory usage in bytes.
     */
    public long getCurrentMemoryBytes() {
        return currentMemoryBytes.get();
    }

    /**
     * Get the number of shard results accepted.
     */
    public long getAcceptedCount() {
        return acceptedCount.get();
    }

    /**
     * Get the number of times pruning was triggered.
     */
    public long getPruneCount() {
        return pruneCount.get();
    }

    /**
     * Get memory usage statistics.
     */
    public MemoryStats getMemoryStats() {
        return new MemoryStats(
            currentMemoryBytes.get(),
            maxMemoryBytes,
            acceptedCount.get(),
            pruneCount.get(),
            (double) currentMemoryBytes.get() / maxMemoryBytes
        );
    }

    /**
     * Estimate memory usage of an aggregation.
     *
     * <p>Uses serialized size as a proxy for memory usage. This is an approximation
     * but provides reasonable bounds for circuit breaking.
     */
    private long estimateMemoryUsage(InternalAggregation aggregation) {
        try {
            // Use serialized size as proxy for memory usage
            long serializedSize = aggregation.getSerializedSize();

            // Apply multiplier to account for in-memory overhead (objects, references, etc.)
            // Typically 2-3x serialized size
            return serializedSize * 2;
        } catch (Exception e) {
            // Fallback to conservative estimate
            return 1024L; // 1KB minimum estimate
        }
    }

    /**
     * Memory usage statistics for monitoring.
     */
    public record MemoryStats(long currentBytes, long maxBytes, long acceptedCount, long pruneCount, double utilizationRatio) {

        @Override
        public String toString() {
            return String.format(
                "Memory[current=%s, max=%s, utilization=%.1f%%, accepted=%d, pruned=%d]",
                ByteSizeValue.ofBytes(currentBytes),
                ByteSizeValue.ofBytes(maxBytes),
                utilizationRatio * 100,
                acceptedCount,
                pruneCount
            );
        }
    }
}

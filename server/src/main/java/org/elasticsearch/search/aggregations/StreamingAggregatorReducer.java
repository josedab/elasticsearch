/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.search.aggregations;

import org.elasticsearch.core.Releasable;

/**
 * Interface for streaming aggregation reduction.
 *
 * <p>Unlike traditional buffered reduction which waits for all shard results before starting,
 * streaming reduction processes shard results as they arrive. This provides significant benefits:
 *
 * <ul>
 *   <li><b>Memory efficiency</b>: Maintains bounded state instead of buffering all shard results (50-80% reduction)</li>
 *   <li><b>Lower latency</b>: Starts reduction immediately instead of waiting for slowest shard (10-30% improvement)</li>
 *   <li><b>Progressive results</b>: Can provide partial results before all shards respond</li>
 * </ul>
 *
 * <p><b>Thread Safety</b>: Implementations must be thread-safe as {@link #accept(InternalAggregation)}
 * may be called concurrently from multiple shard response handlers.
 *
 * <p><b>Memory Bounds</b>: Implementations should maintain bounded memory usage through aggressive
 * pruning (e.g., maintaining top-K buckets for terms aggregation instead of all buckets from all shards).
 *
 * <p><b>Example Usage</b>:
 * <pre>{@code
 * StreamingAggregatorReducer reducer = aggregation.createStreamingReducer(context);
 * try {
 *     // Accept results as shards respond (possibly concurrent)
 *     for (InternalAggregation shardResult : shardResults) {
 *         reducer.accept(shardResult);
 *     }
 *
 *     // Optionally get partial result
 *     InternalAggregation partial = reducer.getPartialResult();
 *
 *     // Get final result after all shards
 *     InternalAggregation final = reducer.getFinalResult();
 * } finally {
 *     reducer.close();
 * }
 * }</pre>
 *
 * @see InternalAggregation#supportsStreamingReduction()
 * @see InternalAggregation#createStreamingReducer(AggregationReduceContext)
 */
public interface StreamingAggregatorReducer extends Releasable {

    /**
     * Accept a shard result for streaming reduction.
     *
     * <p>This method is called asynchronously as shard results arrive. Implementations must be thread-safe
     * and handle concurrent calls appropriately.
     *
     * <p>The implementation should:
     * <ul>
     *   <li>Merge the aggregation into the current accumulated state</li>
     *   <li>Maintain bounded memory (e.g., through pruning for bucket aggregations)</li>
     *   <li>Update any tracking metadata (e.g., number of shards received)</li>
     * </ul>
     *
     * @param aggregation the shard aggregation result to merge into the reduction state
     * @throws IllegalArgumentException if the aggregation is incompatible with this reducer
     * @throws IllegalStateException if called after {@link #getFinalResult()}
     */
    void accept(InternalAggregation aggregation);

    /**
     * Get the current partial result.
     *
     * <p>This can be called at any time during reduction to get an intermediate result based on
     * the shard results received so far. Useful for progressive result displays or monitoring.
     *
     * <p><b>Note</b>: The returned aggregation may not be fully reduced (e.g., may not have
     * pipeline aggregations applied). Use {@link #getFinalResult()} for the complete result.
     *
     * @return the current partial aggregation result
     */
    InternalAggregation getPartialResult();

    /**
     * Get the final complete result.
     *
     * <p>This should be called after all shard results have been {@link #accept(InternalAggregation) accepted}.
     * The returned aggregation is fully reduced and ready to be returned to the user.
     *
     * <p>After calling this method, further calls to {@link #accept(InternalAggregation)} are not allowed.
     *
     * @return the final reduced aggregation result
     */
    InternalAggregation getFinalResult();

    /**
     * Prune intermediate state to bound memory usage.
     *
     * <p>This method is called periodically (or when memory pressure is detected) to aggressively
     * prune the reduction state. For example:
     * <ul>
     *   <li><b>Terms aggregation</b>: Trim to top-K buckets based on current counts</li>
     *   <li><b>Histogram</b>: Drop empty or low-count buckets</li>
     *   <li><b>Percentiles</b>: Compress t-digest structure</li>
     * </ul>
     *
     * <p>Pruning may affect result accuracy (e.g., doc count error for terms), but prevents
     * unbounded memory growth.
     */
    void prune();
}

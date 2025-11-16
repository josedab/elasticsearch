/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.search.aggregations.metrics;

import org.elasticsearch.search.DocValueFormat;
import org.elasticsearch.search.aggregations.InternalAggregation;
import org.elasticsearch.search.aggregations.StreamingAggregatorReducer;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Streaming reducer for Avg aggregation.
 *
 * <p>Uses Kahan summation algorithm for accurate accumulation of floating point values
 * across multiple shard results. Thread-safe for concurrent shard result processing.
 */
public class StreamingAvgReducer implements StreamingAggregatorReducer {
    private final String name;
    private final DocValueFormat format;
    private final Map<String, Object> metadata;
    private final AtomicLong count;
    private final CompensatedSum kahanSummation;
    private final Object lock = new Object();
    private volatile boolean finalized = false;

    public StreamingAvgReducer(String name, DocValueFormat format, Map<String, Object> metadata) {
        this.name = name;
        this.format = format;
        this.metadata = metadata;
        this.count = new AtomicLong(0);
        this.kahanSummation = new CompensatedSum(0, 0);
    }

    @Override
    public void accept(InternalAggregation aggregation) {
        if (finalized) {
            throw new IllegalStateException("Cannot accept more results after getFinalResult() has been called");
        }

        if (aggregation instanceof InternalAvg == false) {
            throw new IllegalArgumentException(
                "StreamingAvgReducer can only reduce InternalAvg aggregations, got: " + aggregation.getClass().getName()
            );
        }

        InternalAvg avg = (InternalAvg) aggregation;

        // Thread-safe accumulation
        synchronized (lock) {
            count.addAndGet(avg.getCount());
            kahanSummation.add(avg.getSum());
        }
    }

    @Override
    public InternalAggregation getPartialResult() {
        synchronized (lock) {
            return new InternalAvg(name, kahanSummation.value(), count.get(), format, metadata);
        }
    }

    @Override
    public InternalAggregation getFinalResult() {
        finalized = true;
        synchronized (lock) {
            return new InternalAvg(name, kahanSummation.value(), count.get(), format, metadata);
        }
    }

    @Override
    public void prune() {
        // Avg aggregation has fixed memory usage (sum + count), no pruning needed
    }

    @Override
    public void close() {
        // No resources to release
    }
}

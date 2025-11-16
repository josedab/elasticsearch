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

/**
 * Streaming reducer for Sum aggregation.
 *
 * <p>Uses Kahan summation algorithm for accurate accumulation of floating point values
 * across multiple shard results. Thread-safe for concurrent shard result processing.
 */
public class StreamingSumReducer implements StreamingAggregatorReducer {
    private final String name;
    private final DocValueFormat format;
    private final Map<String, Object> metadata;
    private final CompensatedSum kahanSummation;
    private final Object lock = new Object();
    private volatile boolean finalized = false;

    public StreamingSumReducer(String name, DocValueFormat format, Map<String, Object> metadata) {
        this.name = name;
        this.format = format;
        this.metadata = metadata;
        this.kahanSummation = new CompensatedSum(0, 0);
    }

    @Override
    public void accept(InternalAggregation aggregation) {
        if (finalized) {
            throw new IllegalStateException("Cannot accept more results after getFinalResult() has been called");
        }

        if (aggregation instanceof Sum == false) {
            throw new IllegalArgumentException(
                "StreamingSumReducer can only reduce Sum aggregations, got: " + aggregation.getClass().getName()
            );
        }

        Sum sum = (Sum) aggregation;

        // Thread-safe accumulation
        synchronized (lock) {
            kahanSummation.add(sum.value());
        }
    }

    @Override
    public InternalAggregation getPartialResult() {
        synchronized (lock) {
            return new Sum(name, kahanSummation.value(), format, metadata);
        }
    }

    @Override
    public InternalAggregation getFinalResult() {
        finalized = true;
        synchronized (lock) {
            return new Sum(name, kahanSummation.value(), format, metadata);
        }
    }

    @Override
    public void prune() {
        // Sum aggregation has fixed memory usage (single double), no pruning needed
    }

    @Override
    public void close() {
        // No resources to release
    }
}

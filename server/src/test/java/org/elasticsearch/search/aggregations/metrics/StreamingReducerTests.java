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
import org.elasticsearch.search.aggregations.StreamingAggregatorReducer;
import org.elasticsearch.test.ESTestCase;

import java.util.Collections;

/**
 * Unit tests for streaming aggregation reducers.
 */
public class StreamingReducerTests extends ESTestCase {

    /**
     * Test that StreamingSumReducer correctly accumulates values.
     */
    public void testStreamingSumReducer() {
        StreamingSumReducer reducer = new StreamingSumReducer("test_sum", DocValueFormat.RAW, Collections.emptyMap());

        // Accept multiple shard results
        reducer.accept(new Sum("test_sum", 10.0, DocValueFormat.RAW, Collections.emptyMap()));
        reducer.accept(new Sum("test_sum", 20.0, DocValueFormat.RAW, Collections.emptyMap()));
        reducer.accept(new Sum("test_sum", 30.0, DocValueFormat.RAW, Collections.emptyMap()));

        // Get partial result
        Sum partial = (Sum) reducer.getPartialResult();
        assertEquals(60.0, partial.value(), 0.0001);

        // Accept more results
        reducer.accept(new Sum("test_sum", 15.0, DocValueFormat.RAW, Collections.emptyMap()));

        // Get final result
        Sum result = (Sum) reducer.getFinalResult();
        assertEquals(75.0, result.value(), 0.0001);

        reducer.close();
    }

    /**
     * Test that StreamingAvgReducer correctly computes average.
     */
    public void testStreamingAvgReducer() {
        StreamingAvgReducer reducer = new StreamingAvgReducer("test_avg", DocValueFormat.RAW, Collections.emptyMap());

        // Accept multiple shard results (sum=10, count=2 → avg=5)
        reducer.accept(new InternalAvg("test_avg", 10.0, 2L, DocValueFormat.RAW, Collections.emptyMap()));
        // sum=20, count=4 → avg=5
        reducer.accept(new InternalAvg("test_avg", 20.0, 4L, DocValueFormat.RAW, Collections.emptyMap()));

        // Get partial result (total sum=30, count=6 → avg=5)
        InternalAvg partial = (InternalAvg) reducer.getPartialResult();
        assertEquals(30.0, partial.getSum(), 0.0001);
        assertEquals(6L, partial.getCount());
        assertEquals(5.0, partial.getValue(), 0.0001);

        // Accept more results (sum=15, count=3 → avg=5)
        reducer.accept(new InternalAvg("test_avg", 15.0, 3L, DocValueFormat.RAW, Collections.emptyMap()));

        // Get final result (total sum=45, count=9 → avg=5)
        InternalAvg result = (InternalAvg) reducer.getFinalResult();
        assertEquals(45.0, result.getSum(), 0.0001);
        assertEquals(9L, result.getCount());
        assertEquals(5.0, result.getValue(), 0.0001);

        reducer.close();
    }

    /**
     * Test that Sum aggregation supports streaming reduction.
     */
    public void testSumSupportsStreaming() {
        Sum sum = new Sum("test", 10.0, DocValueFormat.RAW, Collections.emptyMap());
        assertTrue("Sum should support streaming reduction", sum.supportsStreamingReduction());

        // Verify we can create a streaming reducer
        StreamingAggregatorReducer reducer = sum.createStreamingReducer(null);
        assertNotNull(reducer);
        assertTrue(reducer instanceof StreamingSumReducer);
        reducer.close();
    }

    /**
     * Test that Avg aggregation supports streaming reduction.
     */
    public void testAvgSupportsStreaming() {
        InternalAvg avg = new InternalAvg("test", 10.0, 5L, DocValueFormat.RAW, Collections.emptyMap());
        assertTrue("Avg should support streaming reduction", avg.supportsStreamingReduction());

        // Verify we can create a streaming reducer
        StreamingAggregatorReducer reducer = avg.createStreamingReducer(null);
        assertNotNull(reducer);
        assertTrue(reducer instanceof StreamingAvgReducer);
        reducer.close();
    }

    /**
     * Test that reducer throws exception when accepting wrong aggregation type.
     */
    public void testReducerTypeValidation() {
        StreamingSumReducer sumReducer = new StreamingSumReducer("test", DocValueFormat.RAW, Collections.emptyMap());

        // Try to accept an Avg aggregation (should fail)
        InternalAvg avg = new InternalAvg("test", 10.0, 2L, DocValueFormat.RAW, Collections.emptyMap());
        expectThrows(IllegalArgumentException.class, () -> sumReducer.accept(avg));

        sumReducer.close();
    }

    /**
     * Test that reducer throws exception when accepting after finalization.
     */
    public void testReducerFinalizationValidation() {
        StreamingSumReducer reducer = new StreamingSumReducer("test", DocValueFormat.RAW, Collections.emptyMap());

        reducer.accept(new Sum("test", 10.0, DocValueFormat.RAW, Collections.emptyMap()));
        reducer.getFinalResult();

        // Try to accept after finalization (should fail)
        Sum sum = new Sum("test", 20.0, DocValueFormat.RAW, Collections.emptyMap());
        expectThrows(IllegalStateException.class, () -> reducer.accept(sum));

        reducer.close();
    }

    /**
     * Test that prune() is a no-op for simple metric aggregations.
     */
    public void testPruneNoOp() {
        StreamingSumReducer reducer = new StreamingSumReducer("test", DocValueFormat.RAW, Collections.emptyMap());

        reducer.accept(new Sum("test", 10.0, DocValueFormat.RAW, Collections.emptyMap()));
        Sum beforePrune = (Sum) reducer.getPartialResult();

        // Prune should be no-op for Sum (fixed memory)
        reducer.prune();

        Sum afterPrune = (Sum) reducer.getPartialResult();
        assertEquals(beforePrune.value(), afterPrune.value(), 0.0001);

        reducer.close();
    }
}

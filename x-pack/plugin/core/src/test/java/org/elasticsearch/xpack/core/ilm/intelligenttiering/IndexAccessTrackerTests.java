/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm.intelligenttiering;

import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.test.AbstractWireSerializingTestCase;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IndexAccessTracker.AccessHeat;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IndexAccessTracker.AccessMetrics;

import java.time.Instant;

/**
 * Tests for {@link IndexAccessTracker}.
 */
public class IndexAccessTrackerTests extends AbstractWireSerializingTestCase<AccessMetrics> {

    @Override
    protected Writeable.Reader<AccessMetrics> instanceReader() {
        return AccessMetrics::new;
    }

    @Override
    protected AccessMetrics createTestInstance() {
        return new AccessMetrics(
            randomAlphaOfLength(10),
            Instant.now(),
            randomLongBetween(0, 1000),
            randomLongBetween(0, 5000),
            randomLongBetween(0, 10000),
            randomDouble(),
            randomLongBetween(0, 1000000),
            randomLongBetween(1, 365),
            randomLongBetween(1000000, 10000000000L)
        );
    }

    @Override
    protected AccessMetrics mutateInstance(AccessMetrics instance) {
        return new AccessMetrics(
            instance.getIndexName() + "_mutated",
            instance.getLastAccessed(),
            instance.getQueryCount24h(),
            instance.getQueryCount7d(),
            instance.getQueryCount30d(),
            instance.getAvgQueryLatency(),
            instance.getBytesScanned(),
            instance.getObservationDays(),
            instance.getIndexSize()
        );
    }

    public void testCalculateHeatHot() {
        AccessMetrics metrics = new AccessMetrics(
            "test-index",
            Instant.now(),
            150, // 150 queries in 24h
            500, // 500 queries in 7d
            1000, // 1000 queries in 30d
            10.0,
            1000000,
            7,
            1000000000
        );

        // heat = 150 * 1.0 + 500 * 0.3 + 1000 * 0.1 = 150 + 150 + 100 = 400
        assertEquals(AccessHeat.HOT, metrics.calculateHeat());
    }

    public void testCalculateHeatWarm() {
        AccessMetrics metrics = new AccessMetrics(
            "test-index",
            Instant.now(),
            20, // 20 queries in 24h
            100, // 100 queries in 7d
            200, // 200 queries in 30d
            10.0,
            1000000,
            7,
            1000000000
        );

        // heat = 20 * 1.0 + 100 * 0.3 + 200 * 0.1 = 20 + 30 + 20 = 70
        assertEquals(AccessHeat.WARM, metrics.calculateHeat());
    }

    public void testCalculateHeatCold() {
        AccessMetrics metrics = new AccessMetrics(
            "test-index",
            Instant.now(),
            2, // 2 queries in 24h
            10, // 10 queries in 7d
            20, // 20 queries in 30d
            10.0,
            1000000,
            7,
            1000000000
        );

        // heat = 2 * 1.0 + 10 * 0.3 + 20 * 0.1 = 2 + 3 + 2 = 7
        assertEquals(AccessHeat.COLD, metrics.calculateHeat());
    }

    public void testCalculateHeatFrozen() {
        AccessMetrics metrics = new AccessMetrics(
            "test-index",
            Instant.now(),
            0, // 0 queries in 24h
            1, // 1 query in 7d
            2, // 2 queries in 30d
            10.0,
            1000000,
            7,
            1000000000
        );

        // heat = 0 * 1.0 + 1 * 0.3 + 2 * 0.1 = 0 + 0.3 + 0.2 = 0.5
        assertEquals(AccessHeat.FROZEN, metrics.calculateHeat());
    }

    public void testGetQueriesPerDay() {
        AccessMetrics metrics = new AccessMetrics(
            "test-index",
            Instant.now(),
            10,
            50,
            300, // 300 queries in 30 days = 10 per day
            10.0,
            1000000,
            7,
            1000000000
        );

        assertEquals(10.0, metrics.getQueriesPerDay(), 0.001);
    }

    public void testGetQueriesPerDayZero() {
        AccessMetrics metrics = new AccessMetrics(
            "test-index",
            Instant.now(),
            0,
            0,
            0,
            10.0,
            1000000,
            7,
            1000000000
        );

        assertEquals(0.0, metrics.getQueriesPerDay(), 0.001);
    }
}

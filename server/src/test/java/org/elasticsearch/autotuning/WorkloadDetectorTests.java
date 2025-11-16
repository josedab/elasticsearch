/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning;

import org.elasticsearch.autotuning.metrics.IndexMetrics;
import org.elasticsearch.autotuning.workload.WorkloadDetector;
import org.elasticsearch.autotuning.workload.WorkloadProfile;
import org.elasticsearch.test.ESTestCase;

import java.time.Instant;

/**
 * Unit tests for WorkloadDetector.
 */
public class WorkloadDetectorTests extends ESTestCase {

    private WorkloadDetector detector;

    @Override
    public void setUp() throws Exception {
        super.setUp();
        detector = new WorkloadDetector();
    }

    public void testDetectLogsWorkload() {
        IndexMetrics metrics = createMetrics(
            5000,  // high write rate
            5,     // low search rate
            0.1f,  // low aggregation ratio
            false, // no vectors
            true   // time series
        );

        WorkloadProfile profile = detector.detectProfile(metrics);
        assertEquals(WorkloadProfile.LOGS, profile);
    }

    public void testDetectSearchWorkload() {
        IndexMetrics metrics = createMetrics(
            100,   // moderate write rate
            500,   // high search rate (5x write)
            0.2f,  // low aggregation ratio
            false, // no vectors
            false  // not time series
        );

        WorkloadProfile profile = detector.detectProfile(metrics);
        assertEquals(WorkloadProfile.SEARCH, profile);
    }

    public void testDetectAnalyticsWorkload() {
        IndexMetrics metrics = createMetrics(
            50,    // low write rate
            100,   // moderate search rate
            0.7f,  // high aggregation ratio
            false, // no vectors
            false  // not time series
        );

        WorkloadProfile profile = detector.detectProfile(metrics);
        assertEquals(WorkloadProfile.ANALYTICS, profile);
    }

    public void testDetectVectorSearchWorkload() {
        IndexMetrics metrics = createMetrics(
            200,   // moderate write rate
            300,   // moderate search rate
            0.05f, // very low aggregation ratio
            true,  // has vectors
            false  // not time series
        );

        WorkloadProfile profile = detector.detectProfile(metrics);
        assertEquals(WorkloadProfile.VECTOR_SEARCH, profile);
    }

    public void testDetectMixedWorkload() {
        IndexMetrics metrics = createMetrics(
            100,   // moderate write rate
            100,   // moderate search rate
            0.3f,  // moderate aggregation ratio
            false, // no vectors
            false  // not time series
        );

        WorkloadProfile profile = detector.detectProfile(metrics);
        assertEquals(WorkloadProfile.MIXED, profile);
    }

    public void testWorkloadChangeDetection() {
        assertFalse(detector.hasWorkloadChanged(null, WorkloadProfile.LOGS));
        assertFalse(detector.hasWorkloadChanged(WorkloadProfile.LOGS, null));
        assertFalse(detector.hasWorkloadChanged(WorkloadProfile.MIXED, WorkloadProfile.LOGS));
        assertFalse(detector.hasWorkloadChanged(WorkloadProfile.LOGS, WorkloadProfile.MIXED));
        assertTrue(detector.hasWorkloadChanged(WorkloadProfile.LOGS, WorkloadProfile.SEARCH));
        assertFalse(detector.hasWorkloadChanged(WorkloadProfile.LOGS, WorkloadProfile.LOGS));
    }

    private IndexMetrics createMetrics(
        long writeRate,
        long searchRate,
        float aggRatio,
        boolean hasVectors,
        boolean isTimeSeries
    ) {
        return new IndexMetrics(
            "test-index",
            Instant.now(),
            writeRate,
            searchRate,
            50.0,   // avg latency
            150.0,  // p99 latency
            100L * 1024 * 1024 * 1024, // 100GB expected size
            50L * 1024 * 1024 * 1024,  // 50GB current size
            aggRatio,
            hasVectors,
            isTimeSeries,
            false,  // not critical
            WorkloadProfile.MIXED, // will be determined
            5,      // shard count
            1,      // replica count
            100,    // segment count
            70.0    // heap used %
        );
    }
}

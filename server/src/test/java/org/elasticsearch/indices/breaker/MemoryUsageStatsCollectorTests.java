/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import org.elasticsearch.common.breaker.ChildMemoryCircuitBreaker;
import org.elasticsearch.common.breaker.CircuitBreaker;
import org.elasticsearch.common.settings.ClusterSettings;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.telemetry.metric.LongCounter;
import org.elasticsearch.test.ESTestCase;

import java.util.List;

import static org.mockito.Mockito.mock;

public class MemoryUsageStatsCollectorTests extends ESTestCase {

    private HierarchyCircuitBreakerService createMockBreakerService() {
        Settings settings = Settings.builder().build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        return new HierarchyCircuitBreakerService(metrics, settings, List.of(), clusterSettings);
    }

    public void testCollectAndAnalyze() {
        HierarchyCircuitBreakerService service = createMockBreakerService();
        MemoryUsageStatsCollector collector = new MemoryUsageStatsCollector(() -> service, 100);

        // Collect some snapshots
        for (int i = 0; i < 20; i++) {
            collector.collect();
        }

        assertTrue(collector.getHistorySize() > 0);

        // Analyze the data
        MemoryUsageStats stats = collector.analyze(CircuitBreaker.REQUEST);
        assertNotNull(stats);
        assertTrue(stats.p50UsageBytes() >= 0);
        assertTrue(stats.p95UsageBytes() >= 0);
        assertTrue(stats.p99UsageBytes() >= 0);
    }

    public void testAnalyzeWithNoData() {
        HierarchyCircuitBreakerService service = createMockBreakerService();
        MemoryUsageStatsCollector collector = new MemoryUsageStatsCollector(() -> service, 100);

        MemoryUsageStats stats = collector.analyze(CircuitBreaker.REQUEST);
        assertEquals(0, stats.p50UsageBytes());
        assertEquals(0, stats.p95UsageBytes());
        assertEquals(0, stats.p99UsageBytes());
        assertEquals(0, stats.tripsLast24h());
        assertEquals(0, stats.tripsLast7d());
        assertEquals(MemoryUsageStats.MemoryTrend.STABLE, stats.trend());
    }

    public void testClear() {
        HierarchyCircuitBreakerService service = createMockBreakerService();
        MemoryUsageStatsCollector collector = new MemoryUsageStatsCollector(() -> service, 100);

        // Collect some data
        for (int i = 0; i < 10; i++) {
            collector.collect();
        }

        assertTrue(collector.getHistorySize() > 0);

        // Clear
        collector.clear();

        assertEquals(0, collector.getHistorySize());
    }

    public void testHistoryLimit() {
        HierarchyCircuitBreakerService service = createMockBreakerService();
        int historySize = 50;
        MemoryUsageStatsCollector collector = new MemoryUsageStatsCollector(() -> service, historySize);

        // Collect more than history size
        for (int i = 0; i < historySize * 2; i++) {
            collector.collect();
        }

        // Should not exceed history size
        assertEquals(historySize, collector.getHistorySize());
    }

    public void testNullBreakerService() {
        MemoryUsageStatsCollector collector = new MemoryUsageStatsCollector(() -> null, 100);

        // Should not throw
        collector.collect();

        assertEquals(0, collector.getHistorySize());
    }
}

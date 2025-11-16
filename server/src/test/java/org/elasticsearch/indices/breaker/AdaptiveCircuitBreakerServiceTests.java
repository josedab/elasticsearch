/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import org.elasticsearch.common.settings.ClusterSettings;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.telemetry.metric.LongCounter;
import org.elasticsearch.test.ESTestCase;
import org.elasticsearch.threadpool.TestThreadPool;
import org.elasticsearch.threadpool.ThreadPool;
import org.junit.After;
import org.junit.Before;

import java.util.List;

import static org.mockito.Mockito.mock;

public class AdaptiveCircuitBreakerServiceTests extends ESTestCase {

    private ThreadPool threadPool;

    @Before
    public void setupThreadPool() {
        threadPool = new TestThreadPool("adaptive-breaker-test");
    }

    @After
    public void tearDownThreadPool() {
        terminate(threadPool);
    }

    public void testAdaptiveDisabledByDefault() {
        Settings settings = Settings.builder().build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        AdaptiveCircuitBreakerService service = new AdaptiveCircuitBreakerService(
            metrics,
            settings,
            List.of(),
            clusterSettings,
            threadPool
        );

        assertFalse(service.isAdaptiveEnabled());
        service.close();
    }

    public void testAdaptiveEnabled() {
        Settings settings = Settings.builder().put("indices.breaker.adaptive.enabled", true).build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        AdaptiveCircuitBreakerService service = new AdaptiveCircuitBreakerService(
            metrics,
            settings,
            List.of(),
            clusterSettings,
            threadPool
        );

        assertTrue(service.isAdaptiveEnabled());
        assertNotNull(service.getStatsCollector());
        service.close();
    }

    public void testAdjustLimitsWithInsufficientData() {
        Settings settings = Settings.builder().put("indices.breaker.adaptive.enabled", true).build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        AdaptiveCircuitBreakerService service = new AdaptiveCircuitBreakerService(
            metrics,
            settings,
            List.of(),
            clusterSettings,
            threadPool
        );

        // With no history, adjustment should do nothing
        service.adjustLimits();

        service.close();
    }

    public void testAdjustLimitsWithData() {
        Settings settings = Settings.builder().put("indices.breaker.adaptive.enabled", true).build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        AdaptiveCircuitBreakerService service = new AdaptiveCircuitBreakerService(
            metrics,
            settings,
            List.of(),
            clusterSettings,
            threadPool
        );

        // Collect some data
        for (int i = 0; i < 20; i++) {
            service.getStatsCollector().collect();
        }

        // Adjust limits
        service.adjustLimits();

        service.close();
    }

    public void testDynamicSettingsUpdate() {
        Settings settings = Settings.builder().put("indices.breaker.adaptive.enabled", false).build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        AdaptiveCircuitBreakerService service = new AdaptiveCircuitBreakerService(
            metrics,
            settings,
            List.of(),
            clusterSettings,
            threadPool
        );

        assertFalse(service.isAdaptiveEnabled());

        // Update setting
        clusterSettings.applySettings(Settings.builder().put("indices.breaker.adaptive.enabled", true).build());

        assertTrue(service.isAdaptiveEnabled());

        service.close();
    }

    public void testStatsCollectorNotNull() {
        Settings settings = Settings.builder().build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        AdaptiveCircuitBreakerService service = new AdaptiveCircuitBreakerService(
            metrics,
            settings,
            List.of(),
            clusterSettings,
            threadPool
        );

        assertNotNull(service.getStatsCollector());
        assertEquals(0, service.getStatsCollector().getHistorySize());

        service.close();
    }

    public void testClose() {
        Settings settings = Settings.builder().put("indices.breaker.adaptive.enabled", true).build();
        ClusterSettings clusterSettings = new ClusterSettings(settings, ClusterSettings.BUILT_IN_CLUSTER_SETTINGS);
        CircuitBreakerMetrics metrics = new CircuitBreakerMetrics(mock(LongCounter.class));

        AdaptiveCircuitBreakerService service = new AdaptiveCircuitBreakerService(
            metrics,
            settings,
            List.of(),
            clusterSettings,
            threadPool
        );

        assertTrue(service.isAdaptiveEnabled());

        // Close should stop all tasks
        service.close();

        // Service should still be queryable after close
        assertNotNull(service.getStatsCollector());
    }
}

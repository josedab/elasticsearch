/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost;

import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.test.ESTestCase;

/**
 * Unit tests for CostCalculationEngine.
 */
public class CostCalculationEngineTests extends ESTestCase {

    public void testCalculateCost() {
        Settings settings = Settings.builder()
            .put("cost.rate.storage_per_gb_month", 0.10)
            .put("cost.rate.cpu_per_hour", 0.05)
            .put("cost.rate.memory_per_gb_hour", 0.01)
            .put("cost.rate.network_per_gb", 0.09)
            .build();

        CostCalculationEngine engine = new CostCalculationEngine(settings);

        // Create test metrics
        CostMetrics metrics = new CostMetrics(
            "test-index",
            100, // queryCount
            10,  // indexCount
            3600000, // totalCpuMillis (1 hour)
            1073741824, // totalMemoryBytes (1 GB)
            1073741824, // totalNetworkBytes (1 GB)
            10737418240L, // storageBytes (10 GB)
            1000 // docsProcessed
        );

        CostCalculationEngine.CostBreakdown breakdown = engine.calculateCost(metrics);

        assertNotNull(breakdown);
        assertEquals("test-index", breakdown.getIdentifier());

        // Verify costs are calculated
        assertTrue(breakdown.getStorageCost() > 0);
        assertTrue(breakdown.getComputeCost() > 0);
        assertTrue(breakdown.getMemoryCost() > 0);
        assertTrue(breakdown.getNetworkCost() > 0);

        // Verify total is sum of parts
        double expectedTotal = breakdown.getStorageCost() +
                               breakdown.getComputeCost() +
                               breakdown.getMemoryCost() +
                               breakdown.getNetworkCost();
        assertEquals(expectedTotal, breakdown.getTotalCost(), 0.01);
    }

    public void testCalculateCostWithZeroMetrics() {
        Settings settings = Settings.EMPTY;
        CostCalculationEngine engine = new CostCalculationEngine(settings);

        CostMetrics metrics = new CostMetrics(
            "empty-index",
            0, 0, 0, 0, 0, 0, 0
        );

        CostCalculationEngine.CostBreakdown breakdown = engine.calculateCost(metrics);

        assertNotNull(breakdown);
        assertEquals(0.0, breakdown.getTotalCost(), 0.01);
    }

    public void testPercentageCalculation() {
        Settings settings = Settings.EMPTY;
        CostCalculationEngine engine = new CostCalculationEngine(settings);

        CostMetrics metrics = new CostMetrics(
            "test-index",
            100, 10, 3600000, 1073741824, 1073741824, 10737418240L, 1000
        );

        CostCalculationEngine.CostBreakdown breakdown = engine.calculateCost(metrics);

        // Test percentage with total cluster cost
        double percentage = breakdown.getPercentage(1000.0);
        assertTrue(percentage >= 0.0 && percentage <= 100.0);
    }
}

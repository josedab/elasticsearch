/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.cluster.metadata.Metadata;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.common.component.AbstractLifecycleComponent;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.indices.IndicesService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Main service for cost tracking and chargeback.
 * Coordinates resource consumption tracking, cost calculation, and budget enforcement.
 */
public class CostTrackingService extends AbstractLifecycleComponent {

    private static final Logger logger = LogManager.getLogger(CostTrackingService.class);

    private final ClusterService clusterService;
    private final IndicesService indicesService;
    private final ResourceConsumptionTracker consumptionTracker;
    private final CostCalculationEngine costCalculator;
    private final BudgetEnforcer budgetEnforcer;
    private final boolean enabled;

    public CostTrackingService(
        Settings settings,
        ClusterService clusterService,
        IndicesService indicesService
    ) {
        this.clusterService = clusterService;
        this.indicesService = indicesService;
        this.consumptionTracker = new ResourceConsumptionTracker();
        this.costCalculator = new CostCalculationEngine(settings);
        this.budgetEnforcer = new BudgetEnforcer();
        this.enabled = settings.getAsBoolean("cost.tracking.enabled", true);
    }

    @Override
    protected void doStart() {
        if (enabled) {
            logger.info("Cost tracking service started");
        } else {
            logger.info("Cost tracking service disabled");
        }
    }

    @Override
    protected void doStop() {
        logger.info("Cost tracking service stopped");
    }

    @Override
    protected void doClose() {
        logger.info("Cost tracking service closed");
    }

    /**
     * Track a search query.
     */
    public void trackQuery(SearchRequest request, SearchResponse response) {
        if (!enabled) {
            return;
        }

        try {
            Metadata metadata = clusterService.state().metadata();
            consumptionTracker.trackQuery(request, response, metadata);
        } catch (Exception e) {
            logger.warn("Failed to track query", e);
        }
    }

    /**
     * Track an index operation.
     */
    public void trackIndexOperation(String index, long docCount, long bytes) {
        if (!enabled) {
            return;
        }

        try {
            Metadata metadata = clusterService.state().metadata();
            consumptionTracker.trackIndex(index, docCount, bytes, metadata);
        } catch (Exception e) {
            logger.warn("Failed to track index operation", e);
        }
    }

    /**
     * Get cost summary for all indices.
     */
    public CostSummary getCostSummary() {
        Map<String, CostCalculationEngine.CostBreakdown> costsByIndex = new HashMap<>();
        double totalCost = 0.0;

        // Get all indices from cluster state
        Metadata metadata = clusterService.state().metadata();
        for (var indexMetadata : metadata.indices().values()) {
            String index = indexMetadata.getIndex().getName();
            long storageBytes = getIndexStorageSize(index);

            CostMetrics metrics = consumptionTracker.getIndexMetrics(index, storageBytes);
            CostCalculationEngine.CostBreakdown breakdown = costCalculator.calculateCost(metrics);

            costsByIndex.put(index, breakdown);
            totalCost += breakdown.getTotalCost();
        }

        return new CostSummary(totalCost, costsByIndex);
    }

    /**
     * Get cost breakdown by cost center.
     */
    public Map<String, CostCalculationEngine.CostBreakdown> getCostByCostCenter() {
        Map<String, CostCalculationEngine.CostBreakdown> costsByCostCenter = new HashMap<>();

        // Group indices by cost center
        Map<String, List<String>> indicesByCostCenter = groupIndicesByCostCenter();

        for (Map.Entry<String, List<String>> entry : indicesByCostCenter.entrySet()) {
            String costCenter = entry.getKey();
            CostMetrics metrics = consumptionTracker.getCostCenterMetrics(costCenter);
            CostCalculationEngine.CostBreakdown breakdown = costCalculator.calculateCost(metrics);
            costsByCostCenter.put(costCenter, breakdown);
        }

        return costsByCostCenter;
    }

    /**
     * Set budget for a cost center.
     */
    public void setBudget(String costCenter, double monthlyLimit, double alertThreshold) {
        budgetEnforcer.setBudget(costCenter, monthlyLimit, alertThreshold);
    }

    /**
     * Check if a cost center has exceeded its budget.
     */
    public boolean isBudgetExceeded(String costCenter) {
        CostMetrics metrics = consumptionTracker.getCostCenterMetrics(costCenter);
        CostCalculationEngine.CostBreakdown breakdown = costCalculator.calculateCost(metrics);
        return budgetEnforcer.isOverBudget(costCenter, breakdown.getTotalCost());
    }

    /**
     * Reset all cost tracking data.
     */
    public void reset() {
        consumptionTracker.reset();
        logger.info("Cost tracking data reset");
    }

    /**
     * Get storage size for an index.
     */
    private long getIndexStorageSize(String index) {
        try {
            var indexService = indicesService.indexService(clusterService.state().metadata().index(index).getIndex());
            if (indexService != null) {
                long totalBytes = 0;
                for (var shard : indexService) {
                    totalBytes += shard.storeStats().sizeInBytes();
                }
                return totalBytes;
            }
        } catch (Exception e) {
            logger.debug("Failed to get storage size for index: " + index, e);
        }
        return 0L;
    }

    /**
     * Group indices by their cost center.
     */
    private Map<String, List<String>> groupIndicesByCostCenter() {
        Map<String, List<String>> result = new HashMap<>();
        Metadata metadata = clusterService.state().metadata();

        for (var indexMetadata : metadata.indices().values()) {
            String index = indexMetadata.getIndex().getName();
            String costCenter = indexMetadata.getSettings().get("index.cost.center", "default");

            result.computeIfAbsent(costCenter, k -> new ArrayList<>()).add(index);
        }

        return result;
    }

    /**
     * Summary of costs across all indices.
     */
    public static class CostSummary {
        private final double totalCost;
        private final Map<String, CostCalculationEngine.CostBreakdown> costsByIndex;

        public CostSummary(double totalCost, Map<String, CostCalculationEngine.CostBreakdown> costsByIndex) {
            this.totalCost = totalCost;
            this.costsByIndex = costsByIndex;
        }

        public double getTotalCost() {
            return totalCost;
        }

        public Map<String, CostCalculationEngine.CostBreakdown> getCostsByIndex() {
            return costsByIndex;
        }
    }

    /**
     * Budget enforcement component.
     */
    private static class BudgetEnforcer {
        private final ConcurrentHashMap<String, Budget> budgets = new ConcurrentHashMap<>();

        void setBudget(String costCenter, double monthlyLimit, double alertThreshold) {
            budgets.put(costCenter, new Budget(monthlyLimit, alertThreshold));
        }

        boolean isOverBudget(String costCenter, double currentCost) {
            Budget budget = budgets.get(costCenter);
            if (budget == null) {
                return false;
            }
            return currentCost > budget.monthlyLimit;
        }

        boolean isNearBudget(String costCenter, double currentCost) {
            Budget budget = budgets.get(costCenter);
            if (budget == null) {
                return false;
            }
            return currentCost > (budget.monthlyLimit * budget.alertThreshold);
        }

        private static class Budget {
            final double monthlyLimit;
            final double alertThreshold;

            Budget(double monthlyLimit, double alertThreshold) {
                this.monthlyLimit = monthlyLimit;
                this.alertThreshold = alertThreshold;
            }
        }
    }
}

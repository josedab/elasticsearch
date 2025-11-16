/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost.action;

import org.elasticsearch.action.ActionListener;
import org.elasticsearch.action.support.ActionFilters;
import org.elasticsearch.action.support.HandledTransportAction;
import org.elasticsearch.common.inject.Inject;
import org.elasticsearch.cost.CostCalculationEngine;
import org.elasticsearch.cost.CostTrackingService;
import org.elasticsearch.tasks.Task;
import org.elasticsearch.transport.TransportService;

import java.util.Map;

/**
 * Transport action for retrieving cost statistics.
 */
public class TransportGetCostStatsAction extends HandledTransportAction<GetCostStatsRequest, GetCostStatsResponse> {

    private final CostTrackingService costTrackingService;

    @Inject
    public TransportGetCostStatsAction(
        TransportService transportService,
        ActionFilters actionFilters,
        CostTrackingService costTrackingService
    ) {
        super(GetCostStatsAction.NAME, transportService, actionFilters, GetCostStatsRequest::new, transportService.getThreadPool().executor(transportService.getThreadPool().generic()));
        this.costTrackingService = costTrackingService;
    }

    @Override
    protected void doExecute(Task task, GetCostStatsRequest request, ActionListener<GetCostStatsResponse> listener) {
        try {
            Map<String, CostCalculationEngine.CostBreakdown> costs;
            double totalCost;

            if ("cost_center".equals(request.getGroupBy())) {
                costs = costTrackingService.getCostByCostCenter();
                totalCost = costs.values().stream().mapToDouble(CostCalculationEngine.CostBreakdown::getTotalCost).sum();
            } else {
                CostTrackingService.CostSummary summary = costTrackingService.getCostSummary();
                costs = summary.getCostsByIndex();
                totalCost = summary.getTotalCost();
            }

            listener.onResponse(new GetCostStatsResponse(totalCost, costs));
        } catch (Exception e) {
            listener.onFailure(e);
        }
    }
}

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
import org.elasticsearch.action.support.master.AcknowledgedResponse;
import org.elasticsearch.common.inject.Inject;
import org.elasticsearch.cost.CostTrackingService;
import org.elasticsearch.tasks.Task;
import org.elasticsearch.transport.TransportService;

/**
 * Transport action for setting budgets.
 */
public class TransportSetBudgetAction extends HandledTransportAction<SetBudgetRequest, AcknowledgedResponse> {

    private final CostTrackingService costTrackingService;

    @Inject
    public TransportSetBudgetAction(
        TransportService transportService,
        ActionFilters actionFilters,
        CostTrackingService costTrackingService
    ) {
        super(SetBudgetAction.NAME, transportService, actionFilters, SetBudgetRequest::new, transportService.getThreadPool().executor(transportService.getThreadPool().generic()));
        this.costTrackingService = costTrackingService;
    }

    @Override
    protected void doExecute(Task task, SetBudgetRequest request, ActionListener<AcknowledgedResponse> listener) {
        try {
            costTrackingService.setBudget(
                request.getCostCenter(),
                request.getMonthlyLimit(),
                request.getAlertThreshold()
            );
            listener.onResponse(AcknowledgedResponse.TRUE);
        } catch (Exception e) {
            listener.onFailure(e);
        }
    }
}

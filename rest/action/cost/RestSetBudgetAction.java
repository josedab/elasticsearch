/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.rest.action.cost;

import org.elasticsearch.client.internal.node.NodeClient;
import org.elasticsearch.cost.action.SetBudgetAction;
import org.elasticsearch.cost.action.SetBudgetRequest;
import org.elasticsearch.rest.BaseRestHandler;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.rest.Scope;
import org.elasticsearch.rest.ServerlessScope;
import org.elasticsearch.rest.action.RestToXContentListener;
import org.elasticsearch.xcontent.XContentParser;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.elasticsearch.rest.RestRequest.Method.PUT;

/**
 * REST handler for setting budget.
 * Handles PUT /_cost/budget
 */
@ServerlessScope(Scope.PUBLIC)
public class RestSetBudgetAction extends BaseRestHandler {

    @Override
    public List<Route> routes() {
        return List.of(new Route(PUT, "/_cost/budget"));
    }

    @Override
    public String getName() {
        return "set_budget_action";
    }

    @Override
    protected RestChannelConsumer prepareRequest(RestRequest request, NodeClient client) throws IOException {
        SetBudgetRequest setBudgetRequest = new SetBudgetRequest();

        try (XContentParser parser = request.contentParser()) {
            Map<String, Object> source = parser.map();

            if (source.containsKey("cost_center")) {
                setBudgetRequest.setCostCenter(source.get("cost_center").toString());
            }
            if (source.containsKey("monthly_limit")) {
                setBudgetRequest.setMonthlyLimit(((Number) source.get("monthly_limit")).doubleValue());
            }
            if (source.containsKey("alert_threshold")) {
                setBudgetRequest.setAlertThreshold(((Number) source.get("alert_threshold")).doubleValue());
            }
        }

        return channel -> client.execute(SetBudgetAction.INSTANCE, setBudgetRequest, new RestToXContentListener<>(channel));
    }
}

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
import org.elasticsearch.cost.action.GetCostStatsAction;
import org.elasticsearch.cost.action.GetCostStatsRequest;
import org.elasticsearch.rest.BaseRestHandler;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.rest.Scope;
import org.elasticsearch.rest.ServerlessScope;
import org.elasticsearch.rest.action.RestToXContentListener;

import java.io.IOException;
import java.util.List;

import static org.elasticsearch.rest.RestRequest.Method.GET;

/**
 * REST handler for cost statistics endpoint.
 * Handles GET /_cost/stats
 */
@ServerlessScope(Scope.PUBLIC)
public class RestGetCostStatsAction extends BaseRestHandler {

    @Override
    public List<Route> routes() {
        return List.of(new Route(GET, "/_cost/stats"));
    }

    @Override
    public String getName() {
        return "get_cost_stats_action";
    }

    @Override
    protected RestChannelConsumer prepareRequest(RestRequest request, NodeClient client) throws IOException {
        GetCostStatsRequest getCostStatsRequest = new GetCostStatsRequest();

        String groupBy = request.param("group_by", "index");
        getCostStatsRequest.setGroupBy(groupBy);

        return channel -> client.execute(GetCostStatsAction.INSTANCE, getCostStatsRequest, new RestToXContentListener<>(channel));
    }
}

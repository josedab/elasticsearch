/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.rest.action.autotuning;

import org.elasticsearch.autotuning.AutoTuningService;
import org.elasticsearch.autotuning.recommendation.ConfigurationRecommendation;
import org.elasticsearch.client.internal.node.NodeClient;
import org.elasticsearch.rest.BaseRestHandler;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.rest.RestResponse;
import org.elasticsearch.rest.RestStatus;
import org.elasticsearch.rest.Scope;
import org.elasticsearch.rest.ServerlessScope;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.util.List;

import static org.elasticsearch.rest.RestRequest.Method.GET;

/**
 * REST action for getting auto-tuning recommendations.
 * Endpoint: GET /_auto_tuning/recommendations
 */
@ServerlessScope(Scope.INTERNAL)
public class RestAutoTuningRecommendationsAction extends BaseRestHandler {

    private final AutoTuningService autoTuningService;

    public RestAutoTuningRecommendationsAction(AutoTuningService autoTuningService) {
        this.autoTuningService = autoTuningService;
    }

    @Override
    public List<Route> routes() {
        return List.of(new Route(GET, "/_auto_tuning/recommendations"));
    }

    @Override
    public String getName() {
        return "auto_tuning_recommendations_action";
    }

    @Override
    public RestChannelConsumer prepareRequest(final RestRequest request, final NodeClient client) throws IOException {
        return channel -> {
            try {
                List<ConfigurationRecommendation> recommendations = autoTuningService.getPendingRecommendations();

                XContentBuilder builder = channel.newBuilder();
                builder.startObject();
                builder.field("count", recommendations.size());
                builder.startArray("recommendations");

                for (ConfigurationRecommendation rec : recommendations) {
                    rec.toXContent(builder, request);
                }

                builder.endArray();
                builder.endObject();

                channel.sendResponse(new RestResponse(RestStatus.OK, builder));
            } catch (Exception e) {
                channel.sendResponse(new RestResponse(channel, e));
            }
        };
    }
}

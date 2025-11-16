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
 * REST action for getting auto-tuning status.
 * Endpoint: GET /_auto_tuning/status
 */
@ServerlessScope(Scope.INTERNAL)
public class RestAutoTuningStatusAction extends BaseRestHandler {

    private final AutoTuningService autoTuningService;

    public RestAutoTuningStatusAction(AutoTuningService autoTuningService) {
        this.autoTuningService = autoTuningService;
    }

    @Override
    public List<Route> routes() {
        return List.of(new Route(GET, "/_auto_tuning/status"));
    }

    @Override
    public String getName() {
        return "auto_tuning_status_action";
    }

    @Override
    public RestChannelConsumer prepareRequest(final RestRequest request, final NodeClient client) throws IOException {
        return channel -> {
            try {
                AutoTuningService.AutoTuningStatus status = autoTuningService.getStatus();

                XContentBuilder builder = channel.newBuilder();
                builder.startObject();
                builder.field("enabled", status.enabled);
                builder.field("mode", status.mode.name().toLowerCase());

                if (status.learningSince != null) {
                    builder.field("learning_since", status.learningSince.toString());
                    builder.field("learning_complete", status.learningComplete);
                } else {
                    builder.nullField("learning_since");
                    builder.field("learning_complete", false);
                }

                builder.startObject("statistics");
                builder.field("recommendations_generated", status.recommendationsGenerated);
                builder.field("recommendations_applied", status.recommendationsApplied);
                builder.field("recommendations_rejected", status.recommendationsRejected);
                builder.field("pending_recommendations", status.pendingRecommendations);
                builder.endObject();

                builder.endObject();

                channel.sendResponse(new RestResponse(RestStatus.OK, builder));
            } catch (Exception e) {
                channel.sendResponse(new RestResponse(channel, e));
            }
        };
    }
}

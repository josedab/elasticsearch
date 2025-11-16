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

import static org.elasticsearch.rest.RestRequest.Method.POST;

/**
 * REST action for applying auto-tuning recommendations.
 * Endpoint: POST /_auto_tuning/apply/{recommendation_id}
 */
@ServerlessScope(Scope.INTERNAL)
public class RestAutoTuningApplyAction extends BaseRestHandler {

    private final AutoTuningService autoTuningService;

    public RestAutoTuningApplyAction(AutoTuningService autoTuningService) {
        this.autoTuningService = autoTuningService;
    }

    @Override
    public List<Route> routes() {
        return List.of(new Route(POST, "/_auto_tuning/apply/{recommendation_id}"));
    }

    @Override
    public String getName() {
        return "auto_tuning_apply_action";
    }

    @Override
    public RestChannelConsumer prepareRequest(final RestRequest request, final NodeClient client) throws IOException {
        String recommendationId = request.param("recommendation_id");

        return channel -> {
            try {
                boolean success = autoTuningService.applyRecommendation(recommendationId);

                XContentBuilder builder = channel.newBuilder();
                builder.startObject();
                builder.field("recommendation_id", recommendationId);
                builder.field("applied", success);

                if (success) {
                    builder.field("message", "Recommendation applied successfully");
                } else {
                    builder.field("message", "Failed to apply recommendation");
                }

                builder.endObject();

                RestStatus status = success ? RestStatus.OK : RestStatus.BAD_REQUEST;
                channel.sendResponse(new RestResponse(status, builder));
            } catch (Exception e) {
                channel.sendResponse(new RestResponse(channel, e));
            }
        };
    }
}

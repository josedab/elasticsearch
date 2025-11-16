/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.rest.action.admin.indices;

import org.elasticsearch.action.admin.indices.shardsizing.ShardSizingRecommendationAction;
import org.elasticsearch.action.admin.indices.shardsizing.ShardSizingRecommendationRequest;
import org.elasticsearch.action.admin.indices.shardsizing.WorkloadType;
import org.elasticsearch.client.internal.node.NodeClient;
import org.elasticsearch.common.unit.ByteSizeValue;
import org.elasticsearch.common.xcontent.XContentParserUtils;
import org.elasticsearch.rest.BaseRestHandler;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.rest.Scope;
import org.elasticsearch.rest.ServerlessScope;
import org.elasticsearch.rest.action.RestToXContentListener;
import org.elasticsearch.xcontent.XContentParser;

import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.elasticsearch.rest.RestRequest.Method.POST;
import static org.elasticsearch.rest.RestUtils.getAckTimeout;
import static org.elasticsearch.rest.RestUtils.getMasterNodeTimeout;

/**
 * REST handler for shard sizing recommendations.
 * Handles POST /_shard_sizing/recommend
 */
@ServerlessScope(Scope.PUBLIC)
public class RestShardSizingRecommendationAction extends BaseRestHandler {

    private static final Pattern RATE_PATTERN = Pattern.compile("(\\d+)/(s|sec|second)");

    @Override
    public List<Route> routes() {
        return List.of(new Route(POST, "/_shard_sizing/recommend"));
    }

    @Override
    public String getName() {
        return "shard_sizing_recommendation_action";
    }

    @Override
    protected RestChannelConsumer prepareRequest(RestRequest request, NodeClient client) throws IOException {
        ShardSizingRecommendationRequest sizingRequest = new ShardSizingRecommendationRequest();

        if (request.hasContent()) {
            try (XContentParser parser = request.contentParser()) {
                parseRequestBody(parser, sizingRequest);
            }
        }

        return channel -> client.execute(
            ShardSizingRecommendationAction.INSTANCE,
            sizingRequest,
            new RestToXContentListener<>(channel)
        );
    }

    private void parseRequestBody(XContentParser parser, ShardSizingRecommendationRequest request) throws IOException {
        XContentParser.Token token = parser.nextToken();
        XContentParserUtils.ensureExpectedToken(XContentParser.Token.START_OBJECT, token, parser);

        String currentFieldName = null;
        while ((token = parser.nextToken()) != XContentParser.Token.END_OBJECT) {
            if (token == XContentParser.Token.FIELD_NAME) {
                currentFieldName = parser.currentName();
            } else if (token.isValue()) {
                switch (currentFieldName) {
                    case "expected_data_size":
                        request.setExpectedDataSize(parseByteSize(parser.text()));
                        break;
                    case "write_rate":
                        request.setWriteRateDocsPerSec(parseRate(parser.text()));
                        break;
                    case "search_rate":
                        request.setSearchRateQPS(parseRate(parser.text()));
                        break;
                    case "workload_type":
                        request.setWorkloadType(WorkloadType.fromString(parser.text()));
                        break;
                    case "retention_days":
                        request.setRetentionDays(parser.intValue());
                        break;
                    default:
                        // Ignore unknown fields
                        break;
                }
            }
        }
    }

    private ByteSizeValue parseByteSize(String value) {
        try {
            return ByteSizeValue.parseBytesSizeValue(value, "expected_data_size");
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid byte size value: " + value, e);
        }
    }

    private long parseRate(String value) {
        // Handle formats like "10000/s", "5000/sec", or plain numbers
        Matcher matcher = RATE_PATTERN.matcher(value.toLowerCase());
        if (matcher.matches()) {
            return Long.parseLong(matcher.group(1));
        }

        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid rate value: " + value + ". Expected format: '10000/s' or '10000'", e);
        }
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.rest.action.admin.indices;

import org.elasticsearch.action.admin.indices.vectorwarm.VectorWarmRequest;
import org.elasticsearch.action.support.IndicesOptions;
import org.elasticsearch.client.internal.node.NodeClient;
import org.elasticsearch.common.Strings;
import org.elasticsearch.rest.BaseRestHandler;
import org.elasticsearch.rest.RestRequest;
import org.elasticsearch.rest.Scope;
import org.elasticsearch.rest.ServerlessScope;
import org.elasticsearch.rest.action.RestToXContentListener;
import org.elasticsearch.xcontent.XContentParser;

import java.io.IOException;
import java.util.List;

import static org.elasticsearch.rest.RestRequest.Method.POST;

/**
 * REST handler for warming HNSW vector graphs.
 */
@ServerlessScope(value = Scope.INTERNAL)
public class RestVectorWarmAction extends BaseRestHandler {

    @Override
    public List<Route> routes() {
        return List.of(new Route(POST, "/_vector/warm"), new Route(POST, "/{index}/_vector/warm"));
    }

    @Override
    public String getName() {
        return "vector_warm_action";
    }

    @Override
    public RestChannelConsumer prepareRequest(final RestRequest request, final NodeClient client) throws IOException {
        VectorWarmRequest vectorWarmRequest = new VectorWarmRequest(Strings.splitStringByCommaToArray(request.param("index")));
        vectorWarmRequest.indicesOptions(IndicesOptions.fromRequest(request, vectorWarmRequest.indicesOptions()));

        // Parse the request body if present
        if (request.hasContent()) {
            try (XContentParser parser = request.contentParser()) {
                fromRequest(parser, vectorWarmRequest);
            }
        }

        // Parse query parameters
        String fieldsParam = request.param("fields");
        if (fieldsParam != null) {
            vectorWarmRequest.fields(Strings.splitStringByCommaToArray(fieldsParam));
        }

        return channel -> client.execute(
            org.elasticsearch.action.admin.indices.vectorwarm.TransportVectorWarmAction.TYPE,
            vectorWarmRequest,
            new RestToXContentListener<>(channel)
        );
    }

    @Override
    public boolean canTripCircuitBreaker() {
        return false;
    }

    /**
     * Parse the request body to populate the VectorWarmRequest.
     */
    public static void fromRequest(XContentParser parser, VectorWarmRequest request) throws IOException {
        XContentParser.Token token;
        String currentFieldName = null;

        while ((token = parser.nextToken()) != XContentParser.Token.END_OBJECT) {
            if (token == XContentParser.Token.FIELD_NAME) {
                currentFieldName = parser.currentName();
            } else if (token == XContentParser.Token.START_ARRAY) {
                if ("fields".equals(currentFieldName)) {
                    List<String> fields = new java.util.ArrayList<>();
                    while ((token = parser.nextToken()) != XContentParser.Token.END_ARRAY) {
                        fields.add(parser.text());
                    }
                    request.fields(fields.toArray(new String[0]));
                }
            }
        }
    }
}

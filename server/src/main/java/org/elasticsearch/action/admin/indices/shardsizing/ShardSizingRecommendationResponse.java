/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.shardsizing;

import org.elasticsearch.action.ActionResponse;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;

/**
 * Response containing shard sizing recommendations.
 */
public class ShardSizingRecommendationResponse extends ActionResponse implements ToXContentObject {

    private final ShardRecommendation recommendation;

    public ShardSizingRecommendationResponse(ShardRecommendation recommendation) {
        this.recommendation = recommendation;
    }

    public ShardSizingRecommendationResponse(StreamInput in) throws IOException {
        super(in);
        this.recommendation = new ShardRecommendation(in);
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        recommendation.writeTo(out);
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject();
        recommendation.toXContent(builder, params);
        builder.endObject();
        return builder;
    }

    public ShardRecommendation getRecommendation() {
        return recommendation;
    }
}

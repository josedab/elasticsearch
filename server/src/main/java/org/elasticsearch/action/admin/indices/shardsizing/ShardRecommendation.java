/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.shardsizing;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Represents a shard sizing recommendation including the recommended number of shards,
 * confidence level, rationale, and alternative configurations.
 */
public class ShardRecommendation implements Writeable, ToXContentObject {

    private final int recommendedShards;
    private final Confidence confidence;
    private final Map<String, String> rationale;
    private final List<Alternative> alternatives;

    public enum Confidence {
        LOW, MEDIUM, HIGH, VERY_HIGH;

        @Override
        public String toString() {
            return name().toLowerCase().replace('_', '_');
        }
    }

    public static class Alternative implements Writeable, ToXContentObject {
        private final int shards;
        private final String description;
        private final String tradeoffs;

        public Alternative(int shards, String description, String tradeoffs) {
            this.shards = shards;
            this.description = description;
            this.tradeoffs = tradeoffs;
        }

        public Alternative(StreamInput in) throws IOException {
            this.shards = in.readVInt();
            this.description = in.readString();
            this.tradeoffs = in.readString();
        }

        @Override
        public void writeTo(StreamOutput out) throws IOException {
            out.writeVInt(shards);
            out.writeString(description);
            out.writeString(tradeoffs);
        }

        @Override
        public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
            builder.startObject();
            builder.field("shards", shards);
            builder.field("description", description);
            builder.field("tradeoffs", tradeoffs);
            builder.endObject();
            return builder;
        }

        public int getShards() {
            return shards;
        }

        public String getDescription() {
            return description;
        }

        public String getTradeoffs() {
            return tradeoffs;
        }
    }

    public ShardRecommendation(
        int recommendedShards,
        Confidence confidence,
        Map<String, String> rationale,
        List<Alternative> alternatives
    ) {
        this.recommendedShards = recommendedShards;
        this.confidence = confidence;
        this.rationale = rationale;
        this.alternatives = alternatives;
    }

    public ShardRecommendation(StreamInput in) throws IOException {
        this.recommendedShards = in.readVInt();
        this.confidence = Confidence.valueOf(in.readString());
        this.rationale = in.readMap(StreamInput::readString);
        this.alternatives = in.readCollectionAsList(Alternative::new);
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeVInt(recommendedShards);
        out.writeString(confidence.name());
        out.writeMap(rationale, StreamOutput::writeString);
        out.writeCollection(alternatives);
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject("recommendation");
        builder.field("number_of_shards", recommendedShards);
        builder.field("confidence", confidence.toString());

        builder.startObject("rationale");
        for (Map.Entry<String, String> entry : rationale.entrySet()) {
            builder.field(entry.getKey(), entry.getValue());
        }
        builder.endObject();

        if (alternatives != null && !alternatives.isEmpty()) {
            builder.startArray("alternatives");
            for (Alternative alt : alternatives) {
                alt.toXContent(builder, params);
            }
            builder.endArray();
        }

        builder.endObject();
        return builder;
    }

    public int getRecommendedShards() {
        return recommendedShards;
    }

    public Confidence getConfidence() {
        return confidence;
    }

    public Map<String, String> getRationale() {
        return rationale;
    }

    public List<Alternative> getAlternatives() {
        return alternatives;
    }
}

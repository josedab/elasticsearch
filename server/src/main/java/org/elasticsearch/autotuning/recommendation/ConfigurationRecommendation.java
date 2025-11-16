/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.recommendation;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.time.Instant;
import java.util.Objects;

/**
 * Represents a configuration recommendation from the auto-tuning framework.
 * Includes the setting, values, reasoning, impact, and confidence level.
 */
public class ConfigurationRecommendation implements Writeable, ToXContentObject {
    private final String id;
    private final String indexName; // null for cluster-level settings
    private final String setting;
    private final Object currentValue;
    private final Object recommendedValue;
    private final String reason;
    private final Impact impact;
    private final Confidence confidence;
    private final boolean autoApply;
    private final boolean approvalRequired;
    private final Instant timestamp;

    /**
     * Impact level of applying the recommendation.
     */
    public enum Impact {
        NONE("No disruption, immediate effect"),
        LOW("Dynamic setting, immediate effect, no reindexing"),
        MEDIUM("Requires shard rebalancing, minor disruption"),
        HIGH("Requires reindex, significant disruption"),
        CRITICAL("Requires cluster restart, major disruption");

        private final String description;

        Impact(String description) {
            this.description = description;
        }

        public String getDescription() {
            return description;
        }

        public static Impact readFrom(StreamInput in) throws IOException {
            return in.readEnum(Impact.class);
        }

        public void writeTo(StreamOutput out) throws IOException {
            out.writeEnum(this);
        }
    }

    /**
     * Confidence level in the recommendation.
     */
    public enum Confidence {
        LOW(0.60, 0.70, "60-70% confident"),
        MEDIUM(0.70, 0.85, "70-85% confident"),
        HIGH(0.85, 0.95, "85-95% confident"),
        VERY_HIGH(0.95, 1.0, "95%+ confident");

        private final double minConfidence;
        private final double maxConfidence;
        private final String description;

        Confidence(double minConfidence, double maxConfidence, String description) {
            this.minConfidence = minConfidence;
            this.maxConfidence = maxConfidence;
            this.description = description;
        }

        public double getMinConfidence() {
            return minConfidence;
        }

        public double getMaxConfidence() {
            return maxConfidence;
        }

        public String getDescription() {
            return description;
        }

        public static Confidence readFrom(StreamInput in) throws IOException {
            return in.readEnum(Confidence.class);
        }

        public void writeTo(StreamOutput out) throws IOException {
            out.writeEnum(this);
        }
    }

    public ConfigurationRecommendation(
        String id,
        String indexName,
        String setting,
        Object currentValue,
        Object recommendedValue,
        String reason,
        Impact impact,
        Confidence confidence,
        boolean autoApply,
        boolean approvalRequired,
        Instant timestamp
    ) {
        this.id = Objects.requireNonNull(id, "id cannot be null");
        this.indexName = indexName;
        this.setting = Objects.requireNonNull(setting, "setting cannot be null");
        this.currentValue = currentValue;
        this.recommendedValue = Objects.requireNonNull(recommendedValue, "recommendedValue cannot be null");
        this.reason = Objects.requireNonNull(reason, "reason cannot be null");
        this.impact = Objects.requireNonNull(impact, "impact cannot be null");
        this.confidence = Objects.requireNonNull(confidence, "confidence cannot be null");
        this.autoApply = autoApply;
        this.approvalRequired = approvalRequired;
        this.timestamp = Objects.requireNonNull(timestamp, "timestamp cannot be null");
    }

    public ConfigurationRecommendation(StreamInput in) throws IOException {
        this.id = in.readString();
        this.indexName = in.readOptionalString();
        this.setting = in.readString();
        this.currentValue = in.readGenericValue();
        this.recommendedValue = in.readGenericValue();
        this.reason = in.readString();
        this.impact = Impact.readFrom(in);
        this.confidence = Confidence.readFrom(in);
        this.autoApply = in.readBoolean();
        this.approvalRequired = in.readBoolean();
        this.timestamp = in.readInstant();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(id);
        out.writeOptionalString(indexName);
        out.writeString(setting);
        out.writeGenericValue(currentValue);
        out.writeGenericValue(recommendedValue);
        out.writeString(reason);
        impact.writeTo(out);
        confidence.writeTo(out);
        out.writeBoolean(autoApply);
        out.writeBoolean(approvalRequired);
        out.writeInstant(timestamp);
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject();
        builder.field("id", id);
        if (indexName != null) {
            builder.field("index", indexName);
        }
        builder.field("setting", setting);
        builder.field("current_value", currentValue);
        builder.field("recommended_value", recommendedValue);
        builder.field("reason", reason);
        builder.field("impact", impact.name());
        builder.field("impact_description", impact.getDescription());
        builder.field("confidence", confidence.name());
        builder.field("confidence_description", confidence.getDescription());
        builder.field("auto_apply", autoApply);
        builder.field("approval_required", approvalRequired);
        builder.field("timestamp", timestamp.toString());
        builder.endObject();
        return builder;
    }

    // Getters
    public String getId() {
        return id;
    }

    public String getIndexName() {
        return indexName;
    }

    public String getSetting() {
        return setting;
    }

    public Object getCurrentValue() {
        return currentValue;
    }

    public Object getRecommendedValue() {
        return recommendedValue;
    }

    public String getReason() {
        return reason;
    }

    public Impact getImpact() {
        return impact;
    }

    public Confidence getConfidence() {
        return confidence;
    }

    public boolean isAutoApply() {
        return autoApply;
    }

    public boolean isApprovalRequired() {
        return approvalRequired;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ConfigurationRecommendation that = (ConfigurationRecommendation) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}

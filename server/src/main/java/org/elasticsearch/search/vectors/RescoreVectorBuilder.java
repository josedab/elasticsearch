/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.search.vectors;

import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.TransportVersion;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.rest.RestStatus;
import org.elasticsearch.xcontent.ConstructingObjectParser;
import org.elasticsearch.xcontent.ObjectParser;
import org.elasticsearch.xcontent.ParseField;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;
import org.elasticsearch.xcontent.XContentParser;

import java.io.IOException;
import java.util.Objects;

public class RescoreVectorBuilder implements Writeable, ToXContentObject {

    public static final ParseField OVERSAMPLE_FIELD = new ParseField("oversample");
    public static final ParseField STRATEGY_FIELD = new ParseField("strategy");
    public static final ParseField MIN_OVERSAMPLE_FIELD = new ParseField("min_oversample");
    public static final ParseField MAX_OVERSAMPLE_FIELD = new ParseField("max_oversample");
    public static final ParseField QUALITY_THRESHOLD_FIELD = new ParseField("quality_threshold");

    public static final float NO_OVERSAMPLE = 0.0F;
    public static final float MIN_OVERSAMPLE = 1.0F;
    public static final float DEFAULT_MIN_OVERSAMPLE = 1.5F;
    public static final float DEFAULT_MAX_OVERSAMPLE = 8.0F;
    public static final float DEFAULT_QUALITY_THRESHOLD = 0.95F;

    private static final ConstructingObjectParser<RescoreVectorBuilder, Void> PARSER = new ConstructingObjectParser<>(
        "rescore_vector",
        args -> {
            // For backward compatibility, if only oversample is provided, create fixed strategy
            if (args[0] != null && args[1] == null) {
                return new RescoreVectorBuilder((Float) args[0]);
            }
            // Otherwise, create with strategy
            return new RescoreVectorBuilder(
                (Float) args[0],
                (RescoreStrategy) args[1],
                (Float) args[2],
                (Float) args[3],
                (Float) args[4]
            );
        }
    );

    static {
        PARSER.declareFloat(ConstructingObjectParser.optionalConstructorArg(), OVERSAMPLE_FIELD);
        PARSER.declareField(
            ConstructingObjectParser.optionalConstructorArg(),
            p -> RescoreStrategy.fromString(p.text()),
            STRATEGY_FIELD,
            ObjectParser.ValueType.STRING
        );
        PARSER.declareFloat(ConstructingObjectParser.optionalConstructorArg(), MIN_OVERSAMPLE_FIELD);
        PARSER.declareFloat(ConstructingObjectParser.optionalConstructorArg(), MAX_OVERSAMPLE_FIELD);
        PARSER.declareFloat(ConstructingObjectParser.optionalConstructorArg(), QUALITY_THRESHOLD_FIELD);
    }

    private static final TransportVersion RESCORE_VECTOR_ALLOW_ZERO = TransportVersion.fromName("rescore_vector_allow_zero");
    private static final TransportVersion ADAPTIVE_OVERSAMPLE_VERSION = TransportVersion.fromName("adaptive_oversample_version");

    public enum RescoreStrategy {
        FIXED,
        ADAPTIVE;

        public static RescoreStrategy fromString(String strategy) {
            return valueOf(strategy.toUpperCase());
        }

        @Override
        public String toString() {
            return name().toLowerCase();
        }
    }

    // Oversample is required for FIXED strategy
    private final Float oversample;
    private final RescoreStrategy strategy;
    private final Float minOversample;
    private final Float maxOversample;
    private final Float qualityThreshold;

    // Constructor for fixed strategy (backward compatibility)
    public RescoreVectorBuilder(float numCandidatesFactor) {
        this(numCandidatesFactor, RescoreStrategy.FIXED, null, null, null);
    }

    // Constructor for adaptive strategy
    public RescoreVectorBuilder(
        Float oversample,
        RescoreStrategy strategy,
        Float minOversample,
        Float maxOversample,
        Float qualityThreshold
    ) {
        this.strategy = strategy != null ? strategy : RescoreStrategy.FIXED;

        if (this.strategy == RescoreStrategy.FIXED) {
            if (oversample == null) {
                throw new IllegalArgumentException("[" + OVERSAMPLE_FIELD.getPreferredName() + "] must be set for fixed strategy");
            }
            if (oversample < MIN_OVERSAMPLE && oversample != NO_OVERSAMPLE) {
                throw new IllegalArgumentException("[" + OVERSAMPLE_FIELD.getPreferredName() + "] must be >= " + MIN_OVERSAMPLE + " or 0");
            }
            this.oversample = oversample;
            this.minOversample = null;
            this.maxOversample = null;
            this.qualityThreshold = null;
        } else {
            // Adaptive strategy
            float minOver = minOversample != null ? minOversample : DEFAULT_MIN_OVERSAMPLE;
            float maxOver = maxOversample != null ? maxOversample : DEFAULT_MAX_OVERSAMPLE;
            float qualThresh = qualityThreshold != null ? qualityThreshold : DEFAULT_QUALITY_THRESHOLD;

            if (minOver < MIN_OVERSAMPLE) {
                throw new IllegalArgumentException(
                    "[" + MIN_OVERSAMPLE_FIELD.getPreferredName() + "] must be >= " + MIN_OVERSAMPLE
                );
            }
            if (maxOver < minOver) {
                throw new IllegalArgumentException(
                    "["
                        + MAX_OVERSAMPLE_FIELD.getPreferredName()
                        + "] must be >= ["
                        + MIN_OVERSAMPLE_FIELD.getPreferredName()
                        + "]"
                );
            }
            if (qualThresh <= 0.0f || qualThresh > 1.0f) {
                throw new IllegalArgumentException("[" + QUALITY_THRESHOLD_FIELD.getPreferredName() + "] must be between 0.0 and 1.0");
            }

            this.oversample = oversample; // Can be null for adaptive
            this.minOversample = minOver;
            this.maxOversample = maxOver;
            this.qualityThreshold = qualThresh;
        }
    }

    public RescoreVectorBuilder(StreamInput in) throws IOException {
        this.oversample = in.readOptionalFloat();
        if (in.getTransportVersion().onOrAfter(ADAPTIVE_OVERSAMPLE_VERSION)) {
            String strategyName = in.readOptionalString();
            this.strategy = strategyName != null ? RescoreStrategy.fromString(strategyName) : RescoreStrategy.FIXED;
            this.minOversample = in.readOptionalFloat();
            this.maxOversample = in.readOptionalFloat();
            this.qualityThreshold = in.readOptionalFloat();
        } else {
            // Backward compatibility: if oversample is present, use fixed strategy
            this.strategy = this.oversample != null ? RescoreStrategy.FIXED : RescoreStrategy.FIXED;
            this.minOversample = null;
            this.maxOversample = null;
            this.qualityThreshold = null;
        }
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        // We don't want to serialize a `0` oversample to a node that doesn't know what to do with it.
        if (oversample != null && oversample == NO_OVERSAMPLE && out.getTransportVersion().supports(RESCORE_VECTOR_ALLOW_ZERO) == false) {
            throw new ElasticsearchStatusException(
                "[rescore_vector] does not support a 0 for ["
                    + OVERSAMPLE_FIELD.getPreferredName()
                    + "] before version ["
                    + RESCORE_VECTOR_ALLOW_ZERO.toReleaseVersion()
                    + "]",
                RestStatus.BAD_REQUEST
            );
        }
        out.writeOptionalFloat(oversample);
        if (out.getTransportVersion().onOrAfter(ADAPTIVE_OVERSAMPLE_VERSION)) {
            out.writeOptionalString(strategy != null ? strategy.toString() : null);
            out.writeOptionalFloat(minOversample);
            out.writeOptionalFloat(maxOversample);
            out.writeOptionalFloat(qualityThreshold);
        }
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject();
        if (strategy != null) {
            builder.field(STRATEGY_FIELD.getPreferredName(), strategy.toString());
        }
        if (oversample != null) {
            builder.field(OVERSAMPLE_FIELD.getPreferredName(), oversample);
        }
        if (minOversample != null) {
            builder.field(MIN_OVERSAMPLE_FIELD.getPreferredName(), minOversample);
        }
        if (maxOversample != null) {
            builder.field(MAX_OVERSAMPLE_FIELD.getPreferredName(), maxOversample);
        }
        if (qualityThreshold != null) {
            builder.field(QUALITY_THRESHOLD_FIELD.getPreferredName(), qualityThreshold);
        }
        builder.endObject();
        return builder;
    }

    public static RescoreVectorBuilder fromXContent(XContentParser parser) {
        return PARSER.apply(parser, null);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RescoreVectorBuilder that = (RescoreVectorBuilder) o;
        return Objects.equals(oversample, that.oversample)
            && strategy == that.strategy
            && Objects.equals(minOversample, that.minOversample)
            && Objects.equals(maxOversample, that.maxOversample)
            && Objects.equals(qualityThreshold, that.qualityThreshold);
    }

    @Override
    public int hashCode() {
        return Objects.hash(oversample, strategy, minOversample, maxOversample, qualityThreshold);
    }

    public Float oversample() {
        return oversample;
    }

    public RescoreStrategy strategy() {
        return strategy;
    }

    public Float minOversample() {
        return minOversample;
    }

    public Float maxOversample() {
        return maxOversample;
    }

    public Float qualityThreshold() {
        return qualityThreshold;
    }
}

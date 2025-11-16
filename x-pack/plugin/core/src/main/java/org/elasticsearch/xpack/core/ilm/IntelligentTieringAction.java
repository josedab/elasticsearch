/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm;

import org.elasticsearch.client.internal.Client;
import org.elasticsearch.common.Strings;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.xcontent.ConstructingObjectParser;
import org.elasticsearch.xcontent.ParseField;
import org.elasticsearch.xcontent.XContentBuilder;
import org.elasticsearch.xcontent.XContentParser;
import org.elasticsearch.xpack.core.ilm.Step.StepKey;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * A {@link LifecycleAction} which enables intelligent storage tiering based on access patterns.
 * This action analyzes index access patterns and automatically migrates indices to the most
 * appropriate tier (hot, warm, cold, or frozen) to optimize cost and performance.
 */
public class IntelligentTieringAction implements LifecycleAction {
    public static final String NAME = "intelligent_tiering";
    public static final ParseField ENABLED_FIELD = new ParseField("enabled");

    public static final IntelligentTieringAction ENABLED = new IntelligentTieringAction(true);
    public static final IntelligentTieringAction DISABLED = new IntelligentTieringAction(false);

    public static final String CONDITIONAL_SKIP_INTELLIGENT_TIERING_STEP = BranchingStep.NAME
        + "-check-skip-intelligent-tiering";

    private static final ConstructingObjectParser<IntelligentTieringAction, Void> PARSER = new ConstructingObjectParser<>(
        NAME,
        a -> a[0] == null || (boolean) a[0] ? ENABLED : DISABLED
    );

    static {
        PARSER.declareBoolean(ConstructingObjectParser.optionalConstructorArg(), ENABLED_FIELD);
    }

    private final boolean enabled;

    public static IntelligentTieringAction parse(XContentParser parser) {
        return PARSER.apply(parser, null);
    }

    private IntelligentTieringAction(boolean enabled) {
        this.enabled = enabled;
    }

    public static IntelligentTieringAction readFrom(StreamInput in) throws IOException {
        return in.readBoolean() ? ENABLED : DISABLED;
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeBoolean(enabled);
    }

    @Override
    public String getWriteableName() {
        return NAME;
    }

    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject();
        builder.field(ENABLED_FIELD.getPreferredName(), enabled);
        builder.endObject();
        return builder;
    }

    @Override
    public boolean isSafeAction() {
        return true;
    }

    @Override
    public List<Step> toSteps(Client client, String phase, StepKey nextStepKey) {
        if (enabled) {
            StepKey preIntelligentTieringKey = new StepKey(phase, NAME, CONDITIONAL_SKIP_INTELLIGENT_TIERING_STEP);
            StepKey evaluateAccessPatternsKey = new StepKey(phase, NAME, "evaluate-access-patterns");

            BranchingStep conditionalSkipActionStep = new BranchingStep(
                preIntelligentTieringKey,
                evaluateAccessPatternsKey,
                nextStepKey,
                (index, project) -> {
                    // Skip if intelligent tiering is not enabled for this index
                    return false;
                }
            );

            // This step will evaluate access patterns and determine the optimal tier
            IntelligentTieringStep evaluateStep = new IntelligentTieringStep(evaluateAccessPatternsKey, nextStepKey, client);

            return List.of(conditionalSkipActionStep, evaluateStep);
        } else {
            return List.of();
        }
    }

    @Override
    public int hashCode() {
        return Objects.hash(enabled);
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == null) {
            return false;
        }
        if (obj.getClass() != getClass()) {
            return false;
        }
        IntelligentTieringAction other = (IntelligentTieringAction) obj;
        return Objects.equals(enabled, other.enabled);
    }

    @Override
    public String toString() {
        return Strings.toString(this);
    }
}

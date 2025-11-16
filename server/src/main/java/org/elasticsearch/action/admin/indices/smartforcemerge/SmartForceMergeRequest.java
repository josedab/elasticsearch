/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.smartforcemerge;

import org.elasticsearch.action.ActionRequestValidationException;
import org.elasticsearch.action.support.broadcast.BroadcastRequest;
import org.elasticsearch.common.UUIDs;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.core.TimeValue;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.elasticsearch.action.ValidateActions.addValidationError;

/**
 * A smart force merge request that provides intelligent handling of vector fields
 * and time-bounded merge operations.
 */
public class SmartForceMergeRequest extends BroadcastRequest<SmartForceMergeRequest> {

    public static final class Defaults {
        public static final int MAX_NUM_SEGMENTS = -1;
        public static final boolean ONLY_EXPUNGE_DELETES = false;
        public static final boolean FLUSH = true;
        public static final VectorStrategy VECTOR_STRATEGY = VectorStrategy.SKIP;
        public static final boolean ALLOW_PARTIAL = true;
        public static final TimeValue MAX_MERGE_TIME = TimeValue.ZERO; // No limit by default
        public static final long MAX_MEMORY = -1; // No limit by default
    }

    private int maxNumSegments = Defaults.MAX_NUM_SEGMENTS;
    private boolean onlyExpungeDeletes = Defaults.ONLY_EXPUNGE_DELETES;
    private boolean flush = Defaults.FLUSH;
    private VectorStrategy vectorStrategy = Defaults.VECTOR_STRATEGY;
    private Set<String> excludeFields = Collections.emptySet();
    private boolean allowPartial = Defaults.ALLOW_PARTIAL;
    private TimeValue maxMergeTime = Defaults.MAX_MERGE_TIME;
    private long maxMemory = Defaults.MAX_MEMORY;
    private boolean shouldStoreResult;
    private final String forceMergeUUID;

    /**
     * Constructs a smart force merge request over one or more indices.
     *
     * @param indices The indices to merge
     */
    public SmartForceMergeRequest(String... indices) {
        super(indices);
        forceMergeUUID = UUIDs.randomBase64UUID();
    }

    public SmartForceMergeRequest(StreamInput in) throws IOException {
        super(in);
        maxNumSegments = in.readInt();
        onlyExpungeDeletes = in.readBoolean();
        flush = in.readBoolean();
        vectorStrategy = VectorStrategy.readFrom(in);
        excludeFields = in.readCollectionAsImmutableSet(StreamInput::readString);
        allowPartial = in.readBoolean();
        maxMergeTime = in.readTimeValue();
        maxMemory = in.readLong();
        forceMergeUUID = in.readString();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        super.writeTo(out);
        out.writeInt(maxNumSegments);
        out.writeBoolean(onlyExpungeDeletes);
        out.writeBoolean(flush);
        vectorStrategy.writeTo(out);
        out.writeStringCollection(excludeFields);
        out.writeBoolean(allowPartial);
        out.writeTimeValue(maxMergeTime);
        out.writeLong(maxMemory);
        out.writeString(forceMergeUUID);
    }

    public int maxNumSegments() {
        return maxNumSegments;
    }

    public SmartForceMergeRequest maxNumSegments(int maxNumSegments) {
        this.maxNumSegments = maxNumSegments;
        return this;
    }

    public boolean onlyExpungeDeletes() {
        return onlyExpungeDeletes;
    }

    public SmartForceMergeRequest onlyExpungeDeletes(boolean onlyExpungeDeletes) {
        this.onlyExpungeDeletes = onlyExpungeDeletes;
        return this;
    }

    public boolean flush() {
        return flush;
    }

    public SmartForceMergeRequest flush(boolean flush) {
        this.flush = flush;
        return this;
    }

    public VectorStrategy vectorStrategy() {
        return vectorStrategy;
    }

    public SmartForceMergeRequest vectorStrategy(VectorStrategy vectorStrategy) {
        this.vectorStrategy = vectorStrategy;
        return this;
    }

    public Set<String> excludeFields() {
        return excludeFields;
    }

    public SmartForceMergeRequest excludeFields(Set<String> excludeFields) {
        this.excludeFields = new HashSet<>(excludeFields);
        return this;
    }

    public boolean allowPartial() {
        return allowPartial;
    }

    public SmartForceMergeRequest allowPartial(boolean allowPartial) {
        this.allowPartial = allowPartial;
        return this;
    }

    public TimeValue maxMergeTime() {
        return maxMergeTime;
    }

    public SmartForceMergeRequest maxMergeTime(TimeValue maxMergeTime) {
        this.maxMergeTime = maxMergeTime;
        return this;
    }

    public long maxMemory() {
        return maxMemory;
    }

    public SmartForceMergeRequest maxMemory(long maxMemory) {
        this.maxMemory = maxMemory;
        return this;
    }

    public String forceMergeUUID() {
        return forceMergeUUID;
    }

    public SmartForceMergeRequest setShouldStoreResult(boolean shouldStoreResult) {
        this.shouldStoreResult = shouldStoreResult;
        return this;
    }

    @Override
    public boolean getShouldStoreResult() {
        return shouldStoreResult;
    }

    @Override
    public ActionRequestValidationException validate() {
        ActionRequestValidationException validationError = super.validate();

        if (onlyExpungeDeletes && maxNumSegments != Defaults.MAX_NUM_SEGMENTS) {
            validationError = addValidationError(
                "cannot set only_expunge_deletes and max_num_segments at the same time, those two parameters are mutually exclusive",
                validationError
            );
        }

        if (vectorStrategy == VectorStrategy.INCREMENTAL) {
            validationError = addValidationError(
                "incremental vector strategy is not yet implemented. Use 'skip' or 'rebuild'",
                validationError
            );
        }

        if (maxMergeTime != null && maxMergeTime.millis() < 0) {
            validationError = addValidationError("max_merge_time must be positive", validationError);
        }

        if (maxMemory < -1) {
            validationError = addValidationError("max_memory must be positive or -1 for unlimited", validationError);
        }

        return validationError;
    }

    @Override
    public String getDescription() {
        return "Smart-force-merge indices "
            + Arrays.toString(indices())
            + ", maxSegments["
            + maxNumSegments
            + "], onlyExpungeDeletes["
            + onlyExpungeDeletes
            + "], flush["
            + flush
            + "], vectorStrategy["
            + vectorStrategy
            + "], excludeFields["
            + excludeFields
            + "], maxMergeTime["
            + maxMergeTime
            + "], allowPartial["
            + allowPartial
            + "]";
    }

    @Override
    public String toString() {
        return "SmartForceMergeRequest{"
            + "maxNumSegments="
            + maxNumSegments
            + ", onlyExpungeDeletes="
            + onlyExpungeDeletes
            + ", flush="
            + flush
            + ", vectorStrategy="
            + vectorStrategy
            + ", excludeFields="
            + excludeFields
            + ", allowPartial="
            + allowPartial
            + ", maxMergeTime="
            + maxMergeTime
            + ", maxMemory="
            + maxMemory
            + '}';
    }
}

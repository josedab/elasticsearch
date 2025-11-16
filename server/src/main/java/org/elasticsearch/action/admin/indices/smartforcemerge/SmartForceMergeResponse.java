/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.smartforcemerge;

import org.elasticsearch.action.support.broadcast.BroadcastResponse;
import org.elasticsearch.action.support.broadcast.BroadcastShardOperationFailedException;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Response for smart force merge operation containing detailed merge statistics.
 */
public class SmartForceMergeResponse extends BroadcastResponse {

    private final SmartForceMergeResult result;

    public SmartForceMergeResponse(
        int totalShards,
        int successfulShards,
        int failedShards,
        List<BroadcastShardOperationFailedException> shardFailures,
        SmartForceMergeResult result
    ) {
        super(totalShards, successfulShards, failedShards, shardFailures);
        this.result = result;
    }

    public SmartForceMergeResponse(StreamInput in) throws IOException {
        super(in);
        this.result = new SmartForceMergeResult(in);
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        super.writeTo(out);
        result.writeTo(out);
    }

    public SmartForceMergeResult getResult() {
        return result;
    }

    @Override
    protected void addCustomXContent(XContentBuilder builder, Params params) throws IOException {
        builder.field("result");
        result.toXContent(builder, params);
    }

    /**
     * Detailed result information for a smart force merge operation.
     */
    public static class SmartForceMergeResult {
        private final String status;
        private final int segmentsBefore;
        private final int segmentsAfter;
        private final TimeValue timeElapsed;
        private final TimeValue timeBudget;
        private final boolean timeBudgetExceeded;
        private final Set<String> fieldsMerged;
        private final Set<String> fieldsSkipped;
        private final int vectorGraphsPreserved;
        private final long storageSaved;
        private final List<String> warnings;

        public SmartForceMergeResult(
            String status,
            int segmentsBefore,
            int segmentsAfter,
            TimeValue timeElapsed,
            TimeValue timeBudget,
            boolean timeBudgetExceeded,
            Set<String> fieldsMerged,
            Set<String> fieldsSkipped,
            int vectorGraphsPreserved,
            long storageSaved,
            List<String> warnings
        ) {
            this.status = status;
            this.segmentsBefore = segmentsBefore;
            this.segmentsAfter = segmentsAfter;
            this.timeElapsed = timeElapsed;
            this.timeBudget = timeBudget;
            this.timeBudgetExceeded = timeBudgetExceeded;
            this.fieldsMerged = fieldsMerged;
            this.fieldsSkipped = fieldsSkipped;
            this.vectorGraphsPreserved = vectorGraphsPreserved;
            this.storageSaved = storageSaved;
            this.warnings = warnings;
        }

        public SmartForceMergeResult(StreamInput in) throws IOException {
            this.status = in.readString();
            this.segmentsBefore = in.readInt();
            this.segmentsAfter = in.readInt();
            this.timeElapsed = in.readTimeValue();
            this.timeBudget = in.readTimeValue();
            this.timeBudgetExceeded = in.readBoolean();
            this.fieldsMerged = in.readCollectionAsImmutableSet(StreamInput::readString);
            this.fieldsSkipped = in.readCollectionAsImmutableSet(StreamInput::readString);
            this.vectorGraphsPreserved = in.readInt();
            this.storageSaved = in.readLong();
            this.warnings = in.readStringCollectionAsList();
        }

        public void writeTo(StreamOutput out) throws IOException {
            out.writeString(status);
            out.writeInt(segmentsBefore);
            out.writeInt(segmentsAfter);
            out.writeTimeValue(timeElapsed);
            out.writeTimeValue(timeBudget);
            out.writeBoolean(timeBudgetExceeded);
            out.writeStringCollection(fieldsMerged);
            out.writeStringCollection(fieldsSkipped);
            out.writeInt(vectorGraphsPreserved);
            out.writeLong(storageSaved);
            out.writeStringCollection(warnings);
        }

        public void toXContent(XContentBuilder builder, Params params) throws IOException {
            builder.startObject();
            builder.field("status", status);
            builder.field("segments_before", segmentsBefore);
            builder.field("segments_after", segmentsAfter);
            builder.field("time_elapsed", timeElapsed.toString());
            builder.field("time_budget", timeBudget.toString());
            builder.field("time_budget_exceeded", timeBudgetExceeded);
            builder.field("fields_merged", fieldsMerged);
            builder.field("fields_skipped", fieldsSkipped);
            builder.field("vector_graphs_preserved", vectorGraphsPreserved);
            builder.field("storage_saved", storageSaved);
            if (warnings != null && !warnings.isEmpty()) {
                builder.field("warnings", warnings);
            }
            builder.endObject();
        }

        public String getStatus() {
            return status;
        }

        public int getSegmentsBefore() {
            return segmentsBefore;
        }

        public int getSegmentsAfter() {
            return segmentsAfter;
        }

        public TimeValue getTimeElapsed() {
            return timeElapsed;
        }

        public boolean isTimeBudgetExceeded() {
            return timeBudgetExceeded;
        }

        public Set<String> getFieldsSkipped() {
            return fieldsSkipped;
        }

        public int getVectorGraphsPreserved() {
            return vectorGraphsPreserved;
        }
    }
}

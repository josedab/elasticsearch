/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.shardsizing;

import org.elasticsearch.action.ActionRequest;
import org.elasticsearch.action.ActionRequestValidationException;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.unit.ByteSizeValue;

import java.io.IOException;

/**
 * Request to get shard sizing recommendations.
 */
public class ShardSizingRecommendationRequest extends ActionRequest {

    private long expectedDataSizeBytes;
    private long writeRateDocsPerSec;
    private long searchRateQPS;
    private WorkloadType workloadType;
    private int retentionDays;

    public ShardSizingRecommendationRequest() {
        this.expectedDataSizeBytes = 0;
        this.writeRateDocsPerSec = 0;
        this.searchRateQPS = 0;
        this.workloadType = WorkloadType.GENERAL;
        this.retentionDays = 0;
    }

    public ShardSizingRecommendationRequest(StreamInput in) throws IOException {
        super(in);
        this.expectedDataSizeBytes = in.readVLong();
        this.writeRateDocsPerSec = in.readVLong();
        this.searchRateQPS = in.readVLong();
        this.workloadType = WorkloadType.readFrom(in);
        this.retentionDays = in.readVInt();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        super.writeTo(out);
        out.writeVLong(expectedDataSizeBytes);
        out.writeVLong(writeRateDocsPerSec);
        out.writeVLong(searchRateQPS);
        workloadType.writeTo(out);
        out.writeVInt(retentionDays);
    }

    @Override
    public ActionRequestValidationException validate() {
        ActionRequestValidationException validationException = null;

        if (expectedDataSizeBytes < 0) {
            validationException = addValidationError("expected_data_size cannot be negative", validationException);
        }
        if (writeRateDocsPerSec < 0) {
            validationException = addValidationError("write_rate cannot be negative", validationException);
        }
        if (searchRateQPS < 0) {
            validationException = addValidationError("search_rate cannot be negative", validationException);
        }
        if (retentionDays < 0) {
            validationException = addValidationError("retention_days cannot be negative", validationException);
        }

        return validationException;
    }

    public long getExpectedDataSizeBytes() {
        return expectedDataSizeBytes;
    }

    public void setExpectedDataSizeBytes(long expectedDataSizeBytes) {
        this.expectedDataSizeBytes = expectedDataSizeBytes;
    }

    public void setExpectedDataSize(ByteSizeValue size) {
        this.expectedDataSizeBytes = size.getBytes();
    }

    public long getWriteRateDocsPerSec() {
        return writeRateDocsPerSec;
    }

    public void setWriteRateDocsPerSec(long writeRateDocsPerSec) {
        this.writeRateDocsPerSec = writeRateDocsPerSec;
    }

    public long getSearchRateQPS() {
        return searchRateQPS;
    }

    public void setSearchRateQPS(long searchRateQPS) {
        this.searchRateQPS = searchRateQPS;
    }

    public WorkloadType getWorkloadType() {
        return workloadType;
    }

    public void setWorkloadType(WorkloadType workloadType) {
        this.workloadType = workloadType;
    }

    public int getRetentionDays() {
        return retentionDays;
    }

    public void setRetentionDays(int retentionDays) {
        this.retentionDays = retentionDays;
    }
}

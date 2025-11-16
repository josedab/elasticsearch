/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.metrics;

import org.elasticsearch.autotuning.workload.WorkloadProfile;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;

import java.io.IOException;
import java.time.Instant;

/**
 * Represents metrics collected for an Elasticsearch index.
 * These metrics are used by the auto-tuning framework to make
 * optimization decisions.
 */
public class IndexMetrics implements Writeable {
    private final String indexName;
    private final Instant timestamp;
    private final long indexingRateDocsPerSec;
    private final long searchRateQPS;
    private final double avgSearchLatencyMs;
    private final double p99SearchLatencyMs;
    private final long expectedDataSizeBytes;
    private final long currentDataSizeBytes;
    private final float aggregationRatio;
    private final boolean hasVectorFields;
    private final boolean isTimeSeries;
    private final boolean isCriticalIndex;
    private final WorkloadProfile workloadProfile;
    private final int currentShardCount;
    private final int currentReplicaCount;
    private final long segmentCount;
    private final double heapUsedPercent;

    public IndexMetrics(
        String indexName,
        Instant timestamp,
        long indexingRateDocsPerSec,
        long searchRateQPS,
        double avgSearchLatencyMs,
        double p99SearchLatencyMs,
        long expectedDataSizeBytes,
        long currentDataSizeBytes,
        float aggregationRatio,
        boolean hasVectorFields,
        boolean isTimeSeries,
        boolean isCriticalIndex,
        WorkloadProfile workloadProfile,
        int currentShardCount,
        int currentReplicaCount,
        long segmentCount,
        double heapUsedPercent
    ) {
        this.indexName = indexName;
        this.timestamp = timestamp;
        this.indexingRateDocsPerSec = indexingRateDocsPerSec;
        this.searchRateQPS = searchRateQPS;
        this.avgSearchLatencyMs = avgSearchLatencyMs;
        this.p99SearchLatencyMs = p99SearchLatencyMs;
        this.expectedDataSizeBytes = expectedDataSizeBytes;
        this.currentDataSizeBytes = currentDataSizeBytes;
        this.aggregationRatio = aggregationRatio;
        this.hasVectorFields = hasVectorFields;
        this.isTimeSeries = isTimeSeries;
        this.isCriticalIndex = isCriticalIndex;
        this.workloadProfile = workloadProfile;
        this.currentShardCount = currentShardCount;
        this.currentReplicaCount = currentReplicaCount;
        this.segmentCount = segmentCount;
        this.heapUsedPercent = heapUsedPercent;
    }

    public IndexMetrics(StreamInput in) throws IOException {
        this.indexName = in.readString();
        this.timestamp = in.readInstant();
        this.indexingRateDocsPerSec = in.readVLong();
        this.searchRateQPS = in.readVLong();
        this.avgSearchLatencyMs = in.readDouble();
        this.p99SearchLatencyMs = in.readDouble();
        this.expectedDataSizeBytes = in.readVLong();
        this.currentDataSizeBytes = in.readVLong();
        this.aggregationRatio = in.readFloat();
        this.hasVectorFields = in.readBoolean();
        this.isTimeSeries = in.readBoolean();
        this.isCriticalIndex = in.readBoolean();
        this.workloadProfile = WorkloadProfile.readFrom(in);
        this.currentShardCount = in.readVInt();
        this.currentReplicaCount = in.readVInt();
        this.segmentCount = in.readVLong();
        this.heapUsedPercent = in.readDouble();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(indexName);
        out.writeInstant(timestamp);
        out.writeVLong(indexingRateDocsPerSec);
        out.writeVLong(searchRateQPS);
        out.writeDouble(avgSearchLatencyMs);
        out.writeDouble(p99SearchLatencyMs);
        out.writeVLong(expectedDataSizeBytes);
        out.writeVLong(currentDataSizeBytes);
        out.writeFloat(aggregationRatio);
        out.writeBoolean(hasVectorFields);
        out.writeBoolean(isTimeSeries);
        out.writeBoolean(isCriticalIndex);
        workloadProfile.writeTo(out);
        out.writeVInt(currentShardCount);
        out.writeVInt(currentReplicaCount);
        out.writeVLong(segmentCount);
        out.writeDouble(heapUsedPercent);
    }

    // Getters
    public String getIndexName() {
        return indexName;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public long getIndexingRateDocsPerSec() {
        return indexingRateDocsPerSec;
    }

    public long getSearchRateQPS() {
        return searchRateQPS;
    }

    public double getAvgSearchLatencyMs() {
        return avgSearchLatencyMs;
    }

    public double getP99SearchLatencyMs() {
        return p99SearchLatencyMs;
    }

    public long getExpectedDataSizeBytes() {
        return expectedDataSizeBytes;
    }

    public long getCurrentDataSizeBytes() {
        return currentDataSizeBytes;
    }

    public float getAggregationRatio() {
        return aggregationRatio;
    }

    public boolean hasVectorFields() {
        return hasVectorFields;
    }

    public boolean isTimeSeries() {
        return isTimeSeries;
    }

    public boolean isCriticalIndex() {
        return isCriticalIndex;
    }

    public WorkloadProfile getWorkloadProfile() {
        return workloadProfile;
    }

    public int getCurrentShardCount() {
        return currentShardCount;
    }

    public int getCurrentReplicaCount() {
        return currentReplicaCount;
    }

    public long getSegmentCount() {
        return segmentCount;
    }

    public double getHeapUsedPercent() {
        return heapUsedPercent;
    }
}

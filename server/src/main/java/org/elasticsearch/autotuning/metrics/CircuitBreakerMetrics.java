/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.metrics;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;

import java.io.IOException;
import java.time.Instant;

/**
 * Represents metrics for circuit breakers.
 * Used to auto-tune circuit breaker limits based on actual usage patterns.
 */
public class CircuitBreakerMetrics implements Writeable {
    private final String nodeId;
    private final Instant timestamp;
    private final long requestBreakerPeakBytes;
    private final long fieldDataBreakerPeakBytes;
    private final long totalHeapBytes;
    private final int tripCount;
    private final long sampleCount;

    public CircuitBreakerMetrics(
        String nodeId,
        Instant timestamp,
        long requestBreakerPeakBytes,
        long fieldDataBreakerPeakBytes,
        long totalHeapBytes,
        int tripCount,
        long sampleCount
    ) {
        this.nodeId = nodeId;
        this.timestamp = timestamp;
        this.requestBreakerPeakBytes = requestBreakerPeakBytes;
        this.fieldDataBreakerPeakBytes = fieldDataBreakerPeakBytes;
        this.totalHeapBytes = totalHeapBytes;
        this.tripCount = tripCount;
        this.sampleCount = sampleCount;
    }

    public CircuitBreakerMetrics(StreamInput in) throws IOException {
        this.nodeId = in.readString();
        this.timestamp = in.readInstant();
        this.requestBreakerPeakBytes = in.readVLong();
        this.fieldDataBreakerPeakBytes = in.readVLong();
        this.totalHeapBytes = in.readVLong();
        this.tripCount = in.readVInt();
        this.sampleCount = in.readVLong();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(nodeId);
        out.writeInstant(timestamp);
        out.writeVLong(requestBreakerPeakBytes);
        out.writeVLong(fieldDataBreakerPeakBytes);
        out.writeVLong(totalHeapBytes);
        out.writeVInt(tripCount);
        out.writeVLong(sampleCount);
    }

    // Getters
    public String getNodeId() {
        return nodeId;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public long getRequestBreakerPeakBytes() {
        return requestBreakerPeakBytes;
    }

    public long getFieldDataBreakerPeakBytes() {
        return fieldDataBreakerPeakBytes;
    }

    public long getTotalHeapBytes() {
        return totalHeapBytes;
    }

    public int getTripCount() {
        return tripCount;
    }

    public long getSampleCount() {
        return sampleCount;
    }
}

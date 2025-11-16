/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;

import java.io.IOException;
import java.time.Instant;
import java.util.Objects;

/**
 * Represents a single resource consumption record for cost tracking.
 * Records CPU, memory, network, and storage usage for a specific operation.
 */
public class ConsumptionRecord implements Writeable {

    private final String costCenter;
    private final String index;
    private final String operation;
    private final long timestamp;
    private final long tookMillis;
    private final long cpuMillis;
    private final long memoryBytes;
    private final long networkBytes;
    private final long docsProcessed;

    public ConsumptionRecord(
        String costCenter,
        String index,
        String operation,
        long tookMillis,
        long cpuMillis,
        long memoryBytes,
        long networkBytes,
        long docsProcessed
    ) {
        this.costCenter = costCenter;
        this.index = index;
        this.operation = operation;
        this.timestamp = System.currentTimeMillis();
        this.tookMillis = tookMillis;
        this.cpuMillis = cpuMillis;
        this.memoryBytes = memoryBytes;
        this.networkBytes = networkBytes;
        this.docsProcessed = docsProcessed;
    }

    public ConsumptionRecord(StreamInput in) throws IOException {
        this.costCenter = in.readOptionalString();
        this.index = in.readString();
        this.operation = in.readString();
        this.timestamp = in.readLong();
        this.tookMillis = in.readLong();
        this.cpuMillis = in.readLong();
        this.memoryBytes = in.readLong();
        this.networkBytes = in.readLong();
        this.docsProcessed = in.readLong();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeOptionalString(costCenter);
        out.writeString(index);
        out.writeString(operation);
        out.writeLong(timestamp);
        out.writeLong(tookMillis);
        out.writeLong(cpuMillis);
        out.writeLong(memoryBytes);
        out.writeLong(networkBytes);
        out.writeLong(docsProcessed);
    }

    public String getCostCenter() {
        return costCenter;
    }

    public String getIndex() {
        return index;
    }

    public String getOperation() {
        return operation;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public Instant getTimestampInstant() {
        return Instant.ofEpochMilli(timestamp);
    }

    public long getTookMillis() {
        return tookMillis;
    }

    public long getCpuMillis() {
        return cpuMillis;
    }

    public long getMemoryBytes() {
        return memoryBytes;
    }

    public long getNetworkBytes() {
        return networkBytes;
    }

    public long getDocsProcessed() {
        return docsProcessed;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ConsumptionRecord that = (ConsumptionRecord) o;
        return timestamp == that.timestamp &&
               tookMillis == that.tookMillis &&
               cpuMillis == that.cpuMillis &&
               memoryBytes == that.memoryBytes &&
               networkBytes == that.networkBytes &&
               docsProcessed == that.docsProcessed &&
               Objects.equals(costCenter, that.costCenter) &&
               Objects.equals(index, that.index) &&
               Objects.equals(operation, that.operation);
    }

    @Override
    public int hashCode() {
        return Objects.hash(costCenter, index, operation, timestamp, tookMillis, cpuMillis, memoryBytes, networkBytes, docsProcessed);
    }

    @Override
    public String toString() {
        return "ConsumptionRecord{" +
            "costCenter='" + costCenter + '\'' +
            ", index='" + index + '\'' +
            ", operation='" + operation + '\'' +
            ", timestamp=" + timestamp +
            ", tookMillis=" + tookMillis +
            ", cpuMillis=" + cpuMillis +
            ", memoryBytes=" + memoryBytes +
            ", networkBytes=" + networkBytes +
            ", docsProcessed=" + docsProcessed +
            '}';
    }
}

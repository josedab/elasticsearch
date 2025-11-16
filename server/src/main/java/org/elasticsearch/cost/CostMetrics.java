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
import java.util.Objects;

/**
 * Aggregated cost metrics for an index or cost center.
 * Contains both resource consumption metrics and calculated costs.
 */
public class CostMetrics implements Writeable {

    private final String identifier;
    private final long queryCount;
    private final long indexCount;
    private final long totalCpuMillis;
    private final long totalMemoryBytes;
    private final long totalNetworkBytes;
    private final long storageBytes;
    private final long docsProcessed;

    public CostMetrics(
        String identifier,
        long queryCount,
        long indexCount,
        long totalCpuMillis,
        long totalMemoryBytes,
        long totalNetworkBytes,
        long storageBytes,
        long docsProcessed
    ) {
        this.identifier = identifier;
        this.queryCount = queryCount;
        this.indexCount = indexCount;
        this.totalCpuMillis = totalCpuMillis;
        this.totalMemoryBytes = totalMemoryBytes;
        this.totalNetworkBytes = totalNetworkBytes;
        this.storageBytes = storageBytes;
        this.docsProcessed = docsProcessed;
    }

    public CostMetrics(StreamInput in) throws IOException {
        this.identifier = in.readString();
        this.queryCount = in.readLong();
        this.indexCount = in.readLong();
        this.totalCpuMillis = in.readLong();
        this.totalMemoryBytes = in.readLong();
        this.totalNetworkBytes = in.readLong();
        this.storageBytes = in.readLong();
        this.docsProcessed = in.readLong();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(identifier);
        out.writeLong(queryCount);
        out.writeLong(indexCount);
        out.writeLong(totalCpuMillis);
        out.writeLong(totalMemoryBytes);
        out.writeLong(totalNetworkBytes);
        out.writeLong(storageBytes);
        out.writeLong(docsProcessed);
    }

    public String getIdentifier() {
        return identifier;
    }

    public long getQueryCount() {
        return queryCount;
    }

    public long getIndexCount() {
        return indexCount;
    }

    public long getTotalCpuMillis() {
        return totalCpuMillis;
    }

    public long getTotalMemoryBytes() {
        return totalMemoryBytes;
    }

    public long getTotalNetworkBytes() {
        return totalNetworkBytes;
    }

    public long getStorageBytes() {
        return storageBytes;
    }

    public long getDocsProcessed() {
        return docsProcessed;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CostMetrics that = (CostMetrics) o;
        return queryCount == that.queryCount &&
               indexCount == that.indexCount &&
               totalCpuMillis == that.totalCpuMillis &&
               totalMemoryBytes == that.totalMemoryBytes &&
               totalNetworkBytes == that.totalNetworkBytes &&
               storageBytes == that.storageBytes &&
               docsProcessed == that.docsProcessed &&
               Objects.equals(identifier, that.identifier);
    }

    @Override
    public int hashCode() {
        return Objects.hash(identifier, queryCount, indexCount, totalCpuMillis, totalMemoryBytes, totalNetworkBytes, storageBytes, docsProcessed);
    }

    @Override
    public String toString() {
        return "CostMetrics{" +
            "identifier='" + identifier + '\'' +
            ", queryCount=" + queryCount +
            ", indexCount=" + indexCount +
            ", totalCpuMillis=" + totalCpuMillis +
            ", totalMemoryBytes=" + totalMemoryBytes +
            ", totalNetworkBytes=" + totalNetworkBytes +
            ", storageBytes=" + storageBytes +
            ", docsProcessed=" + docsProcessed +
            '}';
    }
}

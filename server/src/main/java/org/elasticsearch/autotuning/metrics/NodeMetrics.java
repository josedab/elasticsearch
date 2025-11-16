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
 * Represents metrics collected for an Elasticsearch node.
 * Used for node-level auto-tuning decisions such as heap sizing.
 */
public class NodeMetrics implements Writeable {
    private final String nodeId;
    private final Instant timestamp;
    private final long indexCount;
    private final long totalShards;
    private final long shardsOnNode;
    private final long queryRate;
    private final boolean isMasterNode;
    private final boolean isDataNode;
    private final long currentHeapBytes;
    private final long maxHeapBytes;
    private final double heapUsedPercent;
    private final long totalMemoryBytes;

    public NodeMetrics(
        String nodeId,
        Instant timestamp,
        long indexCount,
        long totalShards,
        long shardsOnNode,
        long queryRate,
        boolean isMasterNode,
        boolean isDataNode,
        long currentHeapBytes,
        long maxHeapBytes,
        double heapUsedPercent,
        long totalMemoryBytes
    ) {
        this.nodeId = nodeId;
        this.timestamp = timestamp;
        this.indexCount = indexCount;
        this.totalShards = totalShards;
        this.shardsOnNode = shardsOnNode;
        this.queryRate = queryRate;
        this.isMasterNode = isMasterNode;
        this.isDataNode = isDataNode;
        this.currentHeapBytes = currentHeapBytes;
        this.maxHeapBytes = maxHeapBytes;
        this.heapUsedPercent = heapUsedPercent;
        this.totalMemoryBytes = totalMemoryBytes;
    }

    public NodeMetrics(StreamInput in) throws IOException {
        this.nodeId = in.readString();
        this.timestamp = in.readInstant();
        this.indexCount = in.readVLong();
        this.totalShards = in.readVLong();
        this.shardsOnNode = in.readVLong();
        this.queryRate = in.readVLong();
        this.isMasterNode = in.readBoolean();
        this.isDataNode = in.readBoolean();
        this.currentHeapBytes = in.readVLong();
        this.maxHeapBytes = in.readVLong();
        this.heapUsedPercent = in.readDouble();
        this.totalMemoryBytes = in.readVLong();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(nodeId);
        out.writeInstant(timestamp);
        out.writeVLong(indexCount);
        out.writeVLong(totalShards);
        out.writeVLong(shardsOnNode);
        out.writeVLong(queryRate);
        out.writeBoolean(isMasterNode);
        out.writeBoolean(isDataNode);
        out.writeVLong(currentHeapBytes);
        out.writeVLong(maxHeapBytes);
        out.writeDouble(heapUsedPercent);
        out.writeVLong(totalMemoryBytes);
    }

    // Getters
    public String getNodeId() {
        return nodeId;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public long getIndexCount() {
        return indexCount;
    }

    public long getTotalShards() {
        return totalShards;
    }

    public long getShardsOnNode() {
        return shardsOnNode;
    }

    public long getQueryRate() {
        return queryRate;
    }

    public boolean isMasterNode() {
        return isMasterNode;
    }

    public boolean isDataNode() {
        return isDataNode;
    }

    public long getCurrentHeapBytes() {
        return currentHeapBytes;
    }

    public long getMaxHeapBytes() {
        return maxHeapBytes;
    }

    public double getHeapUsedPercent() {
        return heapUsedPercent;
    }

    public long getTotalMemoryBytes() {
        return totalMemoryBytes;
    }
}

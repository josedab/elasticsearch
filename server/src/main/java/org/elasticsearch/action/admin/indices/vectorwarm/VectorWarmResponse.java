/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.vectorwarm;

import org.elasticsearch.action.support.broadcast.BroadcastResponse;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.core.Tuple;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.util.List;

/**
 * Response for warming HNSW vector graphs.
 */
public class VectorWarmResponse extends BroadcastResponse {

    private final int totalGraphsWarmed;
    private final long totalBytesWarmed;

    public VectorWarmResponse(StreamInput in) throws IOException {
        super(in);
        totalGraphsWarmed = in.readVInt();
        totalBytesWarmed = in.readVLong();
    }

    public VectorWarmResponse(
        int totalShards,
        int successfulShards,
        int failedShards,
        List<? extends DefaultShardOperationFailedException> shardFailures,
        int totalGraphsWarmed,
        long totalBytesWarmed
    ) {
        super(totalShards, successfulShards, failedShards, shardFailures);
        this.totalGraphsWarmed = totalGraphsWarmed;
        this.totalBytesWarmed = totalBytesWarmed;
    }

    public int getTotalGraphsWarmed() {
        return totalGraphsWarmed;
    }

    public long getTotalBytesWarmed() {
        return totalBytesWarmed;
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        super.writeTo(out);
        out.writeVInt(totalGraphsWarmed);
        out.writeVLong(totalBytesWarmed);
    }

    @Override
    protected void addCustomXContentFields(XContentBuilder builder, Params params) throws IOException {
        builder.startObject("warming");
        builder.field("total_graphs_warmed", totalGraphsWarmed);
        builder.field("total_bytes_warmed", totalBytesWarmed);
        builder.endObject();
    }
}

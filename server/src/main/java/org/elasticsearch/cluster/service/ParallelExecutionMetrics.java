/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.service;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;

/**
 * Metrics for parallel master service execution.
 * These metrics help monitor the performance and effectiveness of parallel execution.
 */
public class ParallelExecutionMetrics implements Writeable, ToXContentObject {

    private final boolean enabled;
    private final int threads;
    private final long totalTaskGroups;
    private final long parallelGroupsExecuted;
    private final long serializedGroupsExecuted;
    private final double averageParallelism;
    private final long conflictsDetected;
    private final long rollbacks;

    public ParallelExecutionMetrics(
        boolean enabled,
        int threads,
        long totalTaskGroups,
        long parallelGroupsExecuted,
        long serializedGroupsExecuted,
        double averageParallelism,
        long conflictsDetected,
        long rollbacks
    ) {
        this.enabled = enabled;
        this.threads = threads;
        this.totalTaskGroups = totalTaskGroups;
        this.parallelGroupsExecuted = parallelGroupsExecuted;
        this.serializedGroupsExecuted = serializedGroupsExecuted;
        this.averageParallelism = averageParallelism;
        this.conflictsDetected = conflictsDetected;
        this.rollbacks = rollbacks;
    }

    public ParallelExecutionMetrics(StreamInput in) throws IOException {
        this.enabled = in.readBoolean();
        this.threads = in.readVInt();
        this.totalTaskGroups = in.readVLong();
        this.parallelGroupsExecuted = in.readVLong();
        this.serializedGroupsExecuted = in.readVLong();
        this.averageParallelism = in.readDouble();
        this.conflictsDetected = in.readVLong();
        this.rollbacks = in.readVLong();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeBoolean(enabled);
        out.writeVInt(threads);
        out.writeVLong(totalTaskGroups);
        out.writeVLong(parallelGroupsExecuted);
        out.writeVLong(serializedGroupsExecuted);
        out.writeDouble(averageParallelism);
        out.writeVLong(conflictsDetected);
        out.writeVLong(rollbacks);
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject("parallel_execution");
        builder.field("enabled", enabled);
        builder.field("threads", threads);

        builder.startObject("statistics");
        builder.field("total_task_groups", totalTaskGroups);
        builder.field("parallel_groups_executed", parallelGroupsExecuted);
        builder.field("serialized_groups_executed", serializedGroupsExecuted);
        builder.field("avg_parallelism", String.format("%.2f", averageParallelism));
        builder.field("conflicts_detected", conflictsDetected);
        builder.field("rollbacks", rollbacks);
        builder.endObject();

        if (totalTaskGroups > 0) {
            builder.startObject("performance");
            double parallelPercentage = (parallelGroupsExecuted * 100.0) / totalTaskGroups;
            builder.field("parallel_execution_percentage", String.format("%.1f%%", parallelPercentage));

            if (serializedGroupsExecuted > 0 && parallelGroupsExecuted > 0) {
                double improvement = averageParallelism;
                builder.field("estimated_throughput_improvement", String.format("%.1fx", improvement));
            }
            builder.endObject();
        }

        builder.endObject();
        return builder;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getThreads() {
        return threads;
    }

    public long getTotalTaskGroups() {
        return totalTaskGroups;
    }

    public long getParallelGroupsExecuted() {
        return parallelGroupsExecuted;
    }

    public long getSerializedGroupsExecuted() {
        return serializedGroupsExecuted;
    }

    public double getAverageParallelism() {
        return averageParallelism;
    }

    public long getConflictsDetected() {
        return conflictsDetected;
    }

    public long getRollbacks() {
        return rollbacks;
    }
}

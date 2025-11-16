/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.applier;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;

import java.io.IOException;
import java.time.Instant;

/**
 * Captures a snapshot of key metrics at a point in time.
 * Used to compare performance before and after configuration changes.
 */
public class MetricsSnapshot implements Writeable {
    private final Instant timestamp;
    private final double avgSearchLatencyMs;
    private final double p99SearchLatencyMs;
    private final long indexingRateDocsPerSec;
    private final double cpuUsagePercent;
    private final double heapUsedPercent;
    private final long errorCount;

    public MetricsSnapshot(
        Instant timestamp,
        double avgSearchLatencyMs,
        double p99SearchLatencyMs,
        long indexingRateDocsPerSec,
        double cpuUsagePercent,
        double heapUsedPercent,
        long errorCount
    ) {
        this.timestamp = timestamp;
        this.avgSearchLatencyMs = avgSearchLatencyMs;
        this.p99SearchLatencyMs = p99SearchLatencyMs;
        this.indexingRateDocsPerSec = indexingRateDocsPerSec;
        this.cpuUsagePercent = cpuUsagePercent;
        this.heapUsedPercent = heapUsedPercent;
        this.errorCount = errorCount;
    }

    public MetricsSnapshot(StreamInput in) throws IOException {
        this.timestamp = in.readInstant();
        this.avgSearchLatencyMs = in.readDouble();
        this.p99SearchLatencyMs = in.readDouble();
        this.indexingRateDocsPerSec = in.readVLong();
        this.cpuUsagePercent = in.readDouble();
        this.heapUsedPercent = in.readDouble();
        this.errorCount = in.readVLong();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeInstant(timestamp);
        out.writeDouble(avgSearchLatencyMs);
        out.writeDouble(p99SearchLatencyMs);
        out.writeVLong(indexingRateDocsPerSec);
        out.writeDouble(cpuUsagePercent);
        out.writeDouble(heapUsedPercent);
        out.writeVLong(errorCount);
    }

    /**
     * Compares this snapshot with another to determine if it represents better performance.
     *
     * @param other the snapshot to compare against
     * @return true if this snapshot shows better performance
     */
    public boolean isBetterThan(MetricsSnapshot other) {
        if (other == null) {
            return false;
        }

        int improvements = 0;
        int regressions = 0;

        // Compare search latency (lower is better)
        if (this.p99SearchLatencyMs < other.p99SearchLatencyMs * 0.9) { // 10% improvement
            improvements++;
        } else if (this.p99SearchLatencyMs > other.p99SearchLatencyMs * 1.5) { // 50% regression
            regressions++;
        }

        // Compare indexing rate (higher is better)
        if (this.indexingRateDocsPerSec > other.indexingRateDocsPerSec * 1.1) { // 10% improvement
            improvements++;
        } else if (this.indexingRateDocsPerSec < other.indexingRateDocsPerSec * 0.8) { // 20% regression
            regressions++;
        }

        // Compare CPU usage (lower is better)
        if (this.cpuUsagePercent < other.cpuUsagePercent * 0.9) { // 10% improvement
            improvements++;
        } else if (this.cpuUsagePercent > other.cpuUsagePercent * 1.2) { // 20% regression
            regressions++;
        }

        // Compare heap usage (lower is better)
        if (this.heapUsedPercent < other.heapUsedPercent * 0.9) { // 10% improvement
            improvements++;
        } else if (this.heapUsedPercent > other.heapUsedPercent * 1.2) { // 20% regression
            regressions++;
        }

        // Compare error count (lower is better)
        if (this.errorCount < other.errorCount) {
            improvements++;
        } else if (this.errorCount > other.errorCount * 1.5) { // 50% increase in errors
            regressions += 2; // Weight errors heavily
        }

        // Overall better if more improvements than regressions
        return improvements > regressions;
    }

    // Getters
    public Instant getTimestamp() {
        return timestamp;
    }

    public double getAvgSearchLatencyMs() {
        return avgSearchLatencyMs;
    }

    public double getP99SearchLatencyMs() {
        return p99SearchLatencyMs;
    }

    public long getIndexingRateDocsPerSec() {
        return indexingRateDocsPerSec;
    }

    public double getCpuUsagePercent() {
        return cpuUsagePercent;
    }

    public double getHeapUsedPercent() {
        return heapUsedPercent;
    }

    public long getErrorCount() {
        return errorCount;
    }
}

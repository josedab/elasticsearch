/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.workload;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;

import java.io.IOException;

/**
 * Enum representing different workload profiles for Elasticsearch indices.
 * Each profile represents a distinct usage pattern that requires different
 * optimization strategies.
 */
public enum WorkloadProfile implements Writeable {
    /**
     * High write rate, time-series data, rare searches.
     * Typical use case: application logs, metrics, events
     */
    LOGS,

    /**
     * Balanced read/write, text search heavy.
     * Typical use case: e-commerce product search, content search
     */
    SEARCH,

    /**
     * Read-heavy, complex aggregations.
     * Typical use case: analytics dashboards, business intelligence
     */
    ANALYTICS,

    /**
     * Vector k-NN queries, moderate write rate.
     * Typical use case: semantic search, recommendation systems
     */
    VECTOR_SEARCH,

    /**
     * No clear pattern detected.
     * Default profile when workload characteristics are unclear
     */
    MIXED;

    public static WorkloadProfile readFrom(StreamInput in) throws IOException {
        return in.readEnum(WorkloadProfile.class);
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeEnum(this);
    }

    /**
     * Get a human-readable description of this workload profile
     */
    public String getDescription() {
        return switch (this) {
            case LOGS -> "High write rate, time-series data, optimized for ingestion throughput";
            case SEARCH -> "Balanced read/write, optimized for text search and retrieval";
            case ANALYTICS -> "Read-heavy, optimized for complex aggregations and analytics";
            case VECTOR_SEARCH -> "Vector similarity search, optimized for k-NN queries";
            case MIXED -> "Mixed workload with no clear pattern";
        };
    }
}

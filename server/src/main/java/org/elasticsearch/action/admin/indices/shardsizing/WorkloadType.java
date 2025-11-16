/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.shardsizing;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;

import java.io.IOException;
import java.util.Locale;

/**
 * Represents the type of workload an index will handle.
 * Different workload types may have different optimal shard sizing characteristics.
 */
public enum WorkloadType implements Writeable {
    /**
     * General purpose workload with mixed read/write operations
     */
    GENERAL,

    /**
     * Time-series log data with high write throughput
     */
    LOGS,

    /**
     * Time-series metrics data with very high write throughput
     */
    METRICS,

    /**
     * Search-optimized workload with low write rate
     */
    SEARCH,

    /**
     * Analytics workload with batch processing
     */
    ANALYTICS;

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(name());
    }

    public static WorkloadType readFrom(StreamInput in) throws IOException {
        return valueOf(in.readString());
    }

    public static WorkloadType fromString(String value) {
        if (value == null) {
            return GENERAL;
        }
        try {
            return valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return GENERAL;
        }
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}

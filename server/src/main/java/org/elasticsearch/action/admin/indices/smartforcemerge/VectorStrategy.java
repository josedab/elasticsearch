/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.smartforcemerge;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;

import java.io.IOException;
import java.util.Locale;

/**
 * Strategy for handling vector fields during smart force merge operations.
 */
public enum VectorStrategy implements Writeable {
    /**
     * Skip vector fields during merge. Text fields will be merged, but HNSW graphs
     * will be preserved in their original segments. This is the safest and fastest option.
     */
    SKIP,

    /**
     * Rebuild HNSW graphs during merge. This is expensive and can take hours for large
     * vector indices. Use with caution and only when absolutely necessary.
     */
    REBUILD,

    /**
     * Incrementally merge HNSW graphs by reusing existing graph structures.
     * This is a future optimization not yet implemented.
     */
    INCREMENTAL;

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeEnum(this);
    }

    public static VectorStrategy readFrom(StreamInput in) throws IOException {
        return in.readEnum(VectorStrategy.class);
    }

    public static VectorStrategy fromString(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}

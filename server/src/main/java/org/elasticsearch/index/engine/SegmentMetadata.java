/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.engine;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Metadata for a segment that tracks block references and dependencies.
 * This enables incremental merging by allowing segments to reference
 * unchanged blocks from source segments.
 */
public class SegmentMetadata implements Writeable, ToXContentObject {
    private final List<SegmentBlockReference> blocks;
    private final Set<String> dependencies;
    private final int referenceDepth;

    public SegmentMetadata(List<SegmentBlockReference> blocks, Set<String> dependencies, int referenceDepth) {
        this.blocks = Objects.requireNonNull(blocks, "blocks must not be null");
        this.dependencies = Objects.requireNonNull(dependencies, "dependencies must not be null");
        if (referenceDepth < 0) {
            throw new IllegalArgumentException("referenceDepth must be non-negative, got: " + referenceDepth);
        }
        this.referenceDepth = referenceDepth;
    }

    public SegmentMetadata(StreamInput in) throws IOException {
        this.blocks = in.readCollectionAsImmutableList(SegmentBlockReference::new);
        this.dependencies = in.readCollectionAsImmutableSet(StreamInput::readString);
        this.referenceDepth = in.readVInt();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeCollection(blocks);
        out.writeStringCollection(dependencies);
        out.writeVInt(referenceDepth);
    }

    public List<SegmentBlockReference> getBlocks() {
        return Collections.unmodifiableList(blocks);
    }

    public Set<String> getDependencies() {
        return Collections.unmodifiableSet(dependencies);
    }

    public int getReferenceDepth() {
        return referenceDepth;
    }

    /**
     * Calculates the total size of all blocks in bytes.
     */
    public long getTotalSize() {
        return blocks.stream().mapToLong(SegmentBlockReference::getLength).sum();
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject();
        builder.startArray("blocks");
        for (SegmentBlockReference block : blocks) {
            block.toXContent(builder, params);
        }
        builder.endArray();
        builder.field("dependencies", dependencies);
        builder.field("reference_depth", referenceDepth);
        builder.endObject();
        return builder;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SegmentMetadata that = (SegmentMetadata) o;
        return referenceDepth == that.referenceDepth && blocks.equals(that.blocks) && dependencies.equals(that.dependencies);
    }

    @Override
    public int hashCode() {
        return Objects.hash(blocks, dependencies, referenceDepth);
    }

    @Override
    public String toString() {
        return "SegmentMetadata{"
            + "blocks="
            + blocks.size()
            + ", dependencies="
            + dependencies
            + ", referenceDepth="
            + referenceDepth
            + '}';
    }
}

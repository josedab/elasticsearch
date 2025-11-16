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
import java.util.Objects;

/**
 * Represents a reference to a block of data in a source segment.
 * This allows merged segments to reuse unchanged blocks from source segments
 * instead of rewriting all data, reducing I/O amplification.
 */
public class SegmentBlockReference implements Writeable, ToXContentObject {
    private final String sourceSegment;
    private final long offset;
    private final long length;

    public SegmentBlockReference(String sourceSegment, long offset, long length) {
        this.sourceSegment = Objects.requireNonNull(sourceSegment, "sourceSegment must not be null");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be non-negative, got: " + offset);
        }
        if (length <= 0) {
            throw new IllegalArgumentException("length must be positive, got: " + length);
        }
        this.offset = offset;
        this.length = length;
    }

    public SegmentBlockReference(StreamInput in) throws IOException {
        this.sourceSegment = in.readString();
        this.offset = in.readVLong();
        this.length = in.readVLong();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(sourceSegment);
        out.writeVLong(offset);
        out.writeVLong(length);
    }

    public String getSourceSegment() {
        return sourceSegment;
    }

    public long getOffset() {
        return offset;
    }

    public long getLength() {
        return length;
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject();
        builder.field("source", sourceSegment);
        builder.field("offset", offset);
        builder.field("length", length);
        builder.endObject();
        return builder;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SegmentBlockReference that = (SegmentBlockReference) o;
        return offset == that.offset && length == that.length && sourceSegment.equals(that.sourceSegment);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sourceSegment, offset, length);
    }

    @Override
    public String toString() {
        return "SegmentBlockReference{" + "source='" + sourceSegment + '\'' + ", offset=" + offset + ", length=" + length + '}';
    }
}

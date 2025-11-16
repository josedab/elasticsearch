/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.engine;

import org.elasticsearch.common.io.stream.BytesStreamOutput;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.test.ESTestCase;

import java.io.IOException;
import java.util.List;
import java.util.Set;

public class SegmentMetadataTests extends ESTestCase {

    public void testConstructor() {
        SegmentBlockReference block1 = new SegmentBlockReference("segment_1", 0, 1024);
        SegmentBlockReference block2 = new SegmentBlockReference("segment_2", 1024, 2048);
        List<SegmentBlockReference> blocks = List.of(block1, block2);
        Set<String> dependencies = Set.of("segment_1", "segment_2");

        SegmentMetadata metadata = new SegmentMetadata(blocks, dependencies, 2);

        assertEquals(2, metadata.getBlocks().size());
        assertEquals(2, metadata.getDependencies().size());
        assertEquals(2, metadata.getReferenceDepth());
        assertEquals(3072, metadata.getTotalSize());
    }

    public void testConstructorValidation() {
        SegmentBlockReference block = new SegmentBlockReference("segment_1", 0, 100);
        List<SegmentBlockReference> blocks = List.of(block);
        Set<String> dependencies = Set.of("segment_1");

        // Test null blocks
        expectThrows(NullPointerException.class, () -> new SegmentMetadata(null, dependencies, 0));

        // Test null dependencies
        expectThrows(NullPointerException.class, () -> new SegmentMetadata(blocks, null, 0));

        // Test negative reference depth
        expectThrows(IllegalArgumentException.class, () -> new SegmentMetadata(blocks, dependencies, -1));
    }

    public void testSerialization() throws IOException {
        SegmentBlockReference block1 = new SegmentBlockReference("segment_1", 0, 1024);
        SegmentBlockReference block2 = new SegmentBlockReference("segment_2", 1024, 2048);
        List<SegmentBlockReference> blocks = List.of(block1, block2);
        Set<String> dependencies = Set.of("segment_1", "segment_2");

        SegmentMetadata original = new SegmentMetadata(blocks, dependencies, 3);

        BytesStreamOutput out = new BytesStreamOutput();
        original.writeTo(out);

        StreamInput in = out.bytes().streamInput();
        SegmentMetadata deserialized = new SegmentMetadata(in);

        assertEquals(original.getBlocks().size(), deserialized.getBlocks().size());
        assertEquals(original.getDependencies(), deserialized.getDependencies());
        assertEquals(original.getReferenceDepth(), deserialized.getReferenceDepth());
        assertEquals(original.getTotalSize(), deserialized.getTotalSize());
        assertEquals(original, deserialized);
    }

    public void testGetTotalSize() {
        SegmentBlockReference block1 = new SegmentBlockReference("segment_1", 0, 1000);
        SegmentBlockReference block2 = new SegmentBlockReference("segment_2", 0, 2000);
        SegmentBlockReference block3 = new SegmentBlockReference("segment_3", 0, 3000);

        SegmentMetadata metadata = new SegmentMetadata(List.of(block1, block2, block3), Set.of(), 0);

        assertEquals(6000, metadata.getTotalSize());
    }

    public void testImmutability() {
        SegmentBlockReference block = new SegmentBlockReference("segment_1", 0, 100);
        List<SegmentBlockReference> blocks = List.of(block);
        Set<String> dependencies = Set.of("segment_1");

        SegmentMetadata metadata = new SegmentMetadata(blocks, dependencies, 1);

        // Verify that returned collections are unmodifiable
        expectThrows(UnsupportedOperationException.class, () -> metadata.getBlocks().clear());
        expectThrows(UnsupportedOperationException.class, () -> metadata.getDependencies().clear());
    }
}

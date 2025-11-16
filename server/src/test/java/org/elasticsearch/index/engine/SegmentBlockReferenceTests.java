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

public class SegmentBlockReferenceTests extends ESTestCase {

    public void testConstructor() {
        SegmentBlockReference ref = new SegmentBlockReference("segment_1", 1024, 2048);
        assertEquals("segment_1", ref.getSourceSegment());
        assertEquals(1024, ref.getOffset());
        assertEquals(2048, ref.getLength());
    }

    public void testConstructorValidation() {
        // Test null source segment
        expectThrows(NullPointerException.class, () -> new SegmentBlockReference(null, 0, 100));

        // Test negative offset
        expectThrows(IllegalArgumentException.class, () -> new SegmentBlockReference("segment_1", -1, 100));

        // Test zero length
        expectThrows(IllegalArgumentException.class, () -> new SegmentBlockReference("segment_1", 0, 0));

        // Test negative length
        expectThrows(IllegalArgumentException.class, () -> new SegmentBlockReference("segment_1", 0, -100));
    }

    public void testSerialization() throws IOException {
        SegmentBlockReference original = new SegmentBlockReference("segment_test", 12345, 67890);

        BytesStreamOutput out = new BytesStreamOutput();
        original.writeTo(out);

        StreamInput in = out.bytes().streamInput();
        SegmentBlockReference deserialized = new SegmentBlockReference(in);

        assertEquals(original.getSourceSegment(), deserialized.getSourceSegment());
        assertEquals(original.getOffset(), deserialized.getOffset());
        assertEquals(original.getLength(), deserialized.getLength());
        assertEquals(original, deserialized);
        assertEquals(original.hashCode(), deserialized.hashCode());
    }

    public void testEquals() {
        SegmentBlockReference ref1 = new SegmentBlockReference("segment_1", 100, 200);
        SegmentBlockReference ref2 = new SegmentBlockReference("segment_1", 100, 200);
        SegmentBlockReference ref3 = new SegmentBlockReference("segment_2", 100, 200);
        SegmentBlockReference ref4 = new SegmentBlockReference("segment_1", 200, 200);
        SegmentBlockReference ref5 = new SegmentBlockReference("segment_1", 100, 300);

        assertEquals(ref1, ref2);
        assertNotEquals(ref1, ref3);
        assertNotEquals(ref1, ref4);
        assertNotEquals(ref1, ref5);
        assertNotEquals(ref1, null);
        assertNotEquals(ref1, "not a SegmentBlockReference");
    }

    public void testToString() {
        SegmentBlockReference ref = new SegmentBlockReference("segment_1", 1024, 2048);
        String str = ref.toString();
        assertTrue(str.contains("segment_1"));
        assertTrue(str.contains("1024"));
        assertTrue(str.contains("2048"));
    }
}

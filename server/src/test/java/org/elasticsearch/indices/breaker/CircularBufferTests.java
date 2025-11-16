/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import org.elasticsearch.test.ESTestCase;

import java.util.List;

public class CircularBufferTests extends ESTestCase {

    public void testEmptyBuffer() {
        CircularBuffer<Integer> buffer = new CircularBuffer<>(10);
        assertEquals(0, buffer.size());
        assertEquals(10, buffer.capacity());
        assertTrue(buffer.getAll().isEmpty());
    }

    public void testAddElements() {
        CircularBuffer<Integer> buffer = new CircularBuffer<>(5);
        buffer.add(1);
        buffer.add(2);
        buffer.add(3);

        assertEquals(3, buffer.size());
        List<Integer> elements = buffer.getAll();
        assertEquals(List.of(1, 2, 3), elements);
    }

    public void testOverwriteWhenFull() {
        CircularBuffer<Integer> buffer = new CircularBuffer<>(3);
        buffer.add(1);
        buffer.add(2);
        buffer.add(3);
        buffer.add(4); // Should overwrite 1
        buffer.add(5); // Should overwrite 2

        assertEquals(3, buffer.size());
        List<Integer> elements = buffer.getAll();
        assertEquals(List.of(3, 4, 5), elements);
    }

    public void testClear() {
        CircularBuffer<Integer> buffer = new CircularBuffer<>(5);
        buffer.add(1);
        buffer.add(2);
        buffer.add(3);

        buffer.clear();

        assertEquals(0, buffer.size());
        assertTrue(buffer.getAll().isEmpty());
    }

    public void testCapacityOne() {
        CircularBuffer<String> buffer = new CircularBuffer<>(1);
        buffer.add("first");
        assertEquals(1, buffer.size());
        assertEquals(List.of("first"), buffer.getAll());

        buffer.add("second");
        assertEquals(1, buffer.size());
        assertEquals(List.of("second"), buffer.getAll());
    }

    public void testLargeBuffer() {
        CircularBuffer<Integer> buffer = new CircularBuffer<>(1000);
        for (int i = 0; i < 1500; i++) {
            buffer.add(i);
        }

        assertEquals(1000, buffer.size());
        List<Integer> elements = buffer.getAll();
        assertEquals(1000, elements.size());
        // Should contain elements 500-1499
        assertEquals(500, elements.get(0).intValue());
        assertEquals(1499, elements.get(999).intValue());
    }

    public void testInvalidCapacity() {
        expectThrows(IllegalArgumentException.class, () -> new CircularBuffer<>(0));
        expectThrows(IllegalArgumentException.class, () -> new CircularBuffer<>(-1));
    }

    public void testMultipleCycles() {
        CircularBuffer<Integer> buffer = new CircularBuffer<>(3);

        // First cycle
        buffer.add(1);
        buffer.add(2);
        buffer.add(3);

        // Second cycle
        buffer.add(4);
        buffer.add(5);
        buffer.add(6);

        // Third cycle
        buffer.add(7);
        buffer.add(8);

        assertEquals(3, buffer.size());
        assertEquals(List.of(6, 7, 8), buffer.getAll());
    }
}

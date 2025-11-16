/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import java.util.ArrayList;
import java.util.List;

/**
 * A fixed-size circular buffer that stores historical data points.
 * When the buffer is full, new elements overwrite the oldest ones.
 *
 * @param <T> the type of elements in this buffer
 */
public class CircularBuffer<T> {
    private final Object[] buffer;
    private final int capacity;
    private int head;
    private int size;

    /**
     * Creates a circular buffer with the specified capacity.
     *
     * @param capacity the maximum number of elements the buffer can hold
     */
    public CircularBuffer(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be positive");
        }
        this.capacity = capacity;
        this.buffer = new Object[capacity];
        this.head = 0;
        this.size = 0;
    }

    /**
     * Adds an element to the buffer. If the buffer is full, the oldest element is overwritten.
     *
     * @param element the element to add
     */
    public synchronized void add(T element) {
        buffer[head] = element;
        head = (head + 1) % capacity;
        if (size < capacity) {
            size++;
        }
    }

    /**
     * Returns all elements in the buffer in chronological order (oldest first).
     *
     * @return a list of all elements
     */
    @SuppressWarnings("unchecked")
    public synchronized List<T> getAll() {
        List<T> result = new ArrayList<>(size);
        if (size == 0) {
            return result;
        }

        int start = size < capacity ? 0 : head;
        for (int i = 0; i < size; i++) {
            result.add((T) buffer[(start + i) % capacity]);
        }
        return result;
    }

    /**
     * Returns the number of elements currently in the buffer.
     *
     * @return the size of the buffer
     */
    public synchronized int size() {
        return size;
    }

    /**
     * Returns the maximum capacity of the buffer.
     *
     * @return the capacity
     */
    public int capacity() {
        return capacity;
    }

    /**
     * Clears all elements from the buffer.
     */
    public synchronized void clear() {
        for (int i = 0; i < buffer.length; i++) {
            buffer[i] = null;
        }
        head = 0;
        size = 0;
    }
}

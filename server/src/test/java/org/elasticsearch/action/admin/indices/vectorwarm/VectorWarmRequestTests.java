/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.vectorwarm;

import org.elasticsearch.common.io.stream.BytesStreamOutput;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.test.ESTestCase;

import java.io.IOException;

public class VectorWarmRequestTests extends ESTestCase {

    public void testSerialization() throws IOException {
        VectorWarmRequest request = new VectorWarmRequest("index1", "index2");
        request.fields("field1", "field2");

        BytesStreamOutput out = new BytesStreamOutput();
        request.writeTo(out);

        StreamInput in = out.bytes().streamInput();
        VectorWarmRequest deserialized = new VectorWarmRequest(in);

        assertArrayEquals(new String[] { "index1", "index2" }, deserialized.indices());
        assertArrayEquals(new String[] { "field1", "field2" }, deserialized.fields());
    }

    public void testEmptyFields() throws IOException {
        VectorWarmRequest request = new VectorWarmRequest("index1");
        request.fields();

        BytesStreamOutput out = new BytesStreamOutput();
        request.writeTo(out);

        StreamInput in = out.bytes().streamInput();
        VectorWarmRequest deserialized = new VectorWarmRequest(in);

        assertArrayEquals(new String[] { "index1" }, deserialized.indices());
        assertEquals(0, deserialized.fields().length);
    }

    public void testNullFields() {
        VectorWarmRequest request = new VectorWarmRequest("index1");
        request.fields((String[]) null);

        assertEquals(0, request.fields().length);
    }
}

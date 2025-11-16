/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.smartforcemerge;

import org.elasticsearch.action.ActionRequestValidationException;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.test.ESTestCase;

import java.util.Set;

public class SmartForceMergeRequestTests extends ESTestCase {

    public void testDefaults() {
        SmartForceMergeRequest request = new SmartForceMergeRequest();
        assertEquals(-1, request.maxNumSegments());
        assertFalse(request.onlyExpungeDeletes());
        assertTrue(request.flush());
        assertEquals(VectorStrategy.SKIP, request.vectorStrategy());
        assertTrue(request.excludeFields().isEmpty());
        assertTrue(request.allowPartial());
        assertEquals(TimeValue.ZERO, request.maxMergeTime());
        assertEquals(-1, request.maxMemory());
    }

    public void testSetters() {
        SmartForceMergeRequest request = new SmartForceMergeRequest();
        request.maxNumSegments(1);
        request.onlyExpungeDeletes(true);
        request.flush(false);
        request.vectorStrategy(VectorStrategy.REBUILD);
        request.excludeFields(Set.of("embedding", "vector"));
        request.allowPartial(false);
        request.maxMergeTime(TimeValue.timeValueHours(1));
        request.maxMemory(1024 * 1024 * 1024);

        assertEquals(1, request.maxNumSegments());
        assertTrue(request.onlyExpungeDeletes());
        assertFalse(request.flush());
        assertEquals(VectorStrategy.REBUILD, request.vectorStrategy());
        assertEquals(Set.of("embedding", "vector"), request.excludeFields());
        assertFalse(request.allowPartial());
        assertEquals(TimeValue.timeValueHours(1), request.maxMergeTime());
        assertEquals(1024 * 1024 * 1024, request.maxMemory());
    }

    public void testValidation() {
        SmartForceMergeRequest request = new SmartForceMergeRequest();
        assertNull(request.validate());

        // Test invalid combination: only_expunge_deletes and max_num_segments
        request.onlyExpungeDeletes(true);
        request.maxNumSegments(1);
        ActionRequestValidationException validationException = request.validate();
        assertNotNull(validationException);
        assertTrue(validationException.getMessage().contains("cannot set only_expunge_deletes and max_num_segments"));
    }

    public void testIncrementalStrategyValidation() {
        SmartForceMergeRequest request = new SmartForceMergeRequest();
        request.vectorStrategy(VectorStrategy.INCREMENTAL);
        ActionRequestValidationException validationException = request.validate();
        assertNotNull(validationException);
        assertTrue(validationException.getMessage().contains("incremental vector strategy is not yet implemented"));
    }

    public void testNegativeMaxMergeTime() {
        SmartForceMergeRequest request = new SmartForceMergeRequest();
        request.maxMergeTime(TimeValue.timeValueMillis(-100));
        ActionRequestValidationException validationException = request.validate();
        assertNotNull(validationException);
        assertTrue(validationException.getMessage().contains("max_merge_time must be positive"));
    }

    public void testNegativeMaxMemory() {
        SmartForceMergeRequest request = new SmartForceMergeRequest();
        request.maxMemory(-2);
        ActionRequestValidationException validationException = request.validate();
        assertNotNull(validationException);
        assertTrue(validationException.getMessage().contains("max_memory must be positive or -1"));
    }

    public void testDescription() {
        SmartForceMergeRequest request = new SmartForceMergeRequest("index1", "index2");
        request.maxNumSegments(1);
        request.vectorStrategy(VectorStrategy.SKIP);
        String description = request.getDescription();
        assertTrue(description.contains("Smart-force-merge"));
        assertTrue(description.contains("index1"));
        assertTrue(description.contains("index2"));
        assertTrue(description.contains("maxSegments[1]"));
        assertTrue(description.contains("vectorStrategy[skip]"));
    }

    public void testToString() {
        SmartForceMergeRequest request = new SmartForceMergeRequest();
        request.maxNumSegments(1);
        request.vectorStrategy(VectorStrategy.SKIP);
        String toString = request.toString();
        assertTrue(toString.contains("SmartForceMergeRequest"));
        assertTrue(toString.contains("maxNumSegments=1"));
        assertTrue(toString.contains("vectorStrategy=SKIP"));
    }
}

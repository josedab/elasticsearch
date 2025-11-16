/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.engine;

import org.apache.lucene.index.TieredMergePolicy;
import org.elasticsearch.test.ESTestCase;

public class IncrementalMergePolicyTests extends ESTestCase {

    public void testConstructorDefaults() {
        TieredMergePolicy basePolicy = new TieredMergePolicy();
        IncrementalMergePolicy policy = new IncrementalMergePolicy(basePolicy);

        assertEquals(IncrementalMergePolicy.DEFAULT_UNCHANGED_RATIO_THRESHOLD, policy.getUnchangedRatioThreshold(), 0.001);
        assertEquals(IncrementalMergePolicy.DEFAULT_MAX_REFERENCE_DEPTH, policy.getMaxReferenceDepth());
        assertTrue(policy.isEnabled());
    }

    public void testConstructorCustomSettings() {
        TieredMergePolicy basePolicy = new TieredMergePolicy();
        IncrementalMergePolicy policy = new IncrementalMergePolicy(basePolicy, 0.75, 10, false);

        assertEquals(0.75, policy.getUnchangedRatioThreshold(), 0.001);
        assertEquals(10, policy.getMaxReferenceDepth());
        assertFalse(policy.isEnabled());
    }

    public void testSetUnchangedRatioThreshold() {
        TieredMergePolicy basePolicy = new TieredMergePolicy();
        IncrementalMergePolicy policy = new IncrementalMergePolicy(basePolicy);

        policy.setUnchangedRatioThreshold(0.6);
        assertEquals(0.6, policy.getUnchangedRatioThreshold(), 0.001);

        policy.setUnchangedRatioThreshold(0.0);
        assertEquals(0.0, policy.getUnchangedRatioThreshold(), 0.001);

        policy.setUnchangedRatioThreshold(1.0);
        assertEquals(1.0, policy.getUnchangedRatioThreshold(), 0.001);

        // Test invalid values
        expectThrows(IllegalArgumentException.class, () -> policy.setUnchangedRatioThreshold(-0.1));
        expectThrows(IllegalArgumentException.class, () -> policy.setUnchangedRatioThreshold(1.1));
    }

    public void testSetMaxReferenceDepth() {
        TieredMergePolicy basePolicy = new TieredMergePolicy();
        IncrementalMergePolicy policy = new IncrementalMergePolicy(basePolicy);

        policy.setMaxReferenceDepth(10);
        assertEquals(10, policy.getMaxReferenceDepth());

        policy.setMaxReferenceDepth(0);
        assertEquals(0, policy.getMaxReferenceDepth());

        // Test invalid value
        expectThrows(IllegalArgumentException.class, () -> policy.setMaxReferenceDepth(-1));
    }

    public void testSetEnabled() {
        TieredMergePolicy basePolicy = new TieredMergePolicy();
        IncrementalMergePolicy policy = new IncrementalMergePolicy(basePolicy);

        assertTrue(policy.isEnabled());

        policy.setEnabled(false);
        assertFalse(policy.isEnabled());

        policy.setEnabled(true);
        assertTrue(policy.isEnabled());
    }

    public void testToString() {
        TieredMergePolicy basePolicy = new TieredMergePolicy();
        IncrementalMergePolicy policy = new IncrementalMergePolicy(basePolicy, 0.6, 7, true);

        String str = policy.toString();
        assertTrue(str.contains("IncrementalMergePolicy"));
        assertTrue(str.contains("enabled=true"));
        assertTrue(str.contains("unchangedRatioThreshold=0.6"));
        assertTrue(str.contains("maxReferenceDepth=7"));
    }
}

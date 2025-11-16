/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index;

import org.apache.lucene.index.MergePolicy;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.index.engine.IncrementalMergePolicy;
import org.elasticsearch.test.ESTestCase;

import static org.elasticsearch.index.IndexSettingsTests.newIndexMeta;

public class MergePolicyConfigIncrementalTests extends ESTestCase {

    public void testIncrementalMergePolicyDisabledByDefault() {
        Settings settings = Settings.builder().build();
        IndexSettings indexSettings = new IndexSettings(newIndexMeta("test", settings), Settings.EMPTY);
        MergePolicyConfig config = new MergePolicyConfig(logger, indexSettings);

        assertFalse(config.isIncrementalMergeEnabled());

        MergePolicy policy = config.getMergePolicy(false);
        assertFalse(policy instanceof IncrementalMergePolicy);
    }

    public void testIncrementalMergePolicyEnabled() {
        Settings settings = Settings.builder().put("index.merge.policy.incremental.enabled", true).build();
        IndexSettings indexSettings = new IndexSettings(newIndexMeta("test", settings), Settings.EMPTY);
        MergePolicyConfig config = new MergePolicyConfig(logger, indexSettings);

        assertTrue(config.isIncrementalMergeEnabled());

        MergePolicy policy = config.getMergePolicy(false);
        assertTrue(policy instanceof IncrementalMergePolicy);
    }

    public void testIncrementalMergePolicyCustomSettings() {
        Settings settings = Settings.builder()
            .put("index.merge.policy.incremental.enabled", true)
            .put("index.merge.policy.incremental.unchanged_ratio_threshold", 0.7)
            .put("index.merge.policy.incremental.max_reference_depth", 10)
            .build();
        IndexSettings indexSettings = new IndexSettings(newIndexMeta("test", settings), Settings.EMPTY);
        MergePolicyConfig config = new MergePolicyConfig(logger, indexSettings);

        assertTrue(config.isIncrementalMergeEnabled());
        assertEquals(0.7, config.getIncrementalUnchangedRatioThreshold(), 0.001);
        assertEquals(10, config.getIncrementalMaxReferenceDepth());

        MergePolicy policy = config.getMergePolicy(false);
        assertTrue(policy instanceof IncrementalMergePolicy);

        IncrementalMergePolicy incrementalPolicy = (IncrementalMergePolicy) policy;
        assertEquals(0.7, incrementalPolicy.getUnchangedRatioThreshold(), 0.001);
        assertEquals(10, incrementalPolicy.getMaxReferenceDepth());
        assertTrue(incrementalPolicy.isEnabled());
    }

    public void testSetIncrementalMergeEnabled() {
        Settings settings = Settings.builder().build();
        IndexSettings indexSettings = new IndexSettings(newIndexMeta("test", settings), Settings.EMPTY);
        MergePolicyConfig config = new MergePolicyConfig(logger, indexSettings);

        assertFalse(config.isIncrementalMergeEnabled());

        config.setIncrementalMergeEnabled(true);
        assertTrue(config.isIncrementalMergeEnabled());

        config.setIncrementalMergeEnabled(false);
        assertFalse(config.isIncrementalMergeEnabled());
    }

    public void testSetIncrementalUnchangedRatioThreshold() {
        Settings settings = Settings.builder().build();
        IndexSettings indexSettings = new IndexSettings(newIndexMeta("test", settings), Settings.EMPTY);
        MergePolicyConfig config = new MergePolicyConfig(logger, indexSettings);

        config.setIncrementalUnchangedRatioThreshold(0.8);
        assertEquals(0.8, config.getIncrementalUnchangedRatioThreshold(), 0.001);

        // Test boundaries
        config.setIncrementalUnchangedRatioThreshold(0.0);
        assertEquals(0.0, config.getIncrementalUnchangedRatioThreshold(), 0.001);

        config.setIncrementalUnchangedRatioThreshold(1.0);
        assertEquals(1.0, config.getIncrementalUnchangedRatioThreshold(), 0.001);

        // Test invalid values
        expectThrows(IllegalArgumentException.class, () -> config.setIncrementalUnchangedRatioThreshold(-0.1));
        expectThrows(IllegalArgumentException.class, () -> config.setIncrementalUnchangedRatioThreshold(1.1));
    }

    public void testSetIncrementalMaxReferenceDepth() {
        Settings settings = Settings.builder().build();
        IndexSettings indexSettings = new IndexSettings(newIndexMeta("test", settings), Settings.EMPTY);
        MergePolicyConfig config = new MergePolicyConfig(logger, indexSettings);

        config.setIncrementalMaxReferenceDepth(15);
        assertEquals(15, config.getIncrementalMaxReferenceDepth());

        config.setIncrementalMaxReferenceDepth(0);
        assertEquals(0, config.getIncrementalMaxReferenceDepth());

        // Test invalid value
        expectThrows(IllegalArgumentException.class, () -> config.setIncrementalMaxReferenceDepth(-1));
    }

    public void testIncrementalMergePolicyWithTimeBasedIndex() {
        Settings settings = Settings.builder().put("index.merge.policy.incremental.enabled", true).build();
        IndexSettings indexSettings = new IndexSettings(newIndexMeta("test", settings), Settings.EMPTY);
        MergePolicyConfig config = new MergePolicyConfig(logger, indexSettings);

        // Test with time-based index
        MergePolicy policy = config.getMergePolicy(true);
        assertTrue(policy instanceof IncrementalMergePolicy);

        // Test with non-time-based index
        policy = config.getMergePolicy(false);
        assertTrue(policy instanceof IncrementalMergePolicy);
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.service;

import org.elasticsearch.cluster.ClusterState;
import org.elasticsearch.cluster.metadata.IndexMetadata;
import org.elasticsearch.cluster.metadata.Metadata;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.index.Index;
import org.elasticsearch.test.ESTestCase;

import java.util.ArrayList;
import java.util.List;

public class ClusterStateMergerTests extends ESTestCase {

    public void testMergeEmptyList() {
        ClusterStateMerger merger = new ClusterStateMerger();
        ClusterState baseState = ClusterState.EMPTY_STATE;

        ClusterState result = merger.merge(new ArrayList<>(), baseState);

        assertEquals(baseState, result);
    }

    public void testMergeSingleState() {
        ClusterStateMerger merger = new ClusterStateMerger();
        ClusterState baseState = ClusterState.EMPTY_STATE;

        ClusterState updatedState = ClusterState.builder(baseState)
            .metadata(
                Metadata.builder(baseState.metadata())
                    .put(
                        IndexMetadata.builder("test-index")
                            .settings(
                                Settings.builder()
                                    .put(IndexMetadata.SETTING_VERSION_CREATED, IndexMetadata.INDEX_COMPATIBILITY_VERSION)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_SHARDS, 1)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_REPLICAS, 0)
                            )
                    )
            )
            .build();

        List<ClusterState> updates = new ArrayList<>();
        updates.add(updatedState);

        ClusterState result = merger.merge(updates, baseState);

        assertEquals(updatedState, result);
    }

    public void testMergeMultipleNonConflictingStates() {
        ClusterStateMerger merger = new ClusterStateMerger();
        ClusterState baseState = ClusterState.EMPTY_STATE;

        // Create first update with index-1
        ClusterState update1 = ClusterState.builder(baseState)
            .metadata(
                Metadata.builder(baseState.metadata())
                    .put(
                        IndexMetadata.builder("index-1")
                            .settings(
                                Settings.builder()
                                    .put(IndexMetadata.SETTING_VERSION_CREATED, IndexMetadata.INDEX_COMPATIBILITY_VERSION)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_SHARDS, 1)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_REPLICAS, 0)
                            )
                    )
            )
            .build();

        // Create second update with index-2
        ClusterState update2 = ClusterState.builder(baseState)
            .metadata(
                Metadata.builder(baseState.metadata())
                    .put(
                        IndexMetadata.builder("index-2")
                            .settings(
                                Settings.builder()
                                    .put(IndexMetadata.SETTING_VERSION_CREATED, IndexMetadata.INDEX_COMPATIBILITY_VERSION)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_SHARDS, 1)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_REPLICAS, 0)
                            )
                    )
            )
            .build();

        List<ClusterState> updates = new ArrayList<>();
        updates.add(update1);
        updates.add(update2);

        ClusterState result = merger.merge(updates, baseState);

        // Verify both indices are in the merged state
        assertTrue(result.metadata().hasIndex("index-1"));
        assertTrue(result.metadata().hasIndex("index-2"));
    }

    public void testMergeDetectsConflicts() {
        ClusterStateMerger merger = new ClusterStateMerger();
        ClusterState baseState = ClusterState.EMPTY_STATE;

        // Create first update with index-1
        ClusterState update1 = ClusterState.builder(baseState)
            .metadata(
                Metadata.builder(baseState.metadata())
                    .put(
                        IndexMetadata.builder("index-1")
                            .settings(
                                Settings.builder()
                                    .put(IndexMetadata.SETTING_VERSION_CREATED, IndexMetadata.INDEX_COMPATIBILITY_VERSION)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_SHARDS, 1)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_REPLICAS, 0)
                            )
                    )
            )
            .build();

        // Create second update that also modifies index-1 (conflict!)
        ClusterState update2 = ClusterState.builder(baseState)
            .metadata(
                Metadata.builder(baseState.metadata())
                    .put(
                        IndexMetadata.builder("index-1")
                            .settings(
                                Settings.builder()
                                    .put(IndexMetadata.SETTING_VERSION_CREATED, IndexMetadata.INDEX_COMPATIBILITY_VERSION)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_SHARDS, 1)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_REPLICAS, 1) // Different replicas
                            )
                    )
            )
            .build();

        List<ClusterState> updates = new ArrayList<>();
        updates.add(update1);
        updates.add(update2);

        // Should throw IllegalStateException due to conflict
        expectThrows(IllegalStateException.class, () -> merger.merge(updates, baseState));
    }

    public void testMergeSkipsUnchangedStates() {
        ClusterStateMerger merger = new ClusterStateMerger();
        ClusterState baseState = ClusterState.EMPTY_STATE;

        ClusterState updatedState = ClusterState.builder(baseState)
            .metadata(
                Metadata.builder(baseState.metadata())
                    .put(
                        IndexMetadata.builder("test-index")
                            .settings(
                                Settings.builder()
                                    .put(IndexMetadata.SETTING_VERSION_CREATED, IndexMetadata.INDEX_COMPATIBILITY_VERSION)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_SHARDS, 1)
                                    .put(IndexMetadata.SETTING_NUMBER_OF_REPLICAS, 0)
                            )
                    )
            )
            .build();

        List<ClusterState> updates = new ArrayList<>();
        updates.add(baseState); // Unchanged state
        updates.add(updatedState); // Changed state

        ClusterState result = merger.merge(updates, baseState);

        assertTrue(result.metadata().hasIndex("test-index"));
    }
}

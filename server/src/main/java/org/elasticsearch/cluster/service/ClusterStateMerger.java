/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.service;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.cluster.ClusterState;
import org.elasticsearch.cluster.block.ClusterBlocks;
import org.elasticsearch.cluster.metadata.IndexMetadata;
import org.elasticsearch.cluster.metadata.Metadata;
import org.elasticsearch.cluster.routing.IndexRoutingTable;
import org.elasticsearch.cluster.routing.RoutingTable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Merges multiple cluster states that were computed in parallel.
 * This is a critical component of the parallel master service execution.
 */
public class ClusterStateMerger {

    private static final Logger logger = LogManager.getLogger(ClusterStateMerger.class);

    /**
     * Merges a list of cluster state updates into a single cluster state.
     * The updates must have been computed from the same base state and
     * must not have any conflicts (i.e., they must have touched different resources).
     *
     * @param parallelUpdates The list of cluster states to merge
     * @param baseState The original state from which all updates were derived
     * @return The merged cluster state
     * @throws IllegalStateException if conflicts are detected
     */
    public ClusterState merge(List<ClusterState> parallelUpdates, ClusterState baseState) {
        if (parallelUpdates.isEmpty()) {
            return baseState;
        }

        if (parallelUpdates.size() == 1) {
            return parallelUpdates.get(0);
        }

        logger.debug("Merging {} parallel cluster state updates", parallelUpdates.size());

        // Validate no conflicts before merging
        validateNoConflicts(parallelUpdates, baseState);

        ClusterState.Builder builder = ClusterState.builder(baseState);

        // Merge routing tables
        RoutingTable mergedRoutingTable = mergeRoutingTables(parallelUpdates, baseState);
        builder.routingTable(mergedRoutingTable);

        // Merge metadata
        Metadata mergedMetadata = mergeMetadata(parallelUpdates, baseState);
        builder.metadata(mergedMetadata);

        // Merge cluster blocks
        ClusterBlocks mergedBlocks = mergeClusterBlocks(parallelUpdates, baseState);
        builder.blocks(mergedBlocks);

        // Note: We don't increment version here - that's done by the MasterService
        ClusterState merged = builder.build();

        logger.debug("Successfully merged {} updates into single cluster state", parallelUpdates.size());
        return merged;
    }

    /**
     * Merges routing tables from multiple cluster state updates.
     */
    private RoutingTable mergeRoutingTables(List<ClusterState> updates, ClusterState baseState) {
        RoutingTable.Builder builder = RoutingTable.builder(baseState.routingTable());

        for (ClusterState update : updates) {
            if (update == baseState) {
                continue; // Skip unchanged states
            }

            RoutingTable updateRoutingTable = update.routingTable();
            for (IndexRoutingTable indexRoutingTable : updateRoutingTable) {
                // Only add if this index was modified in this update
                if (baseState.routingTable().hasIndex(indexRoutingTable.getIndex()) == false
                    || baseState.routingTable().index(indexRoutingTable.getIndex()).equals(indexRoutingTable) == false) {
                    builder.add(indexRoutingTable);
                }
            }
        }

        return builder.build();
    }

    /**
     * Merges metadata from multiple cluster state updates.
     */
    private Metadata mergeMetadata(List<ClusterState> updates, ClusterState baseState) {
        Metadata.Builder builder = Metadata.builder(baseState.metadata());

        for (ClusterState update : updates) {
            if (update == baseState) {
                continue; // Skip unchanged states
            }

            Metadata updateMetadata = update.metadata();
            for (IndexMetadata indexMetadata : updateMetadata) {
                // Only add if this index was modified in this update
                if (baseState.metadata().hasIndex(indexMetadata.getIndex().getName()) == false
                    || baseState.metadata().index(indexMetadata.getIndex()).equals(indexMetadata) == false) {
                    builder.put(indexMetadata, false);
                }
            }

            // Merge custom metadata if present
            updateMetadata.customs().forEach((key, value) -> {
                if (baseState.metadata().custom(key) == null || baseState.metadata().custom(key).equals(value) == false) {
                    builder.putCustom(key, value);
                }
            });
        }

        return builder.build();
    }

    /**
     * Merges cluster blocks from multiple cluster state updates.
     */
    private ClusterBlocks mergeClusterBlocks(List<ClusterState> updates, ClusterState baseState) {
        ClusterBlocks.Builder builder = ClusterBlocks.builder().blocks(baseState.blocks());

        for (ClusterState update : updates) {
            if (update == baseState) {
                continue; // Skip unchanged states
            }

            // Add new blocks from this update
            update.blocks().indices().forEach((index, blocks) -> {
                if (baseState.blocks().hasIndexBlock(index, blocks.iterator().next()) == false) {
                    blocks.forEach(block -> builder.addIndexBlock(index, block));
                }
            });
        }

        return builder.build();
    }

    /**
     * Validates that the parallel updates don't have any conflicts.
     * A conflict occurs when multiple updates modify the same resource.
     */
    private void validateNoConflicts(List<ClusterState> updates, ClusterState baseState) {
        Set<String> modifiedIndices = new HashSet<>();

        for (ClusterState update : updates) {
            if (update == baseState) {
                continue; // Skip unchanged states
            }

            Set<String> indicesInThisUpdate = getModifiedIndices(update, baseState);

            for (String index : indicesInThisUpdate) {
                if (modifiedIndices.contains(index)) {
                    throw new IllegalStateException(
                        "Conflict detected: Multiple parallel updates modified index [" + index + "]. "
                            + "This indicates a bug in dependency tracking."
                    );
                }
                modifiedIndices.add(index);
            }
        }

        logger.trace("Validated no conflicts across {} updates touching {} indices", updates.size(), modifiedIndices.size());
    }

    /**
     * Identifies which indices were modified in an update compared to the base state.
     */
    private Set<String> getModifiedIndices(ClusterState update, ClusterState baseState) {
        Set<String> modified = new HashSet<>();

        // Check for modified metadata
        for (IndexMetadata indexMetadata : update.metadata()) {
            String indexName = indexMetadata.getIndex().getName();
            if (baseState.metadata().hasIndex(indexName) == false
                || baseState.metadata().index(indexName).equals(indexMetadata) == false) {
                modified.add(indexName);
            }
        }

        // Check for modified routing tables
        for (IndexRoutingTable indexRoutingTable : update.routingTable()) {
            String indexName = indexRoutingTable.getIndex().getName();
            if (baseState.routingTable().hasIndex(indexRoutingTable.getIndex()) == false
                || baseState.routingTable().index(indexRoutingTable.getIndex()).equals(indexRoutingTable) == false) {
                modified.add(indexName);
            }
        }

        return modified;
    }
}

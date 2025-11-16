/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.cluster.metadata.IndexMetadata;
import org.elasticsearch.cluster.metadata.Metadata;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.index.query.QueryBuilder;
import org.elasticsearch.search.SearchHit;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Tracks resource consumption for search and index operations.
 * Captures CPU time, memory usage, network traffic, and documents processed.
 */
public class ResourceConsumptionTracker {

    private static final Logger logger = LogManager.getLogger(ResourceConsumptionTracker.class);

    private final ConcurrentHashMap<String, ConsumptionStats> consumptionByIndex = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ConsumptionStats> consumptionByCostCenter = new ConcurrentHashMap<>();

    /**
     * Track a search query execution.
     */
    public void trackQuery(SearchRequest request, SearchResponse response, Metadata metadata) {
        try {
            String[] indices = request.indices();
            if (indices == null || indices.length == 0) {
                return;
            }

            long tookMillis = response.getTook().millis();
            long cpuMillis = estimateCPUMillis(response);
            long memoryBytes = estimateMemoryBytes(response);
            long networkBytes = estimateNetworkBytes(response);
            long docsProcessed = response.getHits().getHits().length;

            for (String index : indices) {
                // Track by index
                ConsumptionStats indexStats = consumptionByIndex.computeIfAbsent(index, k -> new ConsumptionStats());
                indexStats.addQuery(tookMillis, cpuMillis, memoryBytes, networkBytes, docsProcessed);

                // Extract cost center from index metadata
                String costCenter = extractCostCenter(index, metadata);
                if (costCenter != null) {
                    ConsumptionStats costCenterStats = consumptionByCostCenter.computeIfAbsent(
                        costCenter,
                        k -> new ConsumptionStats()
                    );
                    costCenterStats.addQuery(tookMillis, cpuMillis, memoryBytes, networkBytes, docsProcessed);
                }
            }
        } catch (Exception e) {
            logger.warn("Failed to track query consumption", e);
        }
    }

    /**
     * Track an index operation.
     */
    public void trackIndex(String index, long docCount, long bytes, Metadata metadata) {
        try {
            ConsumptionStats indexStats = consumptionByIndex.computeIfAbsent(index, k -> new ConsumptionStats());
            indexStats.addIndexOperation(docCount, bytes);

            String costCenter = extractCostCenter(index, metadata);
            if (costCenter != null) {
                ConsumptionStats costCenterStats = consumptionByCostCenter.computeIfAbsent(costCenter, k -> new ConsumptionStats());
                costCenterStats.addIndexOperation(docCount, bytes);
            }
        } catch (Exception e) {
            logger.warn("Failed to track index consumption", e);
        }
    }

    /**
     * Get consumption metrics for a specific index.
     */
    public CostMetrics getIndexMetrics(String index, long storageBytes) {
        ConsumptionStats stats = consumptionByIndex.getOrDefault(index, new ConsumptionStats());
        return new CostMetrics(
            index,
            stats.queryCount.sum(),
            stats.indexCount.sum(),
            stats.totalCpuMillis.sum(),
            stats.totalMemoryBytes.sum(),
            stats.totalNetworkBytes.sum(),
            storageBytes,
            stats.docsProcessed.sum()
        );
    }

    /**
     * Get consumption metrics for a specific cost center.
     */
    public CostMetrics getCostCenterMetrics(String costCenter) {
        ConsumptionStats stats = consumptionByCostCenter.getOrDefault(costCenter, new ConsumptionStats());
        return new CostMetrics(
            costCenter,
            stats.queryCount.sum(),
            stats.indexCount.sum(),
            stats.totalCpuMillis.sum(),
            stats.totalMemoryBytes.sum(),
            stats.totalNetworkBytes.sum(),
            0, // Storage is tracked at index level
            stats.docsProcessed.sum()
        );
    }

    /**
     * Reset all consumption statistics.
     */
    public void reset() {
        consumptionByIndex.clear();
        consumptionByCostCenter.clear();
    }

    /**
     * Extract cost center from index metadata.
     */
    private String extractCostCenter(String index, Metadata metadata) {
        if (metadata == null) {
            return null;
        }

        IndexMetadata indexMetadata = metadata.index(index);
        if (indexMetadata == null) {
            return null;
        }

        Settings settings = indexMetadata.getSettings();
        return settings.get("index.cost.center");
    }

    /**
     * Estimate CPU time in milliseconds based on query complexity.
     * This is a simplified estimation - in production, would use actual CPU metrics.
     */
    private long estimateCPUMillis(SearchResponse response) {
        // Rough estimate: CPU time is typically 2-3x wall clock time for search
        return response.getTook().millis() * 2;
    }

    /**
     * Estimate memory usage based on response size.
     */
    private long estimateMemoryBytes(SearchResponse response) {
        // Estimate based on number of hits and typical document size
        int hitCount = response.getHits().getHits().length;
        // Assume average 10KB per hit in memory
        return hitCount * 10L * 1024L;
    }

    /**
     * Estimate network bytes transferred.
     */
    private long estimateNetworkBytes(SearchResponse response) {
        // Estimate based on response size
        int hitCount = response.getHits().getHits().length;
        // Assume average 5KB per hit over network (compressed)
        return hitCount * 5L * 1024L;
    }

    /**
     * Internal statistics tracker using LongAdder for lock-free updates.
     */
    private static class ConsumptionStats {
        final LongAdder queryCount = new LongAdder();
        final LongAdder indexCount = new LongAdder();
        final LongAdder totalCpuMillis = new LongAdder();
        final LongAdder totalMemoryBytes = new LongAdder();
        final LongAdder totalNetworkBytes = new LongAdder();
        final LongAdder docsProcessed = new LongAdder();

        void addQuery(long tookMillis, long cpuMillis, long memoryBytes, long networkBytes, long docs) {
            queryCount.increment();
            totalCpuMillis.add(cpuMillis);
            totalMemoryBytes.add(memoryBytes);
            totalNetworkBytes.add(networkBytes);
            docsProcessed.add(docs);
        }

        void addIndexOperation(long docCount, long bytes) {
            indexCount.increment();
            docsProcessed.add(docCount);
            totalNetworkBytes.add(bytes);
        }
    }
}

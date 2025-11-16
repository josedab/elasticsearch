/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices;

import org.elasticsearch.action.admin.indices.shardsizing.IndexCreationContext;
import org.elasticsearch.action.admin.indices.shardsizing.ShardRecommendation;
import org.elasticsearch.action.admin.indices.shardsizing.WorkloadType;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.test.ESTestCase;
import org.mockito.Mockito;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

public class ShardSizingRecommendationEngineTests extends ESTestCase {

    private ShardSizingRecommendationEngine engine;
    private ClusterService clusterService;

    @Override
    public void setUp() throws Exception {
        super.setUp();
        clusterService = Mockito.mock(ClusterService.class);
        engine = new ShardSizingRecommendationEngine(clusterService);
    }

    public void testRecommendByDataSize() {
        // 100 GB data with default 30 GB target should recommend ~4 shards
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(100L * 1024 * 1024 * 1024) // 100 GB
            .nodeCount(10)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(1));
        assertThat(recommendation.getRecommendedShards(), lessThanOrEqualTo(100));
        assertNotNull(recommendation.getRationale());
        assertNotNull(recommendation.getAlternatives());
    }

    public void testRecommendByWriteLoad() {
        // 50,000 docs/sec should require multiple shards
        IndexCreationContext context = new IndexCreationContext.Builder().writeRateDocsPerSec(50000)
            .nodeCount(12)
            .workloadType(WorkloadType.GENERAL)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        // 50,000 docs/sec ÷ 5,000 max/shard = 10 shards minimum
        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(10));
        assertTrue(recommendation.getRationale().containsKey("by_write_load"));
    }

    public void testRecommendBySearchLoad() {
        // 500 QPS should require multiple shards
        IndexCreationContext context = new IndexCreationContext.Builder().searchRateQPS(500).nodeCount(10).build();

        ShardRecommendation recommendation = engine.recommend(context);

        // 500 QPS ÷ 50 max/shard = 10 shards minimum
        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(10));
        assertTrue(recommendation.getRationale().containsKey("by_search_load"));
    }

    public void testRecommendByTopology() {
        // 12 nodes should recommend 24 shards (2 per node)
        IndexCreationContext context = new IndexCreationContext.Builder().nodeCount(12).build();

        ShardRecommendation recommendation = engine.recommend(context);

        // Should be at least the node count
        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(12));
        assertTrue(recommendation.getRationale().containsKey("by_topology"));
    }

    public void testLogsWorkloadType() {
        // Logs workload should use larger target shard size (50 GB)
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(500L * 1024 * 1024 * 1024) // 500 GB
            .workloadType(WorkloadType.LOGS)
            .nodeCount(10)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        // 500 GB ÷ 50 GB target = 10 shards
        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(10));
        assertThat(recommendation.getRecommendedShards(), lessThanOrEqualTo(20));
    }

    public void testMetricsWorkloadType() {
        // Metrics workload should handle higher write rates
        IndexCreationContext context = new IndexCreationContext.Builder().writeRateDocsPerSec(100000)
            .workloadType(WorkloadType.METRICS)
            .nodeCount(20)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(1));
        assertTrue(recommendation.getRationale().containsKey("by_write_load"));
    }

    public void testSearchWorkloadType() {
        // Search workload should prefer more parallelism
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(10L * 1024 * 1024 * 1024) // 10 GB
            .workloadType(WorkloadType.SEARCH)
            .nodeCount(5)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        // Search workload should get minimum 3 shards
        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(3));
    }

    public void testMinShardLimit() {
        // Very small index should still get at least 1 shard
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(100L * 1024 * 1024) // 100 MB
            .nodeCount(1)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(1));
    }

    public void testMaxShardLimit() {
        // Very large index should be capped at 100 shards
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(10000L * 1024 * 1024 * 1024) // 10 TB
            .nodeCount(1000)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        assertThat(recommendation.getRecommendedShards(), lessThanOrEqualTo(100));
    }

    public void testConfidenceLevel() {
        // High confidence when all inputs provided
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(100L * 1024 * 1024 * 1024)
            .writeRateDocsPerSec(10000)
            .searchRateQPS(100)
            .nodeCount(10)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        assertThat(recommendation.getConfidence(), equalTo(ShardRecommendation.Confidence.VERY_HIGH));
    }

    public void testLowConfidence() {
        // Low confidence when minimal inputs provided
        IndexCreationContext context = new IndexCreationContext.Builder().nodeCount(0).build();

        ShardRecommendation recommendation = engine.recommend(context);

        // Should still return a recommendation
        assertThat(recommendation.getRecommendedShards(), greaterThanOrEqualTo(1));
        assertNotNull(recommendation.getConfidence());
    }

    public void testRationaleGeneration() {
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(100L * 1024 * 1024 * 1024)
            .writeRateDocsPerSec(10000)
            .searchRateQPS(100)
            .nodeCount(12)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        // Should have rationale for all factors
        assertTrue(recommendation.getRationale().containsKey("by_data_size"));
        assertTrue(recommendation.getRationale().containsKey("by_write_load"));
        assertTrue(recommendation.getRationale().containsKey("by_search_load"));
        assertTrue(recommendation.getRationale().containsKey("by_topology"));
        assertTrue(recommendation.getRationale().containsKey("limiting_factor"));
        assertTrue(recommendation.getRationale().containsKey("explanation"));
    }

    public void testAlternativesGeneration() {
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(100L * 1024 * 1024 * 1024)
            .nodeCount(12)
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        assertNotNull(recommendation.getAlternatives());
        assertFalse(recommendation.getAlternatives().isEmpty());

        for (ShardRecommendation.Alternative alt : recommendation.getAlternatives()) {
            assertNotNull(alt.getDescription());
            assertNotNull(alt.getTradeoffs());
            assertThat(alt.getShards(), greaterThanOrEqualTo(1));
        }
    }

    public void testLimitingFactorSelection() {
        // Topology should be limiting factor with many nodes
        IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(10L * 1024 * 1024 * 1024) // Small data
            .writeRateDocsPerSec(100) // Low write rate
            .searchRateQPS(10) // Low search rate
            .nodeCount(50) // Many nodes
            .build();

        ShardRecommendation recommendation = engine.recommend(context);

        assertEquals("topology", recommendation.getRationale().get("limiting_factor"));
    }
}

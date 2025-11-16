/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.shardsizing;

import org.elasticsearch.action.ActionListener;
import org.elasticsearch.action.support.ActionFilters;
import org.elasticsearch.action.support.HandledTransportAction;
import org.elasticsearch.cluster.ClusterState;
import org.elasticsearch.cluster.node.DiscoveryNodes;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.common.inject.Inject;
import org.elasticsearch.indices.ShardSizingRecommendationEngine;
import org.elasticsearch.tasks.Task;
import org.elasticsearch.transport.TransportService;

/**
 * Transport action for shard sizing recommendations.
 */
public class TransportShardSizingRecommendationAction extends HandledTransportAction<
    ShardSizingRecommendationRequest,
    ShardSizingRecommendationResponse> {

    private final ClusterService clusterService;
    private final ShardSizingRecommendationEngine recommendationEngine;

    @Inject
    public TransportShardSizingRecommendationAction(
        TransportService transportService,
        ActionFilters actionFilters,
        ClusterService clusterService
    ) {
        super(ShardSizingRecommendationAction.NAME, transportService, actionFilters, ShardSizingRecommendationRequest::new);
        this.clusterService = clusterService;
        this.recommendationEngine = new ShardSizingRecommendationEngine(clusterService);
    }

    @Override
    protected void doExecute(
        Task task,
        ShardSizingRecommendationRequest request,
        ActionListener<ShardSizingRecommendationResponse> listener
    ) {
        try {
            // Get cluster state to determine node count
            ClusterState state = clusterService.state();
            DiscoveryNodes nodes = state.nodes();
            int dataNodeCount = (int) nodes.getDataNodes().values().stream().count();

            // Build context from request
            IndexCreationContext context = new IndexCreationContext.Builder().expectedDataSizeBytes(
                request.getExpectedDataSizeBytes()
            )
                .writeRateDocsPerSec(request.getWriteRateDocsPerSec())
                .searchRateQPS(request.getSearchRateQPS())
                .nodeCount(dataNodeCount)
                .workloadType(request.getWorkloadType())
                .retentionDays(request.getRetentionDays())
                .build();

            // Get recommendation
            ShardRecommendation recommendation = recommendationEngine.recommend(context);

            // Return response
            listener.onResponse(new ShardSizingRecommendationResponse(recommendation));
        } catch (Exception e) {
            listener.onFailure(e);
        }
    }
}

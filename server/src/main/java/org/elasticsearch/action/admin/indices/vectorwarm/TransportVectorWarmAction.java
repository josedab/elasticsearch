/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.vectorwarm;

import org.elasticsearch.action.ActionListener;
import org.elasticsearch.action.ActionType;
import org.elasticsearch.action.support.ActionFilters;
import org.elasticsearch.action.support.broadcast.node.TransportBroadcastByNodeAction;
import org.elasticsearch.cluster.ClusterState;
import org.elasticsearch.cluster.block.ClusterBlockException;
import org.elasticsearch.cluster.block.ClusterBlockLevel;
import org.elasticsearch.cluster.metadata.IndexNameExpressionResolver;
import org.elasticsearch.cluster.project.ProjectResolver;
import org.elasticsearch.cluster.routing.ShardRouting;
import org.elasticsearch.cluster.routing.ShardsIterator;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.core.Tuple;
import org.elasticsearch.indices.IndicesService;
import org.elasticsearch.injection.guice.Inject;
import org.elasticsearch.tasks.Task;
import org.elasticsearch.threadpool.ThreadPool;
import org.elasticsearch.transport.TransportService;

import java.io.IOException;
import java.util.List;

/**
 * Transport action for warming HNSW vector graphs.
 */
public class TransportVectorWarmAction extends TransportBroadcastByNodeAction<
    VectorWarmRequest,
    VectorWarmResponse,
    TransportVectorWarmAction.WarmingResult,
    Void> {

    public static final ActionType<VectorWarmResponse> TYPE = new ActionType<>("indices:admin/vector/warm");
    private final IndicesService indicesService;
    private final ProjectResolver projectResolver;

    /**
     * Result from warming a single shard.
     */
    public static class WarmingResult {
        private final int graphsWarmed;
        private final long bytesWarmed;

        public WarmingResult(int graphsWarmed, long bytesWarmed) {
            this.graphsWarmed = graphsWarmed;
            this.bytesWarmed = bytesWarmed;
        }

        public WarmingResult(StreamInput in) throws IOException {
            this.graphsWarmed = in.readVInt();
            this.bytesWarmed = in.readVLong();
        }

        public void writeTo(StreamOutput out) throws IOException {
            out.writeVInt(graphsWarmed);
            out.writeVLong(bytesWarmed);
        }

        public int getGraphsWarmed() {
            return graphsWarmed;
        }

        public long getBytesWarmed() {
            return bytesWarmed;
        }
    }

    @Inject
    public TransportVectorWarmAction(
        ClusterService clusterService,
        TransportService transportService,
        IndicesService indicesService,
        ActionFilters actionFilters,
        ProjectResolver projectResolver,
        IndexNameExpressionResolver indexNameExpressionResolver
    ) {
        super(
            TYPE.name(),
            clusterService,
            transportService,
            actionFilters,
            indexNameExpressionResolver,
            VectorWarmRequest::new,
            transportService.getThreadPool().executor(ThreadPool.Names.MANAGEMENT),
            false
        );
        this.indicesService = indicesService;
        this.projectResolver = projectResolver;
    }

    @Override
    protected WarmingResult readShardResult(StreamInput in) throws IOException {
        return new WarmingResult(in);
    }

    @Override
    protected ResponseFactory<VectorWarmResponse, WarmingResult> getResponseFactory(
        VectorWarmRequest request,
        ClusterState clusterState
    ) {
        return (totalShards, successfulShards, failedShards, responses, shardFailures) -> {
            // Aggregate results from all shards
            int totalGraphs = 0;
            long totalBytes = 0;
            for (WarmingResult result : responses) {
                totalGraphs += result.getGraphsWarmed();
                totalBytes += result.getBytesWarmed();
            }
            return new VectorWarmResponse(totalShards, successfulShards, failedShards, shardFailures, totalGraphs, totalBytes);
        };
    }

    @Override
    protected VectorWarmRequest readRequestFrom(StreamInput in) throws IOException {
        return new VectorWarmRequest(in);
    }

    @Override
    protected void shardOperation(
        VectorWarmRequest request,
        ShardRouting shardRouting,
        Task task,
        Void nodeContext,
        ActionListener<WarmingResult> listener
    ) {
        ActionListener.completeWith(listener, () -> {
            Tuple<Integer, Long> result = indicesService.warmVectorGraphs(shardRouting.shardId(), request.fields());
            return new WarmingResult(result.v1(), result.v2());
        });
    }

    /**
     * The vector warm request works against *all* shards.
     */
    @Override
    protected ShardsIterator shards(ClusterState clusterState, VectorWarmRequest request, String[] concreteIndices) {
        return clusterState.routingTable(projectResolver.getProjectId()).allShards(concreteIndices);
    }

    @Override
    protected ClusterBlockException checkGlobalBlock(ClusterState state, VectorWarmRequest request) {
        return state.blocks().globalBlockedException(ClusterBlockLevel.METADATA_READ);
    }

    @Override
    protected ClusterBlockException checkRequestBlock(ClusterState state, VectorWarmRequest request, String[] concreteIndices) {
        return state.blocks()
            .indicesBlockedException(projectResolver.getProjectId(), ClusterBlockLevel.METADATA_READ, concreteIndices);
    }
}

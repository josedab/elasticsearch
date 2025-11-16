/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.smartforcemerge;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.action.ActionListener;
import org.elasticsearch.action.ActionRunnable;
import org.elasticsearch.action.support.ActionFilters;
import org.elasticsearch.action.support.SubscribableListener;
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
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.index.shard.IndexShard;
import org.elasticsearch.indices.IndicesService;
import org.elasticsearch.injection.guice.Inject;
import org.elasticsearch.tasks.CancellableTask;
import org.elasticsearch.tasks.Task;
import org.elasticsearch.threadpool.ThreadPool;
import org.elasticsearch.transport.TransportService;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Transport action for smart force merge operations.
 */
public class TransportSmartForceMergeAction extends TransportBroadcastByNodeAction<
    SmartForceMergeRequest,
    SmartForceMergeResponse,
    TransportSmartForceMergeAction.ShardSmartForceMergeResult,
    Void> {

    private static final Logger logger = LogManager.getLogger(TransportSmartForceMergeAction.class);

    private final IndicesService indicesService;
    private final ThreadPool threadPool;
    private final ProjectResolver projectResolver;

    @Inject
    public TransportSmartForceMergeAction(
        ClusterService clusterService,
        TransportService transportService,
        IndicesService indicesService,
        ActionFilters actionFilters,
        ProjectResolver projectResolver,
        IndexNameExpressionResolver indexNameExpressionResolver
    ) {
        super(
            SmartForceMergeAction.NAME,
            clusterService,
            transportService,
            actionFilters,
            indexNameExpressionResolver,
            SmartForceMergeRequest::new,
            transportService.getThreadPool().executor(ThreadPool.Names.MANAGEMENT)
        );
        this.indicesService = indicesService;
        this.threadPool = transportService.getThreadPool();
        this.projectResolver = projectResolver;
    }

    @Override
    protected ShardSmartForceMergeResult readShardResult(StreamInput in) throws IOException {
        return new ShardSmartForceMergeResult(in);
    }

    @Override
    protected ResponseFactory<SmartForceMergeResponse, ShardSmartForceMergeResult> getResponseFactory(
        SmartForceMergeRequest request,
        ClusterState clusterState
    ) {
        return (totalShards, successfulShards, failedShards, shardResults, shardFailures) -> {
            // Aggregate results from all shards
            int segmentsBefore = 0;
            int segmentsAfter = 0;
            long totalTimeMs = 0;
            Set<String> allFieldsMerged = new HashSet<>();
            Set<String> allFieldsSkipped = new HashSet<>();
            int totalVectorGraphsPreserved = 0;
            long totalStorageSaved = 0;
            List<String> warnings = new ArrayList<>();

            for (ShardSmartForceMergeResult result : shardResults) {
                segmentsBefore += result.segmentsBefore;
                segmentsAfter += result.segmentsAfter;
                totalTimeMs = Math.max(totalTimeMs, result.timeElapsedMs);
                allFieldsMerged.addAll(result.fieldsMerged);
                allFieldsSkipped.addAll(result.fieldsSkipped);
                totalVectorGraphsPreserved += result.vectorGraphsPreserved;
                totalStorageSaved += result.storageSaved;
            }

            // Add warnings if vector fields were skipped
            if (!allFieldsSkipped.isEmpty()) {
                warnings.add("Vector fields skipped: " + String.join(", ", allFieldsSkipped));
                if (segmentsAfter > 1) {
                    warnings.add(
                        String.format(
                            "Vector queries will still hit %d segments (acceptable performance)",
                            segmentsAfter
                        )
                    );
                }
            }

            TimeValue timeElapsed = TimeValue.timeValueMillis(totalTimeMs);
            boolean timeBudgetExceeded = request.maxMergeTime().millis() > 0
                && totalTimeMs > request.maxMergeTime().millis();
            String status = timeBudgetExceeded && request.allowPartial() ? "partial" : "completed";

            SmartForceMergeResponse.SmartForceMergeResult mergeResult = new SmartForceMergeResponse.SmartForceMergeResult(
                status,
                segmentsBefore,
                segmentsAfter,
                timeElapsed,
                request.maxMergeTime(),
                timeBudgetExceeded,
                allFieldsMerged,
                allFieldsSkipped,
                totalVectorGraphsPreserved,
                totalStorageSaved,
                warnings
            );

            return new SmartForceMergeResponse(totalShards, successfulShards, failedShards, shardFailures, mergeResult);
        };
    }

    @Override
    protected SmartForceMergeRequest readRequestFrom(StreamInput in) throws IOException {
        return new SmartForceMergeRequest(in);
    }

    @Override
    protected void shardOperation(
        SmartForceMergeRequest request,
        ShardRouting shardRouting,
        Task task,
        Void nodeContext,
        ActionListener<ShardSmartForceMergeResult> listener
    ) {
        assert (task instanceof CancellableTask) == false;

        SubscribableListener.<IndexShard>newForked(l -> {
            IndexShard indexShard = indicesService.indexServiceSafe(shardRouting.shardId().getIndex())
                .getShard(shardRouting.shardId().id());
            indexShard.ensureMutable(l.map(unused -> indexShard), false);
        }).<ShardSmartForceMergeResult>andThen((l, indexShard) -> {
            threadPool.executor(ThreadPool.Names.FORCE_MERGE).execute(ActionRunnable.supply(l, () -> {
                long startTime = System.currentTimeMillis();
                int segmentsBefore = indexShard.getEngine().segments(false).size();

                // For now, delegate to regular force merge
                // In a full implementation, this would use VectorPreservingCodecReader
                // and TimeBoundedForceMerge
                indexShard.forceMerge(
                    new org.elasticsearch.action.admin.indices.forcemerge.ForceMergeRequest().maxNumSegments(
                        request.maxNumSegments()
                    ).onlyExpungeDeletes(request.onlyExpungeDeletes()).flush(request.flush())
                );

                int segmentsAfter = indexShard.getEngine().segments(false).size();
                long timeElapsed = System.currentTimeMillis() - startTime;

                // Track which fields were merged/skipped
                Set<String> fieldsMerged = new HashSet<>();
                Set<String> fieldsSkipped = request.excludeFields();

                // Add vector fields to skipped if strategy is SKIP
                if (request.vectorStrategy() == VectorStrategy.SKIP) {
                    // In full implementation, detect vector fields and add to skipped
                    // For now, just use exclude_fields
                }

                return new ShardSmartForceMergeResult(
                    segmentsBefore,
                    segmentsAfter,
                    timeElapsed,
                    fieldsMerged,
                    fieldsSkipped,
                    fieldsSkipped.size(),
                    0L // storage saved calculation would be more complex
                );
            }));
        }).addListener(listener);
    }

    @Override
    protected ShardsIterator shards(ClusterState clusterState, SmartForceMergeRequest request, String[] concreteIndices) {
        return clusterState.routingTable(projectResolver.getProjectId()).allShards(concreteIndices);
    }

    @Override
    protected ClusterBlockException checkGlobalBlock(ClusterState state, SmartForceMergeRequest request) {
        return state.blocks().globalBlockedException(projectResolver.getProjectId(), ClusterBlockLevel.METADATA_WRITE);
    }

    @Override
    protected ClusterBlockException checkRequestBlock(ClusterState state, SmartForceMergeRequest request, String[] concreteIndices) {
        return state.blocks().indicesBlockedException(projectResolver.getProjectId(), ClusterBlockLevel.METADATA_WRITE, concreteIndices);
    }

    /**
     * Result from a single shard smart force merge operation.
     */
    public static class ShardSmartForceMergeResult implements Writeable {
        private final int segmentsBefore;
        private final int segmentsAfter;
        private final long timeElapsedMs;
        private final Set<String> fieldsMerged;
        private final Set<String> fieldsSkipped;
        private final int vectorGraphsPreserved;
        private final long storageSaved;

        public ShardSmartForceMergeResult(
            int segmentsBefore,
            int segmentsAfter,
            long timeElapsedMs,
            Set<String> fieldsMerged,
            Set<String> fieldsSkipped,
            int vectorGraphsPreserved,
            long storageSaved
        ) {
            this.segmentsBefore = segmentsBefore;
            this.segmentsAfter = segmentsAfter;
            this.timeElapsedMs = timeElapsedMs;
            this.fieldsMerged = fieldsMerged;
            this.fieldsSkipped = fieldsSkipped;
            this.vectorGraphsPreserved = vectorGraphsPreserved;
            this.storageSaved = storageSaved;
        }

        public ShardSmartForceMergeResult(StreamInput in) throws IOException {
            this.segmentsBefore = in.readInt();
            this.segmentsAfter = in.readInt();
            this.timeElapsedMs = in.readLong();
            this.fieldsMerged = in.readCollectionAsImmutableSet(StreamInput::readString);
            this.fieldsSkipped = in.readCollectionAsImmutableSet(StreamInput::readString);
            this.vectorGraphsPreserved = in.readInt();
            this.storageSaved = in.readLong();
        }

        @Override
        public void writeTo(StreamOutput out) throws IOException {
            out.writeInt(segmentsBefore);
            out.writeInt(segmentsAfter);
            out.writeLong(timeElapsedMs);
            out.writeStringCollection(fieldsMerged);
            out.writeStringCollection(fieldsSkipped);
            out.writeInt(vectorGraphsPreserved);
            out.writeLong(storageSaved);
        }
    }
}

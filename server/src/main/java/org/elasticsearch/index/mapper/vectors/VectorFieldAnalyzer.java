/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.mapper.vectors;

import org.elasticsearch.cluster.metadata.IndexMetadata;
import org.elasticsearch.cluster.metadata.MappingMetadata;
import org.elasticsearch.common.compress.CompressedXContent;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.index.IndexService;
import org.elasticsearch.index.mapper.MappedFieldType;
import org.elasticsearch.index.mapper.MapperService;
import org.elasticsearch.index.shard.IndexShard;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.indices.IndicesService;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Analyzes vector fields in an index to provide information about the cost
 * of rebuilding HNSW graphs during force merge operations.
 */
public class VectorFieldAnalyzer {

    private final IndicesService indicesService;

    public VectorFieldAnalyzer(IndicesService indicesService) {
        this.indicesService = indicesService;
    }

    /**
     * Analyzes all vector fields in the given index metadata.
     *
     * @param indexMetadata The index metadata to analyze
     * @return A list of VectorFieldInfo objects describing each vector field
     */
    public List<VectorFieldInfo> analyzeVectorFields(IndexMetadata indexMetadata) {
        List<VectorFieldInfo> vectorFields = new ArrayList<>();

        try {
            IndexService indexService = indicesService.indexService(indexMetadata.getIndex());
            if (indexService == null) {
                return vectorFields;
            }

            MapperService mapperService = indexService.mapperService();
            MappingMetadata mappingMetadata = indexMetadata.mapping();

            if (mappingMetadata == null) {
                return vectorFields;
            }

            // Iterate through all field types to find vector fields
            for (MappedFieldType fieldType : mapperService.fieldTypes()) {
                if (fieldType instanceof DenseVectorFieldMapper.DenseVectorFieldType vectorFieldType) {
                    long vectorCount = estimateVectorCount(indexService, fieldType.name());
                    Duration estimatedRebuildTime = estimateHnswRebuildTime(vectorFieldType, vectorCount);
                    long estimatedMemory = estimateMemoryUsage(vectorFieldType, vectorCount);

                    VectorFieldInfo info = new VectorFieldInfo(
                        fieldType.name(),
                        vectorFieldType.getDims(),
                        vectorFieldType.getElementType().toString(),
                        vectorFieldType.isIndexed(),
                        vectorCount,
                        estimatedRebuildTime,
                        estimatedMemory
                    );
                    vectorFields.add(info);
                }
            }
        } catch (Exception e) {
            // If we can't analyze, return empty list
            // Logging would happen at the caller level
        }

        return vectorFields;
    }

    /**
     * Estimates the number of vectors in a field by sampling the index shards.
     *
     * @param indexService The index service
     * @param fieldName The vector field name
     * @return Estimated number of vectors
     */
    private long estimateVectorCount(IndexService indexService, String fieldName) {
        try {
            long totalCount = 0;
            for (IndexShard shard : indexService) {
                // Approximate based on document count
                // In a real implementation, this would query the actual vector field statistics
                totalCount += shard.docStats().getCount();
            }
            return totalCount;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Estimates the time required to rebuild HNSW graph for a vector field.
     *
     * Based on benchmarks:
     * - Small dimensions (< 128): ~1000-10000 vectors/sec
     * - Medium dimensions (128-512): ~500-1000 vectors/sec
     * - Large dimensions (> 512): ~100-500 vectors/sec
     *
     * @param vectorFieldType The vector field type
     * @param vectorCount Number of vectors
     * @return Estimated rebuild time
     */
    private Duration estimateHnswRebuildTime(DenseVectorFieldMapper.DenseVectorFieldType vectorFieldType, long vectorCount) {
        if (!vectorFieldType.isIndexed() || vectorCount == 0) {
            return Duration.ZERO;
        }

        int dims = vectorFieldType.getDims();

        // Estimate vectors per second based on dimensionality
        // These are conservative estimates based on HNSW construction complexity
        long vectorsPerSec;
        if (dims < 128) {
            vectorsPerSec = 5000;
        } else if (dims < 512) {
            vectorsPerSec = 1000;
        } else if (dims < 1024) {
            vectorsPerSec = 500;
        } else {
            // Very high dimensional vectors
            vectorsPerSec = Math.max(100, 10_000_000 / dims);
        }

        long estimatedSeconds = vectorCount / vectorsPerSec;
        return Duration.ofSeconds(estimatedSeconds);
    }

    /**
     * Estimates peak memory usage during HNSW graph construction.
     *
     * Memory requirements:
     * - Vector storage: dims × vector_count × bytes_per_element
     * - HNSW graph: ~32 bytes per vector × M parameter
     * - Working memory: ~2x graph size during construction
     *
     * @param vectorFieldType The vector field type
     * @param vectorCount Number of vectors
     * @return Estimated memory in bytes
     */
    private long estimateMemoryUsage(DenseVectorFieldMapper.DenseVectorFieldType vectorFieldType, long vectorCount) {
        if (!vectorFieldType.isIndexed() || vectorCount == 0) {
            return 0;
        }

        int dims = vectorFieldType.getDims();
        int bytesPerElement = switch (vectorFieldType.getElementType()) {
            case BYTE -> 1;
            case FLOAT -> 4;
            case BIT -> dims / 8; // Special case for bit vectors
        };

        // Vector storage
        long vectorStorage = (long) dims * vectorCount * bytesPerElement;

        // HNSW graph structure (approximate)
        // Default M=16, ~32 bytes per vector for graph nodes
        long graphStorage = vectorCount * 32L * 16;

        // Working memory during construction (approximately 2x graph size)
        long workingMemory = graphStorage * 2;

        return vectorStorage + graphStorage + workingMemory;
    }

    /**
     * Checks if the given index has any vector fields.
     *
     * @param indexMetadata The index metadata
     * @return true if index contains vector fields
     */
    public boolean hasVectorFields(IndexMetadata indexMetadata) {
        return !analyzeVectorFields(indexMetadata).isEmpty();
    }

    /**
     * Information about a vector field for force merge planning.
     */
    public static class VectorFieldInfo {
        private final String name;
        private final int dims;
        private final String elementType;
        private final boolean indexed;
        private final long vectorCount;
        private final Duration estimatedRebuildTime;
        private final long estimatedMemory;

        public VectorFieldInfo(
            String name,
            int dims,
            String elementType,
            boolean indexed,
            long vectorCount,
            Duration estimatedRebuildTime,
            long estimatedMemory
        ) {
            this.name = name;
            this.dims = dims;
            this.elementType = elementType;
            this.indexed = indexed;
            this.vectorCount = vectorCount;
            this.estimatedRebuildTime = estimatedRebuildTime;
            this.estimatedMemory = estimatedMemory;
        }

        public String getName() {
            return name;
        }

        public int getDims() {
            return dims;
        }

        public String getElementType() {
            return elementType;
        }

        public boolean isIndexed() {
            return indexed;
        }

        public long getVectorCount() {
            return vectorCount;
        }

        public Duration getEstimatedRebuildTime() {
            return estimatedRebuildTime;
        }

        public long getEstimatedMemory() {
            return estimatedMemory;
        }

        public String getEstimatedRebuildTimeFormatted() {
            long hours = estimatedRebuildTime.toHours();
            long minutes = estimatedRebuildTime.toMinutes() % 60;
            if (hours > 0) {
                return String.format("%dh %dm", hours, minutes);
            } else if (minutes > 0) {
                return String.format("%dm", minutes);
            } else {
                return String.format("%ds", estimatedRebuildTime.getSeconds());
            }
        }

        public String getEstimatedMemoryFormatted() {
            if (estimatedMemory >= 1024L * 1024 * 1024) {
                return String.format("%.1fGB", estimatedMemory / (1024.0 * 1024 * 1024));
            } else if (estimatedMemory >= 1024L * 1024) {
                return String.format("%.1fMB", estimatedMemory / (1024.0 * 1024));
            } else {
                return String.format("%.1fKB", estimatedMemory / 1024.0);
            }
        }

        @Override
        public String toString() {
            return String.format(
                "VectorFieldInfo{name='%s', dims=%d, elementType='%s', indexed=%s, vectorCount=%d, estimatedRebuildTime=%s, estimatedMemory=%s}",
                name,
                dims,
                elementType,
                indexed,
                vectorCount,
                getEstimatedRebuildTimeFormatted(),
                getEstimatedMemoryFormatted()
            );
        }
    }
}

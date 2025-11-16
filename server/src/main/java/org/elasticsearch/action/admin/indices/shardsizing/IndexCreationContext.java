/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.shardsizing;

/**
 * Context information used to calculate shard sizing recommendations.
 * Contains expected data size, write/search rates, and workload characteristics.
 */
public class IndexCreationContext {

    private final long expectedDataSizeBytes;
    private final long writeRateDocsPerSec;
    private final long searchRateQPS;
    private final int nodeCount;
    private final WorkloadType workloadType;
    private final int retentionDays;

    public IndexCreationContext(
        long expectedDataSizeBytes,
        long writeRateDocsPerSec,
        long searchRateQPS,
        int nodeCount,
        WorkloadType workloadType,
        int retentionDays
    ) {
        this.expectedDataSizeBytes = expectedDataSizeBytes;
        this.writeRateDocsPerSec = writeRateDocsPerSec;
        this.searchRateQPS = searchRateQPS;
        this.nodeCount = nodeCount;
        this.workloadType = workloadType != null ? workloadType : WorkloadType.GENERAL;
        this.retentionDays = retentionDays;
    }

    public long getExpectedDataSize() {
        return expectedDataSizeBytes;
    }

    public long getWriteRate() {
        return writeRateDocsPerSec;
    }

    public long getSearchRate() {
        return searchRateQPS;
    }

    public int getNodeCount() {
        return nodeCount;
    }

    public WorkloadType getWorkloadType() {
        return workloadType;
    }

    public int getRetentionDays() {
        return retentionDays;
    }

    public static class Builder {
        private long expectedDataSizeBytes = 0;
        private long writeRateDocsPerSec = 0;
        private long searchRateQPS = 0;
        private int nodeCount = 1;
        private WorkloadType workloadType = WorkloadType.GENERAL;
        private int retentionDays = 0;

        public Builder expectedDataSizeBytes(long expectedDataSizeBytes) {
            this.expectedDataSizeBytes = expectedDataSizeBytes;
            return this;
        }

        public Builder writeRateDocsPerSec(long writeRateDocsPerSec) {
            this.writeRateDocsPerSec = writeRateDocsPerSec;
            return this;
        }

        public Builder searchRateQPS(long searchRateQPS) {
            this.searchRateQPS = searchRateQPS;
            return this;
        }

        public Builder nodeCount(int nodeCount) {
            this.nodeCount = nodeCount;
            return this;
        }

        public Builder workloadType(WorkloadType workloadType) {
            this.workloadType = workloadType;
            return this;
        }

        public Builder retentionDays(int retentionDays) {
            this.retentionDays = retentionDays;
            return this;
        }

        public IndexCreationContext build() {
            return new IndexCreationContext(
                expectedDataSizeBytes,
                writeRateDocsPerSec,
                searchRateQPS,
                nodeCount,
                workloadType,
                retentionDays
            );
        }
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.service;

import org.elasticsearch.index.shard.ShardId;

import java.util.Objects;

/**
 * Represents a dependency key for cluster state update tasks.
 * Tasks with the same dependency key cannot be executed in parallel.
 */
public class DependencyKey {

    private final DependencyScope scope;
    private final String resourceId;

    private DependencyKey(DependencyScope scope, String resourceId) {
        this.scope = Objects.requireNonNull(scope);
        this.resourceId = Objects.requireNonNull(resourceId);
    }

    /**
     * Creates a dependency key for an index-level operation.
     * Tasks affecting different indices can run in parallel.
     */
    public static DependencyKey forIndex(String indexName) {
        return new DependencyKey(DependencyScope.INDEX, indexName);
    }

    /**
     * Creates a dependency key for a shard-level operation.
     * Tasks affecting different shards can run in parallel.
     */
    public static DependencyKey forShard(ShardId shardId) {
        return new DependencyKey(DependencyScope.SHARD, shardId.toString());
    }

    /**
     * Creates a dependency key for a cluster-level operation.
     * These tasks must be serialized with all other tasks.
     */
    public static DependencyKey forCluster() {
        return new DependencyKey(DependencyScope.CLUSTER, "global");
    }

    /**
     * Creates a dependency key for a tenant-level operation.
     * Tasks affecting different tenants can run in parallel.
     */
    public static DependencyKey forTenant(String tenantId) {
        return new DependencyKey(DependencyScope.TENANT, tenantId);
    }

    /**
     * Returns the scope of this dependency.
     */
    public DependencyScope getScope() {
        return scope;
    }

    /**
     * Returns the resource ID for this dependency.
     */
    public String getResourceId() {
        return resourceId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DependencyKey that = (DependencyKey) o;
        return scope == that.scope && resourceId.equals(that.resourceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(scope, resourceId);
    }

    @Override
    public String toString() {
        return "DependencyKey{" + "scope=" + scope + ", resourceId='" + resourceId + '\'' + '}';
    }

    /**
     * The scope of a dependency determines the granularity at which
     * tasks can be parallelized.
     */
    public enum DependencyScope {
        /**
         * Cluster-level operations must be serialized with all other operations.
         * Examples: voting config updates, cluster settings changes.
         */
        CLUSTER,

        /**
         * Index-level operations can run in parallel for different indices.
         * Examples: index creation, index settings updates.
         */
        INDEX,

        /**
         * Shard-level operations can run in parallel for different shards.
         * Examples: shard allocation, shard started/failed events.
         */
        SHARD,

        /**
         * Tenant-level operations can run in parallel for different tenants.
         * This is useful for multi-tenant deployments.
         */
        TENANT
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.service;

import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.test.ESTestCase;

public class DependencyKeyTests extends ESTestCase {

    public void testIndexDependencyKey() {
        DependencyKey key1 = DependencyKey.forIndex("test-index");
        DependencyKey key2 = DependencyKey.forIndex("test-index");
        DependencyKey key3 = DependencyKey.forIndex("other-index");

        assertEquals(key1, key2);
        assertNotEquals(key1, key3);
        assertEquals(DependencyKey.DependencyScope.INDEX, key1.getScope());
        assertEquals("test-index", key1.getResourceId());
    }

    public void testShardDependencyKey() {
        Index index = new Index("test-index", "test-uuid");
        ShardId shard1 = new ShardId(index, 0);
        ShardId shard2 = new ShardId(index, 0);
        ShardId shard3 = new ShardId(index, 1);

        DependencyKey key1 = DependencyKey.forShard(shard1);
        DependencyKey key2 = DependencyKey.forShard(shard2);
        DependencyKey key3 = DependencyKey.forShard(shard3);

        assertEquals(key1, key2);
        assertNotEquals(key1, key3);
        assertEquals(DependencyKey.DependencyScope.SHARD, key1.getScope());
    }

    public void testClusterDependencyKey() {
        DependencyKey key1 = DependencyKey.forCluster();
        DependencyKey key2 = DependencyKey.forCluster();

        assertEquals(key1, key2);
        assertEquals(DependencyKey.DependencyScope.CLUSTER, key1.getScope());
        assertEquals("global", key1.getResourceId());
    }

    public void testTenantDependencyKey() {
        DependencyKey key1 = DependencyKey.forTenant("tenant-1");
        DependencyKey key2 = DependencyKey.forTenant("tenant-1");
        DependencyKey key3 = DependencyKey.forTenant("tenant-2");

        assertEquals(key1, key2);
        assertNotEquals(key1, key3);
        assertEquals(DependencyKey.DependencyScope.TENANT, key1.getScope());
        assertEquals("tenant-1", key1.getResourceId());
    }

    public void testHashCodeAndEquals() {
        DependencyKey key1 = DependencyKey.forIndex("test-index");
        DependencyKey key2 = DependencyKey.forIndex("test-index");
        DependencyKey key3 = DependencyKey.forCluster();

        assertEquals(key1.hashCode(), key2.hashCode());
        assertEquals(key1, key2);
        assertNotEquals(key1, key3);
        assertNotEquals(key1.hashCode(), key3.hashCode());
    }

    public void testToString() {
        DependencyKey key = DependencyKey.forIndex("test-index");
        String str = key.toString();

        assertTrue(str.contains("INDEX"));
        assertTrue(str.contains("test-index"));
    }
}

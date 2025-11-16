/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.service;

import org.elasticsearch.cluster.ClusterStateTaskListener;
import org.elasticsearch.test.ESTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class DependencyTrackerTests extends ESTestCase {

    private static class TestTask implements ClusterStateTaskListener, DependencyTracker.DependencyAware {
        private final DependencyKey dependencyKey;

        TestTask(DependencyKey dependencyKey) {
            this.dependencyKey = dependencyKey;
        }

        @Override
        public void onFailure(Exception e) {}

        @Override
        public DependencyKey getDependencyKey() {
            return dependencyKey;
        }
    }

    private static class NonDependencyAwareTask implements ClusterStateTaskListener {
        @Override
        public void onFailure(Exception e) {}
    }

    public void testExtractDependencyFromDependencyAwareTask() {
        DependencyTracker tracker = new DependencyTracker();
        DependencyKey expectedKey = DependencyKey.forIndex("test-index");
        TestTask task = new TestTask(expectedKey);

        DependencyKey actualKey = tracker.extractDependency(task);

        assertEquals(expectedKey, actualKey);
    }

    public void testExtractDependencyFromNonDependencyAwareTask() {
        DependencyTracker tracker = new DependencyTracker();
        NonDependencyAwareTask task = new NonDependencyAwareTask();

        DependencyKey actualKey = tracker.extractDependency(task);

        assertEquals(DependencyKey.DependencyScope.CLUSTER, actualKey.getScope());
    }

    public void testGroupByDependencies() {
        DependencyTracker tracker = new DependencyTracker();

        List<TestTask> tasks = new ArrayList<>();
        tasks.add(new TestTask(DependencyKey.forIndex("index-1")));
        tasks.add(new TestTask(DependencyKey.forIndex("index-2")));
        tasks.add(new TestTask(DependencyKey.forIndex("index-1"))); // Same as first
        tasks.add(new TestTask(DependencyKey.forIndex("index-3")));

        Map<DependencyKey, List<TestTask>> groups = tracker.groupByDependencies(tasks);

        assertEquals(3, groups.size());
        assertEquals(2, groups.get(DependencyKey.forIndex("index-1")).size());
        assertEquals(1, groups.get(DependencyKey.forIndex("index-2")).size());
        assertEquals(1, groups.get(DependencyKey.forIndex("index-3")).size());
    }

    public void testHasConflictsWithClusterLevelDependency() {
        DependencyTracker tracker = new DependencyTracker();

        List<TestTask> tasks = new ArrayList<>();
        tasks.add(new TestTask(DependencyKey.forIndex("index-1")));
        tasks.add(new TestTask(DependencyKey.forCluster())); // Cluster-level dependency
        tasks.add(new TestTask(DependencyKey.forIndex("index-2")));

        assertTrue(tracker.hasConflicts(tasks));
    }

    public void testHasConflictsWithoutClusterLevelDependency() {
        DependencyTracker tracker = new DependencyTracker();

        List<TestTask> tasks = new ArrayList<>();
        tasks.add(new TestTask(DependencyKey.forIndex("index-1")));
        tasks.add(new TestTask(DependencyKey.forIndex("index-2")));
        tasks.add(new TestTask(DependencyKey.forIndex("index-3")));

        assertFalse(tracker.hasConflicts(tasks));
    }

    public void testGroupingMixedTasks() {
        DependencyTracker tracker = new DependencyTracker();

        List<ClusterStateTaskListener> tasks = new ArrayList<>();
        tasks.add(new TestTask(DependencyKey.forIndex("index-1")));
        tasks.add(new NonDependencyAwareTask()); // Will get CLUSTER scope
        tasks.add(new TestTask(DependencyKey.forIndex("index-2")));

        Map<DependencyKey, List<ClusterStateTaskListener>> groups = tracker.groupByDependencies(tasks);

        // Should have 3 groups: index-1, index-2, and CLUSTER
        assertEquals(3, groups.size());
        assertTrue(groups.containsKey(DependencyKey.forIndex("index-1")));
        assertTrue(groups.containsKey(DependencyKey.forIndex("index-2")));
        assertTrue(groups.containsKey(DependencyKey.forCluster()));
    }
}

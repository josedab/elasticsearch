/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cluster.service;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.cluster.ClusterStateTaskListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tracks dependencies between cluster state update tasks to enable
 * parallel execution of independent tasks.
 */
public class DependencyTracker {

    private static final Logger logger = LogManager.getLogger(DependencyTracker.class);

    /**
     * Extracts the dependency key for a given task.
     * Tasks with different dependency keys can potentially be executed in parallel.
     *
     * @param task The task to analyze
     * @return The dependency key for this task (defaults to CLUSTER scope for unknown tasks)
     */
    public DependencyKey extractDependency(ClusterStateTaskListener task) {
        // For now, we default to cluster-level dependency for safety
        // This can be extended to handle specific task types
        if (task instanceof DependencyAware dependencyAware) {
            return dependencyAware.getDependencyKey();
        }

        // Conservative default: serialize with everything
        logger.trace("Task {} does not implement DependencyAware, using CLUSTER scope", task.getClass().getSimpleName());
        return DependencyKey.forCluster();
    }

    /**
     * Groups tasks by their dependencies.
     * Tasks in different groups can be executed in parallel.
     * Tasks in the same group must be executed sequentially.
     *
     * @param tasks The tasks to group
     * @return A map from dependency key to list of tasks with that dependency
     */
    public <T extends ClusterStateTaskListener> Map<DependencyKey, List<T>> groupByDependencies(List<T> tasks) {
        Map<DependencyKey, List<T>> groups = new HashMap<>();

        for (T task : tasks) {
            DependencyKey key = extractDependency(task);
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(task);
        }

        logger.debug("Grouped {} tasks into {} dependency groups", tasks.size(), groups.size());
        return groups;
    }

    /**
     * Detects if there are conflicting tasks that would prevent parallel execution.
     *
     * @param tasks The tasks to check
     * @return true if conflicts are detected (tasks should be serialized)
     */
    public <T extends ClusterStateTaskListener> boolean hasConflicts(List<T> tasks) {
        Map<DependencyKey, List<T>> groups = groupByDependencies(tasks);

        // Check if any group contains the cluster-level dependency
        // which requires serialization with everything
        for (DependencyKey key : groups.keySet()) {
            if (key.getScope() == DependencyKey.DependencyScope.CLUSTER) {
                logger.debug("Found cluster-level dependency, tasks must be serialized");
                return true;
            }
        }

        return false;
    }

    /**
     * Interface for tasks that can provide their own dependency information.
     * Implementing this interface allows tasks to participate in parallel execution.
     */
    public interface DependencyAware {
        /**
         * Returns the dependency key for this task.
         * Tasks with different dependency keys can be executed in parallel.
         */
        DependencyKey getDependencyKey();
    }
}

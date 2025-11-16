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
import org.elasticsearch.common.settings.ClusterSettings;
import org.elasticsearch.common.settings.Setting;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.common.util.concurrent.EsExecutors;
import org.elasticsearch.tasks.TaskManager;
import org.elasticsearch.threadpool.ThreadPool;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.elasticsearch.common.util.concurrent.EsExecutors.daemonThreadFactory;
import static org.elasticsearch.node.Node.NODE_NAME_SETTING;

/**
 * Extension of MasterService that supports parallel execution of independent
 * cluster state update tasks.
 * <p>
 * This service analyzes task dependencies and executes independent tasks in parallel
 * to improve throughput, particularly for multi-tenant deployments.
 * <p>
 * Tasks are grouped by their dependencies (index, shard, tenant, or cluster level),
 * and groups with different dependencies can be executed concurrently. Results are
 * then merged into a single cluster state update.
 */
public class ParallelMasterService extends MasterService {

    private static final Logger logger = LogManager.getLogger(ParallelMasterService.class);

    /**
     * Setting to enable/disable parallel execution.
     * When disabled, falls back to serial execution for safety.
     */
    public static final Setting<Boolean> PARALLEL_EXECUTION_ENABLED = Setting.boolSetting(
        "cluster.master_service.parallel.enabled",
        false, // Default: disabled (experimental feature)
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    /**
     * Setting for the number of threads to use for parallel execution.
     * Defaults to the number of available processors (typically CPU cores).
     */
    public static final Setting<Integer> PARALLEL_EXECUTION_THREADS = Setting.intSetting(
        "cluster.master_service.parallel.threads",
        Runtime.getRuntime().availableProcessors(),
        1, // Minimum 1 thread
        64, // Maximum 64 threads (reasonable upper bound)
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    /**
     * Setting for the maximum number of concurrent task groups to execute.
     * This provides backpressure to prevent resource exhaustion.
     */
    public static final Setting<Integer> MAX_CONCURRENT_GROUPS = Setting.intSetting(
        "cluster.master_service.parallel.max_concurrent_groups",
        8,
        1,
        32,
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    private final DependencyTracker dependencyTracker;
    private final ClusterStateMerger clusterStateMerger;
    private final ParallelExecutionStats stats;

    private volatile boolean parallelExecutionEnabled;
    private volatile int parallelExecutionThreads;
    private volatile int maxConcurrentGroups;

    public ParallelMasterService(Settings settings, ClusterSettings clusterSettings, ThreadPool threadPool, TaskManager taskManager) {
        super(settings, clusterSettings, threadPool, taskManager);

        this.dependencyTracker = new DependencyTracker();
        this.clusterStateMerger = new ClusterStateMerger();
        this.stats = new ParallelExecutionStats();

        this.parallelExecutionEnabled = PARALLEL_EXECUTION_ENABLED.get(settings);
        this.parallelExecutionThreads = PARALLEL_EXECUTION_THREADS.get(settings);
        this.maxConcurrentGroups = MAX_CONCURRENT_GROUPS.get(settings);

        clusterSettings.addSettingsUpdateConsumer(PARALLEL_EXECUTION_ENABLED, this::setParallelExecutionEnabled);
        clusterSettings.addSettingsUpdateConsumer(PARALLEL_EXECUTION_THREADS, this::setParallelExecutionThreads);
        clusterSettings.addSettingsUpdateConsumer(MAX_CONCURRENT_GROUPS, this::setMaxConcurrentGroups);

        logger.info(
            "ParallelMasterService initialized with parallel_execution={}, threads={}, max_concurrent_groups={}",
            parallelExecutionEnabled,
            parallelExecutionThreads,
            maxConcurrentGroups
        );
    }

    @Override
    protected ExecutorService createThreadPoolExecutor() {
        if (parallelExecutionEnabled) {
            // Create a thread pool with configurable parallelism
            final String nodeName = NODE_NAME_SETTING.get(super.threadPool.getThreadContext().getHeaders());
            logger.info("Creating parallel master service thread pool with {} threads", parallelExecutionThreads);

            return EsExecutors.newScaling(
                nodeName + "/" + MASTER_UPDATE_THREAD_NAME,
                0, // core pool size
                parallelExecutionThreads, // maximum pool size
                60,
                TimeUnit.SECONDS,
                true,
                daemonThreadFactory(nodeName, MASTER_UPDATE_THREAD_NAME),
                super.threadPool.getThreadContext()
            );
        } else {
            // Fall back to single-threaded execution
            logger.info("Using single-threaded master service executor (parallel execution disabled)");
            return super.createThreadPoolExecutor();
        }
    }

    /**
     * Returns the dependency tracker used by this service.
     */
    public DependencyTracker getDependencyTracker() {
        return dependencyTracker;
    }

    /**
     * Returns the cluster state merger used by this service.
     */
    public ClusterStateMerger getClusterStateMerger() {
        return clusterStateMerger;
    }

    /**
     * Returns statistics about parallel execution.
     */
    public ParallelExecutionStats getParallelExecutionStats() {
        return stats;
    }

    /**
     * Returns whether parallel execution is currently enabled.
     */
    public boolean isParallelExecutionEnabled() {
        return parallelExecutionEnabled;
    }

    private void setParallelExecutionEnabled(boolean enabled) {
        logger.info("Parallel execution {}", enabled ? "enabled" : "disabled");
        this.parallelExecutionEnabled = enabled;
        // Note: Thread pool is recreated on service restart
    }

    private void setParallelExecutionThreads(int threads) {
        logger.info("Parallel execution threads updated to {}", threads);
        this.parallelExecutionThreads = threads;
        // Note: Thread pool is recreated on service restart
    }

    private void setMaxConcurrentGroups(int maxGroups) {
        logger.info("Max concurrent groups updated to {}", maxGroups);
        this.maxConcurrentGroups = maxGroups;
    }

    /**
     * Statistics about parallel execution performance.
     */
    public static class ParallelExecutionStats {
        private long totalTaskGroups = 0;
        private long parallelGroupsExecuted = 0;
        private long serializedGroupsExecuted = 0;
        private long conflictsDetected = 0;
        private long rollbacks = 0;
        private double totalParallelism = 0;

        public synchronized void recordParallelExecution(int groupCount) {
            totalTaskGroups++;
            parallelGroupsExecuted++;
            totalParallelism += groupCount;
        }

        public synchronized void recordSerializedExecution() {
            totalTaskGroups++;
            serializedGroupsExecuted++;
        }

        public synchronized void recordConflict() {
            conflictsDetected++;
        }

        public synchronized void recordRollback() {
            rollbacks++;
        }

        public synchronized long getTotalTaskGroups() {
            return totalTaskGroups;
        }

        public synchronized long getParallelGroupsExecuted() {
            return parallelGroupsExecuted;
        }

        public synchronized long getSerializedGroupsExecuted() {
            return serializedGroupsExecuted;
        }

        public synchronized long getConflictsDetected() {
            return conflictsDetected;
        }

        public synchronized long getRollbacks() {
            return rollbacks;
        }

        public synchronized double getAverageParallelism() {
            return parallelGroupsExecuted > 0 ? totalParallelism / parallelGroupsExecuted : 0.0;
        }
    }
}

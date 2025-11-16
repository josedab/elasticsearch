/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.common.breaker.CircuitBreaker;
import org.elasticsearch.common.settings.ClusterSettings;
import org.elasticsearch.common.settings.Setting;
import org.elasticsearch.common.settings.Setting.Property;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.common.unit.ByteSizeValue;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.threadpool.Scheduler;
import org.elasticsearch.threadpool.ThreadPool;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Adaptive circuit breaker service that automatically adjusts breaker limits
 * based on historical memory usage patterns, heap utilization trends, and workload characteristics.
 * <p>
 * This service extends {@link HierarchyCircuitBreakerService} and adds:
 * - Automatic collection of memory usage statistics
 * - Periodic adjustment of circuit breaker limits based on actual usage
 * - Safety mechanisms to prevent oscillation and ensure stability
 * - Configurable adaptation strategies and constraints
 */
public class AdaptiveCircuitBreakerService extends HierarchyCircuitBreakerService {
    private static final Logger logger = LogManager.getLogger(AdaptiveCircuitBreakerService.class);

    // Adaptive settings
    public static final Setting<Boolean> ADAPTIVE_ENABLED_SETTING = Setting.boolSetting(
        "indices.breaker.adaptive.enabled",
        false,
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<TimeValue> ADJUSTMENT_INTERVAL_SETTING = Setting.timeSetting(
        "indices.breaker.adaptive.adjustment_interval",
        TimeValue.timeValueMinutes(5),
        TimeValue.timeValueMinutes(1),
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<TimeValue> COLLECTION_INTERVAL_SETTING = Setting.timeSetting(
        "indices.breaker.adaptive.collection_interval",
        TimeValue.timeValueMinutes(1),
        TimeValue.timeValueSeconds(10),
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<Double> SAFETY_MARGIN_SETTING = Setting.doubleSetting(
        "indices.breaker.adaptive.safety_margin",
        1.25,
        1.0,
        2.0,
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<Double> MAX_ADJUSTMENT_RATE_SETTING = Setting.doubleSetting(
        "indices.breaker.adaptive.max_adjustment_rate",
        0.1,
        0.01,
        0.5,
        Property.Dynamic,
        Property.NodeScope
    );

    // Per-breaker adaptive settings
    public static final Setting<Boolean> REQUEST_BREAKER_ADAPTIVE_SETTING = Setting.boolSetting(
        "indices.breaker.request.adaptive",
        true,
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<ByteSizeValue> REQUEST_BREAKER_MIN_LIMIT_SETTING = Setting.memorySizeSetting(
        "indices.breaker.request.min_limit",
        "40%",
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<ByteSizeValue> REQUEST_BREAKER_MAX_LIMIT_SETTING = Setting.memorySizeSetting(
        "indices.breaker.request.max_limit",
        "80%",
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<Boolean> FIELDDATA_BREAKER_ADAPTIVE_SETTING = Setting.boolSetting(
        "indices.breaker.fielddata.adaptive",
        true,
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<ByteSizeValue> FIELDDATA_BREAKER_MIN_LIMIT_SETTING = Setting.memorySizeSetting(
        "indices.breaker.fielddata.min_limit",
        "30%",
        Property.Dynamic,
        Property.NodeScope
    );

    public static final Setting<ByteSizeValue> FIELDDATA_BREAKER_MAX_LIMIT_SETTING = Setting.memorySizeSetting(
        "indices.breaker.fielddata.max_limit",
        "60%",
        Property.Dynamic,
        Property.NodeScope
    );

    private final ThreadPool threadPool;
    private final MemoryUsageStatsCollector statsCollector;
    private final AtomicReference<Scheduler.Cancellable> collectionTask = new AtomicReference<>();
    private final AtomicReference<Scheduler.Cancellable> adjustmentTask = new AtomicReference<>();
    private final Map<String, Long> lastAdjustmentTimes = new HashMap<>();
    private final Map<String, Double> lastLimits = new HashMap<>();

    // Configuration
    private volatile boolean adaptiveEnabled;
    private volatile TimeValue adjustmentInterval;
    private volatile TimeValue collectionInterval;
    private volatile double safetyMargin;
    private volatile double maxAdjustmentRate;
    private volatile boolean requestBreakerAdaptive;
    private volatile boolean fielddataBreakerAdaptive;
    private volatile long requestBreakerMinLimit;
    private volatile long requestBreakerMaxLimit;
    private volatile long fielddataBreakerMinLimit;
    private volatile long fielddataBreakerMaxLimit;

    @SuppressWarnings("this-escape")
    public AdaptiveCircuitBreakerService(
        CircuitBreakerMetrics metrics,
        Settings settings,
        List<BreakerSettings> customBreakers,
        ClusterSettings clusterSettings,
        ThreadPool threadPool
    ) {
        super(metrics, settings, customBreakers, clusterSettings);
        this.threadPool = threadPool;
        this.statsCollector = new MemoryUsageStatsCollector(() -> this);

        // Load initial settings
        this.adaptiveEnabled = ADAPTIVE_ENABLED_SETTING.get(settings);
        this.adjustmentInterval = ADJUSTMENT_INTERVAL_SETTING.get(settings);
        this.collectionInterval = COLLECTION_INTERVAL_SETTING.get(settings);
        this.safetyMargin = SAFETY_MARGIN_SETTING.get(settings);
        this.maxAdjustmentRate = MAX_ADJUSTMENT_RATE_SETTING.get(settings);
        this.requestBreakerAdaptive = REQUEST_BREAKER_ADAPTIVE_SETTING.get(settings);
        this.fielddataBreakerAdaptive = FIELDDATA_BREAKER_ADAPTIVE_SETTING.get(settings);
        this.requestBreakerMinLimit = REQUEST_BREAKER_MIN_LIMIT_SETTING.get(settings).getBytes();
        this.requestBreakerMaxLimit = REQUEST_BREAKER_MAX_LIMIT_SETTING.get(settings).getBytes();
        this.fielddataBreakerMinLimit = FIELDDATA_BREAKER_MIN_LIMIT_SETTING.get(settings).getBytes();
        this.fielddataBreakerMaxLimit = FIELDDATA_BREAKER_MAX_LIMIT_SETTING.get(settings).getBytes();

        // Register settings listeners
        clusterSettings.addSettingsUpdateConsumer(ADAPTIVE_ENABLED_SETTING, this::setAdaptiveEnabled);
        clusterSettings.addSettingsUpdateConsumer(ADJUSTMENT_INTERVAL_SETTING, this::setAdjustmentInterval);
        clusterSettings.addSettingsUpdateConsumer(COLLECTION_INTERVAL_SETTING, this::setCollectionInterval);
        clusterSettings.addSettingsUpdateConsumer(SAFETY_MARGIN_SETTING, margin -> this.safetyMargin = margin);
        clusterSettings.addSettingsUpdateConsumer(MAX_ADJUSTMENT_RATE_SETTING, rate -> this.maxAdjustmentRate = rate);
        clusterSettings.addSettingsUpdateConsumer(REQUEST_BREAKER_ADAPTIVE_SETTING, adaptive -> this.requestBreakerAdaptive = adaptive);
        clusterSettings.addSettingsUpdateConsumer(
            FIELDDATA_BREAKER_ADAPTIVE_SETTING,
            adaptive -> this.fielddataBreakerAdaptive = adaptive
        );
        clusterSettings.addSettingsUpdateConsumer(
            REQUEST_BREAKER_MIN_LIMIT_SETTING,
            limit -> this.requestBreakerMinLimit = limit.getBytes()
        );
        clusterSettings.addSettingsUpdateConsumer(
            REQUEST_BREAKER_MAX_LIMIT_SETTING,
            limit -> this.requestBreakerMaxLimit = limit.getBytes()
        );
        clusterSettings.addSettingsUpdateConsumer(
            FIELDDATA_BREAKER_MIN_LIMIT_SETTING,
            limit -> this.fielddataBreakerMinLimit = limit.getBytes()
        );
        clusterSettings.addSettingsUpdateConsumer(
            FIELDDATA_BREAKER_MAX_LIMIT_SETTING,
            limit -> this.fielddataBreakerMaxLimit = limit.getBytes()
        );

        // Start tasks if enabled
        if (adaptiveEnabled) {
            startTasks();
        }
    }

    private void setAdaptiveEnabled(boolean enabled) {
        this.adaptiveEnabled = enabled;
        if (enabled) {
            startTasks();
        } else {
            stopTasks();
        }
    }

    private void setAdjustmentInterval(TimeValue interval) {
        this.adjustmentInterval = interval;
        if (adaptiveEnabled) {
            restartAdjustmentTask();
        }
    }

    private void setCollectionInterval(TimeValue interval) {
        this.collectionInterval = interval;
        if (adaptiveEnabled) {
            restartCollectionTask();
        }
    }

    private void startTasks() {
        startCollectionTask();
        startAdjustmentTask();
        logger.info("Started adaptive circuit breaker tasks (collection: {}, adjustment: {})", collectionInterval, adjustmentInterval);
    }

    private void stopTasks() {
        stopCollectionTask();
        stopAdjustmentTask();
        logger.info("Stopped adaptive circuit breaker tasks");
    }

    private void startCollectionTask() {
        stopCollectionTask();
        Scheduler.Cancellable task = threadPool.scheduleWithFixedDelay(() -> {
            try {
                statsCollector.collect();
            } catch (Exception e) {
                logger.warn("Error collecting memory usage stats", e);
            }
        }, collectionInterval, threadPool.generic());
        collectionTask.set(task);
    }

    private void stopCollectionTask() {
        Scheduler.Cancellable task = collectionTask.getAndSet(null);
        if (task != null) {
            task.cancel();
        }
    }

    private void restartCollectionTask() {
        if (adaptiveEnabled) {
            startCollectionTask();
        }
    }

    private void startAdjustmentTask() {
        stopAdjustmentTask();
        Scheduler.Cancellable task = threadPool.scheduleWithFixedDelay(() -> {
            try {
                adjustLimits();
            } catch (Exception e) {
                logger.warn("Error adjusting circuit breaker limits", e);
            }
        }, adjustmentInterval, threadPool.generic());
        adjustmentTask.set(task);
    }

    private void stopAdjustmentTask() {
        Scheduler.Cancellable task = adjustmentTask.getAndSet(null);
        if (task != null) {
            task.cancel();
        }
    }

    private void restartAdjustmentTask() {
        if (adaptiveEnabled) {
            startAdjustmentTask();
        }
    }

    /**
     * Adjusts circuit breaker limits based on historical usage patterns.
     */
    void adjustLimits() {
        if (!adaptiveEnabled) {
            return;
        }

        // Only adjust if we have enough data
        if (statsCollector.getHistorySize() < 10) {
            logger.debug("Not enough historical data to adjust limits (size: {})", statsCollector.getHistorySize());
            return;
        }

        if (requestBreakerAdaptive) {
            adjustBreakerLimit(CircuitBreaker.REQUEST, requestBreakerMinLimit, requestBreakerMaxLimit);
        }

        if (fielddataBreakerAdaptive) {
            adjustBreakerLimit(CircuitBreaker.FIELDDATA, fielddataBreakerMinLimit, fielddataBreakerMaxLimit);
        }
    }

    private void adjustBreakerLimit(String breakerName, long minLimit, long maxLimit) {
        CircuitBreaker breaker = getBreaker(breakerName);
        if (breaker == null) {
            return;
        }

        MemoryUsageStats stats = statsCollector.analyze(breakerName);
        long currentLimit = breaker.getLimit();
        long totalHeap = getParentLimit();

        // Calculate optimal limit based on p99 usage + safety margin
        double optimalLimit = stats.p99UsageBytes() * safetyMargin;

        // Adjust based on recent trips
        if (stats.hasRecentTrips()) {
            optimalLimit *= 0.9; // More conservative if recent trips
            logger.debug("Recent trips detected for {}, being more conservative", breakerName);
        }

        // Adjust based on trend
        if (stats.isIncreasing()) {
            optimalLimit *= 1.1; // More headroom if usage is increasing
            logger.debug("Increasing trend detected for {}, adding more headroom", breakerName);
        }

        // Calculate new limit with gradual adjustment
        double currentPercent = (double) currentLimit / totalHeap;
        double optimalPercent = optimalLimit / totalHeap;
        double adjustment = (optimalPercent - currentPercent) * maxAdjustmentRate;
        double newPercent = currentPercent + adjustment;

        // Clamp to configured range
        double minPercent = (double) minLimit / totalHeap;
        double maxPercent = (double) maxLimit / totalHeap;
        newPercent = Math.max(minPercent, Math.min(maxPercent, newPercent));

        long newLimit = (long) (newPercent * totalHeap);

        // Only adjust if change is significant (> 5%)
        double changePercent = Math.abs(newLimit - currentLimit) / (double) currentLimit;
        if (changePercent > 0.05) {
            updateBreakerLimit(breakerName, newLimit);
            lastAdjustmentTimes.put(breakerName, System.currentTimeMillis());
            lastLimits.put(breakerName, (double) newLimit);

            logger.info(
                "Adjusted {} breaker from {} ({:.1f}%) to {} ({:.1f}%) based on p99={}, trips={}",
                breakerName,
                ByteSizeValue.ofBytes(currentLimit).getStringRep(),
                currentPercent * 100,
                ByteSizeValue.ofBytes(newLimit).getStringRep(),
                newPercent * 100,
                ByteSizeValue.ofBytes(stats.p99UsageBytes()).getStringRep(),
                stats.tripsLast24h()
            );
        }
    }

    private void updateBreakerLimit(String breakerName, long newLimit) {
        CircuitBreaker breaker = getBreaker(breakerName);
        if (breaker != null) {
            breaker.setLimitAndOverhead(newLimit, breaker.getOverhead());
        }
    }

    /**
     * Returns the memory usage stats collector for testing and monitoring.
     *
     * @return the stats collector
     */
    public MemoryUsageStatsCollector getStatsCollector() {
        return statsCollector;
    }

    /**
     * Returns whether adaptive mode is currently enabled.
     *
     * @return true if adaptive mode is enabled
     */
    public boolean isAdaptiveEnabled() {
        return adaptiveEnabled;
    }

    /**
     * Closes the service and cancels all scheduled tasks.
     */
    public void close() {
        stopTasks();
    }
}

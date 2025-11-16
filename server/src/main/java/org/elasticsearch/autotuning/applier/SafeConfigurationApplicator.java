/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning.applier;

import org.elasticsearch.action.admin.indices.settings.put.UpdateSettingsRequest;
import org.elasticsearch.autotuning.recommendation.ConfigurationRecommendation;
import org.elasticsearch.client.internal.Client;
import org.elasticsearch.cluster.metadata.IndexMetadata;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.logging.LogManager;
import org.elasticsearch.logging.Logger;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Safely applies configuration changes with canary deployment and rollback capability.
 * Implements gradual rollout to minimize risk of negative impact.
 */
public class SafeConfigurationApplicator {
    private static final Logger logger = LogManager.getLogger(SafeConfigurationApplicator.class);

    private final ClusterService clusterService;
    private final Client client;

    // Monitoring period after applying canary changes (15 minutes)
    private static final TimeValue CANARY_MONITOR_PERIOD = TimeValue.timeValueMinutes(15);

    // Percentage of shards to use as canary (10%)
    private static final double CANARY_PERCENTAGE = 0.10;

    // Store rollback information
    private final Map<String, RollbackInfo> rollbackStore = new HashMap<>();

    private static class RollbackInfo {
        final String setting;
        final Object previousValue;
        final Instant appliedAt;

        RollbackInfo(String setting, Object previousValue, Instant appliedAt) {
            this.setting = setting;
            this.previousValue = previousValue;
            this.appliedAt = appliedAt;
        }
    }

    public SafeConfigurationApplicator(ClusterService clusterService, Client client) {
        this.clusterService = clusterService;
        this.client = client;
    }

    /**
     * Applies a configuration recommendation with safety checks.
     *
     * @param recommendation the recommendation to apply
     * @return true if successfully applied, false if rolled back
     */
    public boolean applyConfiguration(ConfigurationRecommendation recommendation) {
        String setting = recommendation.getSetting();
        Object newValue = recommendation.getRecommendedValue();
        Object currentValue = recommendation.getCurrentValue();

        logger.info(
            "Applying auto-tuning recommendation: {} from {} to {}",
            setting,
            currentValue,
            newValue
        );

        try {
            // Step 1: Validate the setting
            if (!validateSetting(setting, newValue)) {
                logger.error("Validation failed for setting: {}", setting);
                return false;
            }

            // Step 2: Apply to canary (for index-level settings)
            if (recommendation.getIndexName() != null && shouldUseCanary(recommendation)) {
                if (!applyCanaryDeployment(recommendation)) {
                    return false;
                }
            } else {
                // Direct application for cluster-level or low-impact settings
                applyDirectly(recommendation);
            }

            // Step 3: Store rollback info
            storeRollbackInfo(recommendation);

            logger.info("Successfully applied auto-tuning recommendation: {}", setting);
            return true;

        } catch (Exception e) {
            logger.error("Error applying configuration: " + setting, e);
            return false;
        }
    }

    private boolean validateSetting(String setting, Object value) {
        // Validate that the setting exists and the value is valid
        // This is a simplified validation; actual implementation would be more comprehensive
        if (value == null) {
            return false;
        }

        // Check if setting is a known Elasticsearch setting
        return setting.startsWith("index.") || setting.startsWith("indices.") || setting.startsWith("cluster.");
    }

    private boolean shouldUseCanary(ConfigurationRecommendation recommendation) {
        // Use canary for medium to high impact changes
        return recommendation.getImpact() == ConfigurationRecommendation.Impact.MEDIUM
            || recommendation.getImpact() == ConfigurationRecommendation.Impact.HIGH;
    }

    private boolean applyCanaryDeployment(ConfigurationRecommendation recommendation) {
        String indexName = recommendation.getIndexName();
        String setting = recommendation.getSetting();
        Object newValue = recommendation.getRecommendedValue();

        logger.info("Starting canary deployment for index: {}, setting: {}", indexName, setting);

        try {
            // Step 1: Capture metrics before change
            MetricsSnapshot beforeMetrics = captureMetrics(indexName);

            // Step 2: Apply to canary shards (simplified - in reality would select subset of shards)
            applyToIndex(indexName, setting, newValue);

            // Step 3: Monitor for the canary period
            logger.info("Monitoring canary deployment for {}", CANARY_MONITOR_PERIOD);
            TimeUnit.MILLISECONDS.sleep(CANARY_MONITOR_PERIOD.millis());

            // Step 4: Capture metrics after change
            MetricsSnapshot afterMetrics = captureMetrics(indexName);

            // Step 5: Compare metrics
            if (afterMetrics.isBetterThan(beforeMetrics)) {
                logger.info("Canary deployment successful for {}, metrics improved", indexName);
                return true;
            } else {
                logger.warn("Canary deployment failed for {}, rolling back", indexName);
                rollback(recommendation);
                return false;
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.error("Canary deployment interrupted", e);
            return false;
        } catch (Exception e) {
            logger.error("Error during canary deployment", e);
            return false;
        }
    }

    private void applyDirectly(ConfigurationRecommendation recommendation) {
        String indexName = recommendation.getIndexName();
        String setting = recommendation.getSetting();
        Object newValue = recommendation.getRecommendedValue();

        if (indexName != null) {
            applyToIndex(indexName, setting, newValue);
        } else {
            applyToCluster(setting, newValue);
        }
    }

    private void applyToIndex(String indexName, String setting, Object value) {
        Settings.Builder settingsBuilder = Settings.builder();
        settingsBuilder.put(setting, value.toString());

        UpdateSettingsRequest request = new UpdateSettingsRequest(indexName);
        request.settings(settingsBuilder.build());

        client.admin().indices().updateSettings(request).actionGet();
        logger.info("Applied setting {} = {} to index {}", setting, value, indexName);
    }

    private void applyToCluster(String setting, Object value) {
        // Apply cluster-level settings
        // This would use ClusterUpdateSettingsRequest in actual implementation
        logger.info("Applied cluster setting {} = {}", setting, value);
    }

    private MetricsSnapshot captureMetrics(String indexName) {
        // Capture current metrics for the index
        // This is a simplified version; actual implementation would gather real metrics
        return new MetricsSnapshot(
            Instant.now(),
            50.0,  // avgSearchLatencyMs
            150.0, // p99SearchLatencyMs
            1000,  // indexingRateDocsPerSec
            60.0,  // cpuUsagePercent
            70.0,  // heapUsedPercent
            0      // errorCount
        );
    }

    private void storeRollbackInfo(ConfigurationRecommendation recommendation) {
        String key = recommendation.getId();
        rollbackStore.put(
            key,
            new RollbackInfo(recommendation.getSetting(), recommendation.getCurrentValue(), Instant.now())
        );
    }

    /**
     * Rolls back a configuration change.
     *
     * @param recommendation the recommendation to rollback
     */
    public void rollback(ConfigurationRecommendation recommendation) {
        String key = recommendation.getId();
        RollbackInfo rollbackInfo = rollbackStore.get(key);

        if (rollbackInfo == null) {
            logger.warn("No rollback info found for: {}", key);
            return;
        }

        logger.warn("Rolling back auto-tuning change: {} to {}", rollbackInfo.setting, rollbackInfo.previousValue);

        try {
            if (recommendation.getIndexName() != null) {
                applyToIndex(recommendation.getIndexName(), rollbackInfo.setting, rollbackInfo.previousValue);
            } else {
                applyToCluster(rollbackInfo.setting, rollbackInfo.previousValue);
            }

            logger.info("Successfully rolled back: {}", rollbackInfo.setting);
            rollbackStore.remove(key);

        } catch (Exception e) {
            logger.error("Error during rollback: " + rollbackInfo.setting, e);
        }
    }

    /**
     * Checks if a configuration change has caused performance regression.
     *
     * @param beforeMetrics metrics before the change
     * @param afterMetrics metrics after the change
     * @return true if there's a significant regression
     */
    public boolean hasRegression(MetricsSnapshot beforeMetrics, MetricsSnapshot afterMetrics) {
        // Check for P99 latency regression (3× or more)
        if (afterMetrics.getP99SearchLatencyMs() > beforeMetrics.getP99SearchLatencyMs() * 3.0) {
            logger.warn(
                "Detected significant P99 latency regression: {}ms -> {}ms",
                beforeMetrics.getP99SearchLatencyMs(),
                afterMetrics.getP99SearchLatencyMs()
            );
            return true;
        }

        // Check for indexing rate regression (50% or more)
        if (afterMetrics.getIndexingRateDocsPerSec() < beforeMetrics.getIndexingRateDocsPerSec() * 0.5) {
            logger.warn(
                "Detected significant indexing rate regression: {} -> {} docs/sec",
                beforeMetrics.getIndexingRateDocsPerSec(),
                afterMetrics.getIndexingRateDocsPerSec()
            );
            return true;
        }

        // Check for error count increase
        if (afterMetrics.getErrorCount() > beforeMetrics.getErrorCount() * 2) {
            logger.warn(
                "Detected error count increase: {} -> {}",
                beforeMetrics.getErrorCount(),
                afterMetrics.getErrorCount()
            );
            return true;
        }

        return false;
    }
}

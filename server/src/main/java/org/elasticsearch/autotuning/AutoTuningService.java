/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning;

import org.elasticsearch.autotuning.applier.SafeConfigurationApplicator;
import org.elasticsearch.autotuning.recommendation.ConfigurationRecommendation;
import org.elasticsearch.autotuning.recommendation.RecommendationEngine;
import org.elasticsearch.client.internal.Client;
import org.elasticsearch.cluster.service.ClusterService;
import org.elasticsearch.common.component.AbstractLifecycleComponent;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.logging.LogManager;
import org.elasticsearch.logging.Logger;
import org.elasticsearch.threadpool.ThreadPool;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Main service coordinating the auto-tuning framework.
 * Manages metrics collection, recommendation generation, and safe application of changes.
 */
public class AutoTuningService extends AbstractLifecycleComponent {
    private static final Logger logger = LogManager.getLogger(AutoTuningService.class);

    private final ClusterService clusterService;
    private final Client client;
    private final ThreadPool threadPool;
    private final AutoTuningSettings settings;
    private final RecommendationEngine recommendationEngine;
    private final SafeConfigurationApplicator applicator;

    // Store current recommendations
    private final Map<String, ConfigurationRecommendation> pendingRecommendations = new ConcurrentHashMap<>();
    private final Map<String, ConfigurationRecommendation> appliedRecommendations = new ConcurrentHashMap<>();
    private final Map<String, ConfigurationRecommendation> rejectedRecommendations = new ConcurrentHashMap<>();

    // Statistics
    private int recommendationsGenerated = 0;
    private int recommendationsApplied = 0;
    private int recommendationsRejected = 0;
    private Instant learningSince = null;

    public AutoTuningService(
        Settings settings,
        ClusterService clusterService,
        Client client,
        ThreadPool threadPool
    ) {
        this.clusterService = clusterService;
        this.client = client;
        this.threadPool = threadPool;
        this.settings = new AutoTuningSettings(settings);
        this.recommendationEngine = new RecommendationEngine(clusterService);
        this.applicator = new SafeConfigurationApplicator(clusterService, client);
    }

    @Override
    protected void doStart() {
        if (!settings.isEnabled()) {
            logger.info("Auto-tuning is disabled");
            return;
        }

        logger.info("Starting auto-tuning service in mode: {}", settings.getMode());
        learningSince = Instant.now();

        // Schedule periodic recommendation generation (every hour)
        threadPool.scheduleWithFixedDelay(
            this::generateRecommendations,
            TimeValue.timeValueHours(1),
            ThreadPool.Names.GENERIC
        );

        logger.info("Auto-tuning service started");
    }

    @Override
    protected void doStop() {
        logger.info("Stopping auto-tuning service");
        // Cleanup would happen here
    }

    @Override
    protected void doClose() {
        // Close resources if needed
    }

    /**
     * Generates recommendations based on current metrics.
     */
    private void generateRecommendations() {
        if (!settings.isEnabled()) {
            return;
        }

        logger.debug("Generating auto-tuning recommendations");

        try {
            List<ConfigurationRecommendation> newRecommendations = new ArrayList<>();

            // TODO: Collect actual metrics and generate recommendations
            // This is a placeholder for the actual implementation
            // IndexMetrics metrics = metricsCollector.collect();
            // newRecommendations.addAll(recommendationEngine.generateIndexRecommendations(metrics, settings.getEnabledComponents()));

            // Store recommendations
            for (ConfigurationRecommendation rec : newRecommendations) {
                pendingRecommendations.put(rec.getId(), rec);
                recommendationsGenerated++;

                // Auto-apply if configured and recommendation allows it
                if (settings.getMode() == AutoTuningSettings.Mode.AUTO_APPLY && rec.isAutoApply()) {
                    applyRecommendation(rec.getId());
                }
            }

            logger.debug("Generated {} recommendations", newRecommendations.size());

        } catch (Exception e) {
            logger.error("Error generating recommendations", e);
        }
    }

    /**
     * Applies a recommendation by ID.
     *
     * @param recommendationId the recommendation ID
     * @return true if successfully applied
     */
    public boolean applyRecommendation(String recommendationId) {
        ConfigurationRecommendation recommendation = pendingRecommendations.get(recommendationId);

        if (recommendation == null) {
            logger.warn("Recommendation not found: {}", recommendationId);
            return false;
        }

        // Check if still in learning period
        if (!hasFinishedLearning() && !settings.isAggressive()) {
            logger.info("Still in learning period, deferring application of recommendation: {}", recommendationId);
            return false;
        }

        logger.info("Applying recommendation: {}", recommendationId);

        boolean success = applicator.applyConfiguration(recommendation);

        if (success) {
            pendingRecommendations.remove(recommendationId);
            appliedRecommendations.put(recommendationId, recommendation);
            recommendationsApplied++;
            logger.info("Successfully applied recommendation: {}", recommendationId);
        } else {
            rejectedRecommendations.put(recommendationId, recommendation);
            recommendationsRejected++;
            logger.warn("Failed to apply recommendation: {}", recommendationId);
        }

        return success;
    }

    /**
     * Rejects a recommendation by ID.
     *
     * @param recommendationId the recommendation ID
     */
    public void rejectRecommendation(String recommendationId) {
        ConfigurationRecommendation recommendation = pendingRecommendations.remove(recommendationId);

        if (recommendation != null) {
            rejectedRecommendations.put(recommendationId, recommendation);
            recommendationsRejected++;
            logger.info("Rejected recommendation: {}", recommendationId);
        }
    }

    /**
     * Gets all pending recommendations.
     *
     * @return list of pending recommendations
     */
    public List<ConfigurationRecommendation> getPendingRecommendations() {
        return new ArrayList<>(pendingRecommendations.values());
    }

    /**
     * Gets the auto-tuning status.
     *
     * @return status information
     */
    public AutoTuningStatus getStatus() {
        return new AutoTuningStatus(
            settings.isEnabled(),
            settings.getMode(),
            learningSince,
            hasFinishedLearning(),
            recommendationsGenerated,
            recommendationsApplied,
            recommendationsRejected,
            pendingRecommendations.size()
        );
    }

    private boolean hasFinishedLearning() {
        if (learningSince == null) {
            return false;
        }
        long learningMillis = Instant.now().toEpochMilli() - learningSince.toEpochMilli();
        return learningMillis >= settings.getLearnPeriod().millis();
    }

    /**
     * Status information for the auto-tuning service.
     */
    public static class AutoTuningStatus {
        public final boolean enabled;
        public final AutoTuningSettings.Mode mode;
        public final Instant learningSince;
        public final boolean learningComplete;
        public final int recommendationsGenerated;
        public final int recommendationsApplied;
        public final int recommendationsRejected;
        public final int pendingRecommendations;

        public AutoTuningStatus(
            boolean enabled,
            AutoTuningSettings.Mode mode,
            Instant learningSince,
            boolean learningComplete,
            int recommendationsGenerated,
            int recommendationsApplied,
            int recommendationsRejected,
            int pendingRecommendations
        ) {
            this.enabled = enabled;
            this.mode = mode;
            this.learningSince = learningSince;
            this.learningComplete = learningComplete;
            this.recommendationsGenerated = recommendationsGenerated;
            this.recommendationsApplied = recommendationsApplied;
            this.recommendationsRejected = recommendationsRejected;
            this.pendingRecommendations = pendingRecommendations;
        }
    }
}

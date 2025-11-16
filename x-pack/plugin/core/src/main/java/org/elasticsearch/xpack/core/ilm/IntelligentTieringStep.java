/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.action.ActionListener;
import org.elasticsearch.action.admin.indices.settings.put.UpdateSettingsRequest;
import org.elasticsearch.client.internal.Client;
import org.elasticsearch.cluster.ClusterStateObserver;
import org.elasticsearch.cluster.ProjectState;
import org.elasticsearch.cluster.metadata.IndexMetadata;
import org.elasticsearch.cluster.routing.allocation.DataTier;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IndexAccessTracker.AccessMetrics;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IntelligentTieringService;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IntelligentTieringService.TierMigrationRecommendation;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IntelligentTieringSettings;

import java.time.Instant;
import java.util.Optional;

import static org.elasticsearch.cluster.routing.allocation.DataTier.getPreferredTiersConfigurationSettings;

/**
 * Step that evaluates access patterns and migrates indices to the optimal tier.
 */
public class IntelligentTieringStep extends AsyncActionStep {
    public static final String NAME = "intelligent-tiering";
    private static final Logger logger = LogManager.getLogger(IntelligentTieringStep.class);

    public IntelligentTieringStep(StepKey key, StepKey nextStepKey, Client client) {
        super(key, nextStepKey, client);
    }

    @Override
    public boolean isRetryable() {
        return true;
    }

    @Override
    public void performAction(
        IndexMetadata indexMetadata,
        ProjectState currentState,
        ClusterStateObserver observer,
        ActionListener<Void> listener
    ) {
        String indexName = indexMetadata.getIndex().getName();

        // Check if intelligent tiering is enabled for this index
        boolean enabled = indexMetadata.getSettings()
            .getAsBoolean(IntelligentTieringSettings.INDEX_INTELLIGENT_TIERING_ENABLED_SETTING.getKey(), false);

        if (!enabled) {
            logger.debug("Intelligent tiering not enabled for index [{}], skipping evaluation", indexName);
            listener.onResponse(null);
            return;
        }

        // TODO: In a real implementation, these metrics would be collected from index statistics
        // For now, we'll create a placeholder to demonstrate the integration
        AccessMetrics metrics = createMockAccessMetrics(indexMetadata);

        // Create intelligent tiering settings from cluster state
        boolean clusterEnabled = currentState.metadata()
            .settings()
            .getAsBoolean(IntelligentTieringSettings.CLUSTER_INTELLIGENT_TIERING_ENABLED_SETTING.getKey(), false);

        if (!clusterEnabled) {
            logger.debug("Intelligent tiering not enabled at cluster level, skipping evaluation for index [{}]", indexName);
            listener.onResponse(null);
            return;
        }

        TimeValue evaluationInterval = IntelligentTieringSettings.CLUSTER_INTELLIGENT_TIERING_EVALUATION_INTERVAL_SETTING.get(
            currentState.metadata().settings()
        );

        int minObservationDays = IntelligentTieringSettings.CLUSTER_INTELLIGENT_TIERING_MIN_OBSERVATION_DAYS_SETTING.get(
            currentState.metadata().settings()
        );

        IntelligentTieringSettings settings = new IntelligentTieringSettings(clusterEnabled, evaluationInterval, minObservationDays);

        IntelligentTieringService service = new IntelligentTieringService(settings);

        // Evaluate tier migration
        Optional<TierMigrationRecommendation> recommendation = service.evaluateTierMigration(
            indexMetadata.getIndex(),
            indexMetadata,
            metrics
        );

        if (recommendation.isPresent()) {
            TierMigrationRecommendation rec = recommendation.get();
            logger.info(
                "Migrating index [{}] from tier [{}] to tier [{}] based on access pattern [{}]",
                indexName,
                rec.getCurrentTier().name(),
                rec.getRecommendedTier().name(),
                rec.getAccessHeat()
            );

            // Update the tier preference setting
            String targetTier = getTierName(rec.getRecommendedTier());
            Settings tierSettings = getPreferredTiersConfigurationSettings(targetTier);

            UpdateSettingsRequest updateSettingsRequest = new UpdateSettingsRequest(indexName).masterNodeTimeout(TimeValue.MAX_VALUE)
                .settings(tierSettings);

            getClient(currentState.projectId()).admin()
                .indices()
                .updateSettings(updateSettingsRequest, listener.delegateFailureAndWrap((l, r) -> {
                    logger.info("Successfully migrated index [{}] to tier [{}]", indexName, targetTier);
                    l.onResponse(null);
                }));
        } else {
            logger.debug("No tier migration recommended for index [{}]", indexName);
            listener.onResponse(null);
        }
    }

    /**
     * Creates mock access metrics for demonstration purposes.
     * In a real implementation, this would query actual index statistics.
     */
    private AccessMetrics createMockAccessMetrics(IndexMetadata indexMetadata) {
        // This is a placeholder. In production, we would:
        // 1. Query index stats API for search metrics
        // 2. Retrieve historical access data from monitoring indices
        // 3. Calculate aggregated metrics over 24h, 7d, and 30d windows

        return new AccessMetrics(
            indexMetadata.getIndex().getName(),
            Instant.now(),
            0, // queryCount24h - would be derived from index stats
            0, // queryCount7d - would be derived from monitoring data
            0, // queryCount30d - would be derived from monitoring data
            0.0, // avgQueryLatency - would be derived from index stats
            0, // bytesScanned - would be derived from index stats
            7, // observationDays - would track how long we've been monitoring
            indexMetadata.getStats().getTotalDataSetSize().getBytes() // actual index size
        );
    }

    /**
     * Converts DataTier enum to tier name string.
     */
    private String getTierName(DataTier tier) {
        return switch (tier) {
            case DATA_HOT -> "data_hot";
            case DATA_WARM -> "data_warm";
            case DATA_COLD -> "data_cold";
            case DATA_FROZEN -> "data_frozen";
            default -> "data_content";
        };
    }
}

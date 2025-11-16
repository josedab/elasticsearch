/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm.intelligenttiering;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.cluster.metadata.IndexMetadata;
import org.elasticsearch.cluster.routing.allocation.DataTier;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.core.TimeValue;
import org.elasticsearch.index.Index;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IndexAccessTracker.AccessHeat;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IndexAccessTracker.AccessMetrics;

import java.util.List;
import java.util.Optional;

/**
 * Service responsible for evaluating and executing intelligent tier migrations
 * based on actual access patterns rather than fixed age-based rules.
 */
public class IntelligentTieringService {

    private static final Logger logger = LogManager.getLogger(IntelligentTieringService.class);

    // Cost per GB per month for each tier (in dollars)
    private static final double COST_HOT = 0.10;
    private static final double COST_WARM = 0.08;
    private static final double COST_COLD = 0.023;
    private static final double COST_FROZEN = 0.004;

    // Migration cost per GB (one-time cost in dollars)
    private static final double MIGRATION_COST_PER_GB = 0.001;

    private final IntelligentTieringSettings settings;

    public IntelligentTieringService(IntelligentTieringSettings settings) {
        this.settings = settings;
    }

    /**
     * Evaluates whether an index should be migrated to a different tier
     * based on its access patterns.
     *
     * @param index the index to evaluate
     * @param indexMetadata the index metadata
     * @param metrics the access metrics for the index
     * @return an optional migration recommendation
     */
    public Optional<TierMigrationRecommendation> evaluateTierMigration(
        Index index,
        IndexMetadata indexMetadata,
        AccessMetrics metrics
    ) {
        if (!isIntelligentTieringEnabled(indexMetadata)) {
            return Optional.empty();
        }

        AccessHeat currentHeat = metrics.calculateHeat();
        DataTier currentTier = getCurrentTier(indexMetadata);
        DataTier recommendedTier = mapHeatToTier(currentHeat, indexMetadata);

        if (shouldMigrate(currentTier, recommendedTier, metrics, indexMetadata)) {
            long migrationCostEstimate = estimateMigrationCost(metrics.getIndexSize());
            long monthlySavings = calculateSavings(currentTier, recommendedTier, metrics.getIndexSize());

            logger.info(
                "Recommending migration for index [{}] from tier [{}] to tier [{}]. "
                    + "Access heat: [{}], Monthly savings: [{}], Migration cost: [{}]",
                index.getName(),
                currentTier.name(),
                recommendedTier.name(),
                currentHeat,
                monthlySavings,
                migrationCostEstimate
            );

            return Optional.of(
                new TierMigrationRecommendation(
                    index.getName(),
                    currentTier,
                    recommendedTier,
                    currentHeat,
                    migrationCostEstimate,
                    monthlySavings
                )
            );
        }

        return Optional.empty();
    }

    /**
     * Determines if migration should occur based on current and recommended tiers.
     *
     * @param current the current tier
     * @param recommended the recommended tier
     * @param metrics the access metrics
     * @param indexMetadata the index metadata
     * @return true if migration should occur
     */
    private boolean shouldMigrate(
        DataTier current,
        DataTier recommended,
        AccessMetrics metrics,
        IndexMetadata indexMetadata
    ) {
        // Don't migrate if tiers are the same
        if (current == recommended) {
            return false;
        }

        // Don't migrate for small differences (only migrate if at least 2 tiers apart)
        int tierDistance = Math.abs(getTierOrder(current) - getTierOrder(recommended));
        if (tierDistance < 2) {
            return false;
        }

        // Require sustained pattern (not one-off spike)
        long minObservationDays = getMinObservationDays(indexMetadata);
        if (metrics.getObservationDays() < minObservationDays) {
            logger.debug(
                "Skipping migration for index [{}]: insufficient observation period ({} < {} days)",
                metrics.getIndexName(),
                metrics.getObservationDays(),
                minObservationDays
            );
            return false;
        }

        // Consider migration cost vs benefit if cost-aware mode is enabled
        if (isCostAwareEnabled(indexMetadata)) {
            long migrationCost = estimateMigrationCost(metrics.getIndexSize());
            long monthlySavings = calculateSavings(current, recommended, metrics.getIndexSize());

            // ROI: savings must exceed migration cost within 30 days
            boolean costEffective = monthlySavings > migrationCost;
            if (!costEffective) {
                logger.debug(
                    "Skipping migration for index [{}]: not cost effective (savings: {}, cost: {})",
                    metrics.getIndexName(),
                    monthlySavings,
                    migrationCost
                );
            }
            return costEffective;
        }

        return true;
    }

    /**
     * Maps access heat to an appropriate data tier, respecting minimum tier constraints.
     *
     * @param heat the access heat level
     * @param indexMetadata the index metadata
     * @return the recommended data tier
     */
    private DataTier mapHeatToTier(AccessHeat heat, IndexMetadata indexMetadata) {
        DataTier recommended = switch (heat) {
            case HOT -> DataTier.DATA_HOT;
            case WARM -> DataTier.DATA_WARM;
            case COLD -> DataTier.DATA_COLD;
            case FROZEN -> DataTier.DATA_FROZEN;
        };

        // Respect minimum tier setting
        DataTier minTier = getMinimumTier(indexMetadata);
        if (getTierOrder(recommended) > getTierOrder(minTier)) {
            return minTier;
        }

        return recommended;
    }

    /**
     * Gets the current tier for an index from its metadata.
     *
     * @param indexMetadata the index metadata
     * @return the current data tier
     */
    private DataTier getCurrentTier(IndexMetadata indexMetadata) {
        String tierPreference = DataTier.TIER_PREFERENCE_SETTING.get(indexMetadata.getSettings());
        if (tierPreference == null || tierPreference.isEmpty()) {
            return DataTier.DATA_CONTENT;
        }

        String[] tiers = tierPreference.split(",");
        String primaryTier = tiers[0].trim();

        return switch (primaryTier) {
            case DataTier.DATA_HOT -> DataTier.DATA_HOT;
            case DataTier.DATA_WARM -> DataTier.DATA_WARM;
            case DataTier.DATA_COLD -> DataTier.DATA_COLD;
            case DataTier.DATA_FROZEN -> DataTier.DATA_FROZEN;
            default -> DataTier.DATA_CONTENT;
        };
    }

    /**
     * Estimates the one-time cost of migrating an index between tiers.
     *
     * @param indexSizeBytes the size of the index in bytes
     * @return the estimated migration cost in cents
     */
    private long estimateMigrationCost(long indexSizeBytes) {
        double sizeGB = indexSizeBytes / (1024.0 * 1024.0 * 1024.0);
        double costDollars = sizeGB * MIGRATION_COST_PER_GB;
        return Math.round(costDollars * 100); // Convert to cents
    }

    /**
     * Calculates the monthly savings from migrating between tiers.
     *
     * @param currentTier the current tier
     * @param newTier the target tier
     * @param indexSizeBytes the size of the index in bytes
     * @return the monthly savings in cents (positive if saving money)
     */
    private long calculateSavings(DataTier currentTier, DataTier newTier, long indexSizeBytes) {
        double sizeGB = indexSizeBytes / (1024.0 * 1024.0 * 1024.0);
        double currentCost = getTierCost(currentTier) * sizeGB;
        double newCost = getTierCost(newTier) * sizeGB;
        double savingsDollars = currentCost - newCost;
        return Math.round(savingsDollars * 100); // Convert to cents
    }

    /**
     * Gets the monthly cost per GB for a given tier.
     *
     * @param tier the data tier
     * @return the cost in dollars per GB per month
     */
    private double getTierCost(DataTier tier) {
        return switch (tier) {
            case DATA_HOT -> COST_HOT;
            case DATA_WARM -> COST_WARM;
            case DATA_COLD -> COST_COLD;
            case DATA_FROZEN -> COST_FROZEN;
            default -> COST_HOT; // Default to hot tier cost
        };
    }

    /**
     * Gets the ordinal position of a tier (lower is hotter/more expensive).
     *
     * @param tier the data tier
     * @return the tier order
     */
    private int getTierOrder(DataTier tier) {
        return switch (tier) {
            case DATA_HOT -> 0;
            case DATA_WARM -> 1;
            case DATA_COLD -> 2;
            case DATA_FROZEN -> 3;
            default -> 0;
        };
    }

    /**
     * Checks if intelligent tiering is enabled for an index.
     *
     * @param indexMetadata the index metadata
     * @return true if enabled
     */
    private boolean isIntelligentTieringEnabled(IndexMetadata indexMetadata) {
        return indexMetadata.getSettings()
            .getAsBoolean(IntelligentTieringSettings.INDEX_INTELLIGENT_TIERING_ENABLED_SETTING.getKey(), false);
    }

    /**
     * Checks if cost-aware mode is enabled for an index.
     *
     * @param indexMetadata the index metadata
     * @return true if cost-aware mode is enabled
     */
    private boolean isCostAwareEnabled(IndexMetadata indexMetadata) {
        return indexMetadata.getSettings()
            .getAsBoolean(IntelligentTieringSettings.INDEX_INTELLIGENT_TIERING_COST_AWARE_SETTING.getKey(), true);
    }

    /**
     * Gets the minimum observation days setting for an index.
     *
     * @param indexMetadata the index metadata
     * @return the minimum observation days
     */
    private long getMinObservationDays(IndexMetadata indexMetadata) {
        return settings.getMinObservationDays();
    }

    /**
     * Gets the minimum tier setting for an index.
     *
     * @param indexMetadata the index metadata
     * @return the minimum data tier
     */
    private DataTier getMinimumTier(IndexMetadata indexMetadata) {
        String minTierSetting = indexMetadata.getSettings()
            .get(IntelligentTieringSettings.INDEX_INTELLIGENT_TIERING_MIN_TIER_SETTING.getKey(), "");

        return switch (minTierSetting) {
            case "hot" -> DataTier.DATA_HOT;
            case "warm" -> DataTier.DATA_WARM;
            case "cold" -> DataTier.DATA_COLD;
            case "frozen" -> DataTier.DATA_FROZEN;
            default -> DataTier.DATA_FROZEN; // No minimum restriction
        };
    }

    /**
     * Represents a recommendation to migrate an index to a different tier.
     */
    public static class TierMigrationRecommendation {
        private final String indexName;
        private final DataTier currentTier;
        private final DataTier recommendedTier;
        private final AccessHeat accessHeat;
        private final long migrationCost;
        private final long monthlySavings;

        public TierMigrationRecommendation(
            String indexName,
            DataTier currentTier,
            DataTier recommendedTier,
            AccessHeat accessHeat,
            long migrationCost,
            long monthlySavings
        ) {
            this.indexName = indexName;
            this.currentTier = currentTier;
            this.recommendedTier = recommendedTier;
            this.accessHeat = accessHeat;
            this.migrationCost = migrationCost;
            this.monthlySavings = monthlySavings;
        }

        public String getIndexName() {
            return indexName;
        }

        public DataTier getCurrentTier() {
            return currentTier;
        }

        public DataTier getRecommendedTier() {
            return recommendedTier;
        }

        public AccessHeat getAccessHeat() {
            return accessHeat;
        }

        public long getMigrationCost() {
            return migrationCost;
        }

        public long getMonthlySavings() {
            return monthlySavings;
        }
    }
}

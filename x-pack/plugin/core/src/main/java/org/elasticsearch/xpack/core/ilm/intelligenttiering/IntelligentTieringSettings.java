/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm.intelligenttiering;

import org.elasticsearch.common.settings.Setting;
import org.elasticsearch.common.settings.Setting.Property;
import org.elasticsearch.core.TimeValue;

import java.util.Arrays;
import java.util.List;

/**
 * Settings for intelligent storage tiering with automatic migration.
 */
public class IntelligentTieringSettings {

    /**
     * Cluster-level settings
     */

    // Enable/disable intelligent tiering globally
    public static final Setting<Boolean> CLUSTER_INTELLIGENT_TIERING_ENABLED_SETTING = Setting.boolSetting(
        "cluster.intelligent_tiering.enabled",
        false,
        Property.Dynamic,
        Property.NodeScope
    );

    // Interval for evaluating tier migrations
    public static final Setting<TimeValue> CLUSTER_INTELLIGENT_TIERING_EVALUATION_INTERVAL_SETTING = Setting.timeSetting(
        "cluster.intelligent_tiering.evaluation_interval",
        TimeValue.timeValueHours(6),
        TimeValue.timeValueMinutes(1),
        TimeValue.timeValueHours(24),
        Property.Dynamic,
        Property.NodeScope
    );

    // Minimum observation period before making migration decisions
    public static final Setting<Integer> CLUSTER_INTELLIGENT_TIERING_MIN_OBSERVATION_DAYS_SETTING = Setting.intSetting(
        "cluster.intelligent_tiering.min_observation_days",
        7,
        1,
        365,
        Property.Dynamic,
        Property.NodeScope
    );

    /**
     * Index-level settings
     */

    // Enable/disable intelligent tiering per index
    public static final Setting<Boolean> INDEX_INTELLIGENT_TIERING_ENABLED_SETTING = Setting.boolSetting(
        "index.intelligent_tiering.enabled",
        false,
        Property.Dynamic,
        Property.IndexScope
    );

    // Query count threshold for HOT tier (queries per day)
    public static final Setting<Integer> INDEX_INTELLIGENT_TIERING_HOT_QUERIES_PER_DAY_SETTING = Setting.intSetting(
        "index.intelligent_tiering.heat_thresholds.hot_queries_per_day",
        50,
        0,
        Integer.MAX_VALUE,
        Property.Dynamic,
        Property.IndexScope
    );

    // Query count threshold for WARM tier (queries per week)
    public static final Setting<Integer> INDEX_INTELLIGENT_TIERING_WARM_QUERIES_PER_WEEK_SETTING = Setting.intSetting(
        "index.intelligent_tiering.heat_thresholds.warm_queries_per_week",
        20,
        0,
        Integer.MAX_VALUE,
        Property.Dynamic,
        Property.IndexScope
    );

    // Query count threshold for COLD tier (queries per month)
    public static final Setting<Integer> INDEX_INTELLIGENT_TIERING_COLD_QUERIES_PER_MONTH_SETTING = Setting.intSetting(
        "index.intelligent_tiering.heat_thresholds.cold_queries_per_month",
        5,
        0,
        Integer.MAX_VALUE,
        Property.Dynamic,
        Property.IndexScope
    );

    // Enable cost-aware migration decisions
    public static final Setting<Boolean> INDEX_INTELLIGENT_TIERING_COST_AWARE_SETTING = Setting.boolSetting(
        "index.intelligent_tiering.cost_aware",
        true,
        Property.Dynamic,
        Property.IndexScope
    );

    // Minimum tier constraint (index won't move below this tier)
    public static final Setting<String> INDEX_INTELLIGENT_TIERING_MIN_TIER_SETTING = new Setting<>(
        "index.intelligent_tiering.min_tier",
        "",
        (s) -> s,
        value -> {
            if (!value.isEmpty() && !Arrays.asList("hot", "warm", "cold", "frozen").contains(value)) {
                throw new IllegalArgumentException(
                    "Invalid value for index.intelligent_tiering.min_tier: " + value + ". Must be one of: hot, warm, cold, frozen"
                );
            }
        },
        Property.Dynamic,
        Property.IndexScope
    );

    private final boolean enabled;
    private final TimeValue evaluationInterval;
    private final int minObservationDays;

    public IntelligentTieringSettings(boolean enabled, TimeValue evaluationInterval, int minObservationDays) {
        this.enabled = enabled;
        this.evaluationInterval = evaluationInterval;
        this.minObservationDays = minObservationDays;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public TimeValue getEvaluationInterval() {
        return evaluationInterval;
    }

    public long getMinObservationDays() {
        return minObservationDays;
    }

    /**
     * Returns all cluster-level settings for intelligent tiering.
     */
    public static List<Setting<?>> getClusterSettings() {
        return Arrays.asList(
            CLUSTER_INTELLIGENT_TIERING_ENABLED_SETTING,
            CLUSTER_INTELLIGENT_TIERING_EVALUATION_INTERVAL_SETTING,
            CLUSTER_INTELLIGENT_TIERING_MIN_OBSERVATION_DAYS_SETTING
        );
    }

    /**
     * Returns all index-level settings for intelligent tiering.
     */
    public static List<Setting<?>> getIndexSettings() {
        return Arrays.asList(
            INDEX_INTELLIGENT_TIERING_ENABLED_SETTING,
            INDEX_INTELLIGENT_TIERING_HOT_QUERIES_PER_DAY_SETTING,
            INDEX_INTELLIGENT_TIERING_WARM_QUERIES_PER_WEEK_SETTING,
            INDEX_INTELLIGENT_TIERING_COLD_QUERIES_PER_MONTH_SETTING,
            INDEX_INTELLIGENT_TIERING_COST_AWARE_SETTING,
            INDEX_INTELLIGENT_TIERING_MIN_TIER_SETTING
        );
    }
}

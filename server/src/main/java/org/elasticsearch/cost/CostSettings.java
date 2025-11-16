/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost;

import org.elasticsearch.common.settings.Setting;
import org.elasticsearch.common.settings.Setting.Property;

import java.util.Arrays;
import java.util.List;

/**
 * Settings for cost tracking and chargeback.
 */
public class CostSettings {

    /**
     * Index-level settings for cost attribution.
     */
    public static final Setting<String> INDEX_COST_CENTER = Setting.simpleString(
        "index.cost.center",
        Property.IndexScope,
        Property.Dynamic
    );

    public static final Setting<String> INDEX_COST_APPLICATION = Setting.simpleString(
        "index.cost.application",
        Property.IndexScope,
        Property.Dynamic
    );

    public static final Setting<String> INDEX_COST_OWNER = Setting.simpleString(
        "index.cost.owner",
        Property.IndexScope,
        Property.Dynamic
    );

    public static final Setting<String> INDEX_COST_ENVIRONMENT = Setting.simpleString(
        "index.cost.environment",
        "production",
        Property.IndexScope,
        Property.Dynamic
    );

    /**
     * Cluster-level settings for cost tracking.
     */
    public static final Setting<Boolean> COST_TRACKING_ENABLED = Setting.boolSetting(
        "cost.tracking.enabled",
        true,
        Property.NodeScope,
        Property.Dynamic
    );

    public static final Setting<Double> COST_RATE_STORAGE_PER_GB_MONTH = Setting.doubleSetting(
        "cost.rate.storage_per_gb_month",
        0.10,
        0.0,
        Property.NodeScope,
        Property.Dynamic
    );

    public static final Setting<Double> COST_RATE_CPU_PER_HOUR = Setting.doubleSetting(
        "cost.rate.cpu_per_hour",
        0.05,
        0.0,
        Property.NodeScope,
        Property.Dynamic
    );

    public static final Setting<Double> COST_RATE_MEMORY_PER_GB_HOUR = Setting.doubleSetting(
        "cost.rate.memory_per_gb_hour",
        0.01,
        0.0,
        Property.NodeScope,
        Property.Dynamic
    );

    public static final Setting<Double> COST_RATE_NETWORK_PER_GB = Setting.doubleSetting(
        "cost.rate.network_per_gb",
        0.09,
        0.0,
        Property.NodeScope,
        Property.Dynamic
    );

    /**
     * Get all index-scoped settings.
     */
    public static List<Setting<?>> getIndexSettings() {
        return Arrays.asList(
            INDEX_COST_CENTER,
            INDEX_COST_APPLICATION,
            INDEX_COST_OWNER,
            INDEX_COST_ENVIRONMENT
        );
    }

    /**
     * Get all node-scoped settings.
     */
    public static List<Setting<?>> getNodeSettings() {
        return Arrays.asList(
            COST_TRACKING_ENABLED,
            COST_RATE_STORAGE_PER_GB_MONTH,
            COST_RATE_CPU_PER_HOUR,
            COST_RATE_MEMORY_PER_GB_HOUR,
            COST_RATE_NETWORK_PER_GB
        );
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.autotuning;

import org.elasticsearch.common.settings.Setting;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.core.TimeValue;

import java.util.Arrays;
import java.util.List;

/**
 * Settings for the auto-tuning framework.
 * Defines cluster and index-level settings for controlling auto-tuning behavior.
 */
public class AutoTuningSettings {

    /**
     * Enable/disable auto-tuning at the cluster level
     */
    public static final Setting<Boolean> AUTO_TUNING_ENABLED = Setting.boolSetting(
        "cluster.auto_tuning.enabled",
        false,
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    /**
     * Auto-tuning mode: advisory (recommend only), auto_apply (apply automatically), manual
     */
    public static final Setting<String> AUTO_TUNING_MODE = Setting.simpleString(
        "cluster.auto_tuning.mode",
        "advisory",
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    /**
     * Aggressive mode (more willing to make changes)
     */
    public static final Setting<Boolean> AUTO_TUNING_AGGRESSIVE = Setting.boolSetting(
        "cluster.auto_tuning.aggressive",
        false,
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    /**
     * Learning period before applying recommendations (default: 7 days)
     */
    public static final Setting<TimeValue> AUTO_TUNING_LEARN_PERIOD = Setting.timeSetting(
        "cluster.auto_tuning.learn_period",
        TimeValue.timeValueDays(7),
        TimeValue.timeValueHours(1),
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    /**
     * Components enabled for auto-tuning (comma-separated list)
     */
    public static final Setting<List<String>> AUTO_TUNING_COMPONENTS = Setting.listSetting(
        "cluster.auto_tuning.components",
        Arrays.asList("shards", "replicas", "refresh_interval", "circuit_breakers"),
        s -> s,
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    /**
     * Workload profile for the cluster (logs, search, analytics, vector_search, mixed)
     */
    public static final Setting<String> CLUSTER_WORKLOAD_PROFILE = Setting.simpleString(
        "cluster.workload_profile",
        "mixed",
        Setting.Property.Dynamic,
        Setting.Property.NodeScope
    );

    // Index-level settings

    /**
     * Enable/disable auto-tuning for a specific index
     */
    public static final Setting<Boolean> INDEX_AUTO_TUNING_ENABLED = Setting.boolSetting(
        "index.auto_tuning.enabled",
        true,
        Setting.Property.Dynamic,
        Setting.Property.IndexScope
    );

    /**
     * Auto-tuning target for the index (latency, throughput, balanced)
     */
    public static final Setting<String> INDEX_AUTO_TUNING_TARGET = Setting.simpleString(
        "index.auto_tuning.target",
        "balanced",
        Setting.Property.Dynamic,
        Setting.Property.IndexScope
    );

    /**
     * Aggressive mode for the index
     */
    public static final Setting<Boolean> INDEX_AUTO_TUNING_AGGRESSIVE = Setting.boolSetting(
        "index.auto_tuning.aggressive",
        false,
        Setting.Property.Dynamic,
        Setting.Property.IndexScope
    );

    /**
     * Components to exclude from auto-tuning for this index
     */
    public static final Setting<List<String>> INDEX_AUTO_TUNING_EXCLUDE = Setting.listSetting(
        "index.auto_tuning.exclude",
        Arrays.asList(),
        s -> s,
        Setting.Property.Dynamic,
        Setting.Property.IndexScope
    );

    /**
     * Get all auto-tuning settings for registration
     */
    public static List<Setting<?>> getSettings() {
        return Arrays.asList(
            AUTO_TUNING_ENABLED,
            AUTO_TUNING_MODE,
            AUTO_TUNING_AGGRESSIVE,
            AUTO_TUNING_LEARN_PERIOD,
            AUTO_TUNING_COMPONENTS,
            CLUSTER_WORKLOAD_PROFILE,
            INDEX_AUTO_TUNING_ENABLED,
            INDEX_AUTO_TUNING_TARGET,
            INDEX_AUTO_TUNING_AGGRESSIVE,
            INDEX_AUTO_TUNING_EXCLUDE
        );
    }

    /**
     * Auto-tuning mode enum
     */
    public enum Mode {
        ADVISORY,    // Only recommend, never apply
        AUTO_APPLY,  // Automatically apply safe recommendations
        MANUAL;      // Require manual approval for all

        public static Mode fromString(String mode) {
            return switch (mode.toLowerCase()) {
                case "advisory" -> ADVISORY;
                case "auto_apply" -> AUTO_APPLY;
                case "manual" -> MANUAL;
                default -> ADVISORY;
            };
        }
    }

    /**
     * Auto-tuning target enum
     */
    public enum Target {
        LATENCY,     // Optimize for low latency
        THROUGHPUT,  // Optimize for high throughput
        BALANCED;    // Balance between latency and throughput

        public static Target fromString(String target) {
            return switch (target.toLowerCase()) {
                case "latency" -> LATENCY;
                case "throughput" -> THROUGHPUT;
                case "balanced" -> BALANCED;
                default -> BALANCED;
            };
        }
    }

    private final Settings settings;

    public AutoTuningSettings(Settings settings) {
        this.settings = settings;
    }

    public boolean isEnabled() {
        return AUTO_TUNING_ENABLED.get(settings);
    }

    public Mode getMode() {
        return Mode.fromString(AUTO_TUNING_MODE.get(settings));
    }

    public boolean isAggressive() {
        return AUTO_TUNING_AGGRESSIVE.get(settings);
    }

    public TimeValue getLearnPeriod() {
        return AUTO_TUNING_LEARN_PERIOD.get(settings);
    }

    public List<String> getEnabledComponents() {
        return AUTO_TUNING_COMPONENTS.get(settings);
    }

    public String getWorkloadProfile() {
        return CLUSTER_WORKLOAD_PROFILE.get(settings);
    }
}

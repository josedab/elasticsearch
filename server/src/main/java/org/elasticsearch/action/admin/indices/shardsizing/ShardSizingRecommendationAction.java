/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.action.admin.indices.shardsizing;

import org.elasticsearch.action.ActionType;

/**
 * Action for getting shard sizing recommendations.
 */
public class ShardSizingRecommendationAction extends ActionType<ShardSizingRecommendationResponse> {

    public static final ShardSizingRecommendationAction INSTANCE = new ShardSizingRecommendationAction();
    public static final String NAME = "cluster:admin/shard_sizing/recommend";

    private ShardSizingRecommendationAction() {
        super(NAME);
    }
}

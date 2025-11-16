/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost.action;

import org.elasticsearch.action.ActionType;
import org.elasticsearch.action.support.master.AcknowledgedResponse;

/**
 * Action for setting budget limits.
 */
public class SetBudgetAction extends ActionType<AcknowledgedResponse> {

    public static final SetBudgetAction INSTANCE = new SetBudgetAction();
    public static final String NAME = "cluster:admin/cost/budget/set";

    private SetBudgetAction() {
        super(NAME);
    }
}

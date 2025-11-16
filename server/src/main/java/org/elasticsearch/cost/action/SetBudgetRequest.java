/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost.action;

import org.elasticsearch.action.ActionRequest;
import org.elasticsearch.action.ActionRequestValidationException;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;

import java.io.IOException;

import static org.elasticsearch.action.ValidateActions.addValidationError;

/**
 * Request to set budget for a cost center.
 */
public class SetBudgetRequest extends ActionRequest {

    private String costCenter;
    private double monthlyLimit;
    private double alertThreshold;

    public SetBudgetRequest() {}

    public SetBudgetRequest(String costCenter, double monthlyLimit, double alertThreshold) {
        this.costCenter = costCenter;
        this.monthlyLimit = monthlyLimit;
        this.alertThreshold = alertThreshold;
    }

    public SetBudgetRequest(StreamInput in) throws IOException {
        super(in);
        this.costCenter = in.readString();
        this.monthlyLimit = in.readDouble();
        this.alertThreshold = in.readDouble();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        super.writeTo(out);
        out.writeString(costCenter);
        out.writeDouble(monthlyLimit);
        out.writeDouble(alertThreshold);
    }

    @Override
    public ActionRequestValidationException validate() {
        ActionRequestValidationException validationException = null;
        if (costCenter == null || costCenter.isEmpty()) {
            validationException = addValidationError("cost_center is required", validationException);
        }
        if (monthlyLimit < 0) {
            validationException = addValidationError("monthly_limit must be non-negative", validationException);
        }
        if (alertThreshold < 0 || alertThreshold > 1.0) {
            validationException = addValidationError("alert_threshold must be between 0 and 1", validationException);
        }
        return validationException;
    }

    public String getCostCenter() {
        return costCenter;
    }

    public void setCostCenter(String costCenter) {
        this.costCenter = costCenter;
    }

    public double getMonthlyLimit() {
        return monthlyLimit;
    }

    public void setMonthlyLimit(double monthlyLimit) {
        this.monthlyLimit = monthlyLimit;
    }

    public double getAlertThreshold() {
        return alertThreshold;
    }

    public void setAlertThreshold(double alertThreshold) {
        this.alertThreshold = alertThreshold;
    }
}

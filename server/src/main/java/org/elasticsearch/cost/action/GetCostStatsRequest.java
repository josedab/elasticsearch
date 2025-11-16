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

/**
 * Request for cost statistics.
 */
public class GetCostStatsRequest extends ActionRequest {

    private String groupBy = "index"; // Can be "index" or "cost_center"

    public GetCostStatsRequest() {}

    public GetCostStatsRequest(StreamInput in) throws IOException {
        super(in);
        this.groupBy = in.readString();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        super.writeTo(out);
        out.writeString(groupBy);
    }

    @Override
    public ActionRequestValidationException validate() {
        ActionRequestValidationException validationException = null;
        if (groupBy != null && !groupBy.equals("index") && !groupBy.equals("cost_center")) {
            validationException = new ActionRequestValidationException();
            validationException.addValidationError("group_by must be either 'index' or 'cost_center'");
        }
        return validationException;
    }

    public String getGroupBy() {
        return groupBy;
    }

    public void setGroupBy(String groupBy) {
        this.groupBy = groupBy;
    }
}

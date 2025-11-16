/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost.action;

import org.elasticsearch.action.ActionResponse;
import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.cost.CostCalculationEngine;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.util.Map;

/**
 * Response containing cost statistics.
 */
public class GetCostStatsResponse extends ActionResponse implements ToXContentObject {

    private final double totalCost;
    private final Map<String, CostCalculationEngine.CostBreakdown> costs;

    public GetCostStatsResponse(double totalCost, Map<String, CostCalculationEngine.CostBreakdown> costs) {
        this.totalCost = totalCost;
        this.costs = costs;
    }

    public GetCostStatsResponse(StreamInput in) throws IOException {
        super(in);
        this.totalCost = in.readDouble();
        this.costs = in.readMap(CostCalculationEngine.CostBreakdown::new);
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeDouble(totalCost);
        out.writeMap(costs, StreamOutput::writeWriteable);
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject();
        builder.field("total_cost", String.format("%.2f", totalCost));

        builder.startArray("breakdown");
        for (Map.Entry<String, CostCalculationEngine.CostBreakdown> entry : costs.entrySet()) {
            CostCalculationEngine.CostBreakdown breakdown = entry.getValue();
            builder.startObject();
            builder.field("identifier", entry.getKey());
            builder.field("total_cost", String.format("%.2f", breakdown.getTotalCost()));
            builder.field("percentage", String.format("%.1f", breakdown.getPercentage(totalCost)));

            builder.startObject("costs");
            builder.field("storage", String.format("%.2f", breakdown.getStorageCost()));
            builder.field("compute", String.format("%.2f", breakdown.getComputeCost()));
            builder.field("memory", String.format("%.2f", breakdown.getMemoryCost()));
            builder.field("network", String.format("%.2f", breakdown.getNetworkCost()));
            builder.endObject();

            builder.endObject();
        }
        builder.endArray();

        builder.endObject();
        return builder;
    }

    public double getTotalCost() {
        return totalCost;
    }

    public Map<String, CostCalculationEngine.CostBreakdown> getCosts() {
        return costs;
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.indices.breaker;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.xcontent.ToXContentFragment;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;

/**
 * Statistics for adaptive circuit breaker adjustments.
 * Provides insights into how the adaptive algorithm is performing.
 */
public class AdaptiveCircuitBreakerStats implements Writeable, ToXContentFragment {
    private final String name;
    private final long currentLimitBytes;
    private final long recommendedLimitBytes;
    private final double currentLimitPercent;
    private final double recommendedLimitPercent;
    private final int adjustmentsLast24h;
    private final long p99UsageBytes;
    private final double p99UsagePercent;
    private final int tripsPrevented;
    private final double headroomUtilized;

    public AdaptiveCircuitBreakerStats(
        String name,
        long currentLimitBytes,
        long recommendedLimitBytes,
        double currentLimitPercent,
        double recommendedLimitPercent,
        int adjustmentsLast24h,
        long p99UsageBytes,
        double p99UsagePercent,
        int tripsPrevented,
        double headroomUtilized
    ) {
        this.name = name;
        this.currentLimitBytes = currentLimitBytes;
        this.recommendedLimitBytes = recommendedLimitBytes;
        this.currentLimitPercent = currentLimitPercent;
        this.recommendedLimitPercent = recommendedLimitPercent;
        this.adjustmentsLast24h = adjustmentsLast24h;
        this.p99UsageBytes = p99UsageBytes;
        this.p99UsagePercent = p99UsagePercent;
        this.tripsPrevented = tripsPrevented;
        this.headroomUtilized = headroomUtilized;
    }

    public AdaptiveCircuitBreakerStats(StreamInput in) throws IOException {
        this.name = in.readString();
        this.currentLimitBytes = in.readVLong();
        this.recommendedLimitBytes = in.readVLong();
        this.currentLimitPercent = in.readDouble();
        this.recommendedLimitPercent = in.readDouble();
        this.adjustmentsLast24h = in.readVInt();
        this.p99UsageBytes = in.readVLong();
        this.p99UsagePercent = in.readDouble();
        this.tripsPrevented = in.readVInt();
        this.headroomUtilized = in.readDouble();
    }

    @Override
    public void writeTo(StreamOutput out) throws IOException {
        out.writeString(name);
        out.writeVLong(currentLimitBytes);
        out.writeVLong(recommendedLimitBytes);
        out.writeDouble(currentLimitPercent);
        out.writeDouble(recommendedLimitPercent);
        out.writeVInt(adjustmentsLast24h);
        out.writeVLong(p99UsageBytes);
        out.writeDouble(p99UsagePercent);
        out.writeVInt(tripsPrevented);
        out.writeDouble(headroomUtilized);
    }

    @Override
    public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
        builder.startObject(name);
        builder.field("current_limit_bytes", currentLimitBytes);
        builder.field("recommended_limit_bytes", recommendedLimitBytes);
        builder.field("current_limit_percent", currentLimitPercent);
        builder.field("recommended_limit_percent", recommendedLimitPercent);
        builder.field("adjustments_last_24h", adjustmentsLast24h);
        builder.field("p99_usage_bytes", p99UsageBytes);
        builder.field("p99_usage_percent", p99UsagePercent);
        builder.field("trips_prevented", tripsPrevented);
        builder.field("headroom_utilized", headroomUtilized);
        builder.endObject();
        return builder;
    }

    public String getName() {
        return name;
    }

    public long getCurrentLimitBytes() {
        return currentLimitBytes;
    }

    public long getRecommendedLimitBytes() {
        return recommendedLimitBytes;
    }

    public double getCurrentLimitPercent() {
        return currentLimitPercent;
    }

    public double getRecommendedLimitPercent() {
        return recommendedLimitPercent;
    }

    public int getAdjustmentsLast24h() {
        return adjustmentsLast24h;
    }

    public long getP99UsageBytes() {
        return p99UsageBytes;
    }

    public double getP99UsagePercent() {
        return p99UsagePercent;
    }

    public int getTripsPrevented() {
        return tripsPrevented;
    }

    public double getHeadroomUtilized() {
        return headroomUtilized;
    }
}

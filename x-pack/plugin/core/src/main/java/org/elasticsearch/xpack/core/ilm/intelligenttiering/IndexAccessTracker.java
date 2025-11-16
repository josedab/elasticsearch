/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm.intelligenttiering;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.xcontent.ToXContentObject;
import org.elasticsearch.xcontent.XContentBuilder;

import java.io.IOException;
import java.time.Instant;
import java.util.Objects;

/**
 * Tracks access patterns for indices to enable intelligent storage tiering decisions.
 * This class collects metrics about index access patterns over various time windows
 * and calculates a "heat" score to determine the appropriate storage tier.
 */
public class IndexAccessTracker {

    /**
     * Represents access metrics for an index over various time windows.
     */
    public static class AccessMetrics implements Writeable, ToXContentObject {
        private final String indexName;
        private final Instant lastAccessed;
        private final long queryCount24h;
        private final long queryCount7d;
        private final long queryCount30d;
        private final double avgQueryLatency;
        private final long bytesScanned;
        private final long observationDays;
        private final long indexSizeBytes;

        public AccessMetrics(
            String indexName,
            Instant lastAccessed,
            long queryCount24h,
            long queryCount7d,
            long queryCount30d,
            double avgQueryLatency,
            long bytesScanned,
            long observationDays,
            long indexSizeBytes
        ) {
            this.indexName = indexName;
            this.lastAccessed = lastAccessed;
            this.queryCount24h = queryCount24h;
            this.queryCount7d = queryCount7d;
            this.queryCount30d = queryCount30d;
            this.avgQueryLatency = avgQueryLatency;
            this.bytesScanned = bytesScanned;
            this.observationDays = observationDays;
            this.indexSizeBytes = indexSizeBytes;
        }

        public AccessMetrics(StreamInput in) throws IOException {
            this.indexName = in.readString();
            this.lastAccessed = in.readInstant();
            this.queryCount24h = in.readVLong();
            this.queryCount7d = in.readVLong();
            this.queryCount30d = in.readVLong();
            this.avgQueryLatency = in.readDouble();
            this.bytesScanned = in.readVLong();
            this.observationDays = in.readVLong();
            this.indexSizeBytes = in.readVLong();
        }

        @Override
        public void writeTo(StreamOutput out) throws IOException {
            out.writeString(indexName);
            out.writeInstant(lastAccessed);
            out.writeVLong(queryCount24h);
            out.writeVLong(queryCount7d);
            out.writeVLong(queryCount30d);
            out.writeDouble(avgQueryLatency);
            out.writeVLong(bytesScanned);
            out.writeVLong(observationDays);
            out.writeVLong(indexSizeBytes);
        }

        /**
         * Calculates the access heat based on query patterns with decay function.
         * Recent access is weighted more heavily than older access.
         *
         * @return the calculated access heat level
         */
        public AccessHeat calculateHeat() {
            // Decay function: recent access weighted more
            double heat = queryCount24h * 1.0 + queryCount7d * 0.3 + queryCount30d * 0.1;

            if (heat > 100) {
                return AccessHeat.HOT;
            } else if (heat > 10) {
                return AccessHeat.WARM;
            } else if (heat > 1) {
                return AccessHeat.COLD;
            }
            return AccessHeat.FROZEN;
        }

        /**
         * Calculates queries per day for the given time window.
         *
         * @return average queries per day
         */
        public double getQueriesPerDay() {
            if (queryCount30d == 0) {
                return 0.0;
            }
            return queryCount30d / 30.0;
        }

        public String getIndexName() {
            return indexName;
        }

        public Instant getLastAccessed() {
            return lastAccessed;
        }

        public long getQueryCount24h() {
            return queryCount24h;
        }

        public long getQueryCount7d() {
            return queryCount7d;
        }

        public long getQueryCount30d() {
            return queryCount30d;
        }

        public double getAvgQueryLatency() {
            return avgQueryLatency;
        }

        public long getBytesScanned() {
            return bytesScanned;
        }

        public long getObservationDays() {
            return observationDays;
        }

        public long getIndexSize() {
            return indexSizeBytes;
        }

        @Override
        public XContentBuilder toXContent(XContentBuilder builder, Params params) throws IOException {
            builder.startObject();
            builder.field("index_name", indexName);
            builder.field("last_accessed", lastAccessed.toString());
            builder.field("query_count_24h", queryCount24h);
            builder.field("query_count_7d", queryCount7d);
            builder.field("query_count_30d", queryCount30d);
            builder.field("avg_query_latency_ms", avgQueryLatency);
            builder.field("bytes_scanned", bytesScanned);
            builder.field("observation_days", observationDays);
            builder.field("index_size_bytes", indexSizeBytes);
            builder.field("heat", calculateHeat().name());
            builder.field("queries_per_day", getQueriesPerDay());
            builder.endObject();
            return builder;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            AccessMetrics that = (AccessMetrics) o;
            return queryCount24h == that.queryCount24h
                && queryCount7d == that.queryCount7d
                && queryCount30d == that.queryCount30d
                && Double.compare(that.avgQueryLatency, avgQueryLatency) == 0
                && bytesScanned == that.bytesScanned
                && observationDays == that.observationDays
                && indexSizeBytes == that.indexSizeBytes
                && Objects.equals(indexName, that.indexName)
                && Objects.equals(lastAccessed, that.lastAccessed);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                indexName,
                lastAccessed,
                queryCount24h,
                queryCount7d,
                queryCount30d,
                avgQueryLatency,
                bytesScanned,
                observationDays,
                indexSizeBytes
            );
        }
    }

    /**
     * Represents the access heat level of an index based on query patterns.
     */
    public enum AccessHeat {
        HOT,    // Accessed multiple times per day
        WARM,   // Accessed multiple times per week
        COLD,   // Accessed occasionally (monthly)
        FROZEN  // Rarely accessed (quarterly or less)
    }
}

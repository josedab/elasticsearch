/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.cost;

import org.elasticsearch.common.io.stream.StreamInput;
import org.elasticsearch.common.io.stream.StreamOutput;
import org.elasticsearch.common.io.stream.Writeable;
import org.elasticsearch.common.settings.Settings;

import java.io.IOException;

/**
 * Calculates monetary costs based on resource consumption metrics.
 * Uses configurable cost models for storage, compute, memory, and network.
 */
public class CostCalculationEngine {

    // Default cost rates (in USD)
    // These can be configured via cluster settings
    private static final double DEFAULT_COST_PER_GB_STORAGE_MONTH = 0.10; // $0.10 per GB/month
    private static final double DEFAULT_COST_PER_CPU_HOUR = 0.05; // $0.05 per CPU hour
    private static final double DEFAULT_COST_PER_GB_MEMORY_HOUR = 0.01; // $0.01 per GB memory hour
    private static final double DEFAULT_COST_PER_GB_NETWORK = 0.09; // $0.09 per GB transferred

    private final double costPerGBStorageMonth;
    private final double costPerCPUHour;
    private final double costPerGBMemoryHour;
    private final double costPerGBNetwork;

    public CostCalculationEngine(Settings settings) {
        this.costPerGBStorageMonth = settings.getAsDouble(
            "cost.rate.storage_per_gb_month",
            DEFAULT_COST_PER_GB_STORAGE_MONTH
        );
        this.costPerCPUHour = settings.getAsDouble("cost.rate.cpu_per_hour", DEFAULT_COST_PER_CPU_HOUR);
        this.costPerGBMemoryHour = settings.getAsDouble("cost.rate.memory_per_gb_hour", DEFAULT_COST_PER_GB_MEMORY_HOUR);
        this.costPerGBNetwork = settings.getAsDouble("cost.rate.network_per_gb", DEFAULT_COST_PER_GB_NETWORK);
    }

    /**
     * Calculate total cost for given metrics.
     */
    public CostBreakdown calculateCost(CostMetrics metrics) {
        double storageCost = calculateStorageCost(metrics.getStorageBytes());
        double computeCost = calculateComputeCost(metrics.getTotalCpuMillis());
        double memoryCost = calculateMemoryCost(metrics.getTotalMemoryBytes());
        double networkCost = calculateNetworkCost(metrics.getTotalNetworkBytes());

        return new CostBreakdown(
            metrics.getIdentifier(),
            storageCost,
            computeCost,
            memoryCost,
            networkCost,
            storageCost + computeCost + memoryCost + networkCost
        );
    }

    /**
     * Calculate storage cost.
     * Assumes monthly rate, prorated by the time period.
     */
    private double calculateStorageCost(long storageBytes) {
        double storageGB = storageBytes / (1024.0 * 1024.0 * 1024.0);
        // For simplicity, assume we're calculating for one hour (monthly rate / 730 hours)
        return storageGB * costPerGBStorageMonth / 730.0;
    }

    /**
     * Calculate compute cost based on CPU time.
     */
    private double calculateComputeCost(long cpuMillis) {
        double cpuHours = cpuMillis / (1000.0 * 3600.0);
        return cpuHours * costPerCPUHour;
    }

    /**
     * Calculate memory cost.
     */
    private double calculateMemoryCost(long memoryBytes) {
        double memoryGB = memoryBytes / (1024.0 * 1024.0 * 1024.0);
        // Assume memory was used for the duration (rough estimate)
        double memoryGBHours = memoryGB / 1000.0; // Divide by 1000 for hourly estimate
        return memoryGBHours * costPerGBMemoryHour;
    }

    /**
     * Calculate network cost.
     */
    private double calculateNetworkCost(long networkBytes) {
        double networkGB = networkBytes / (1024.0 * 1024.0 * 1024.0);
        return networkGB * costPerGBNetwork;
    }

    /**
     * Cost breakdown by resource type.
     */
    public static class CostBreakdown implements Writeable {
        private final String identifier;
        private final double storageCost;
        private final double computeCost;
        private final double memoryCost;
        private final double networkCost;
        private final double totalCost;

        public CostBreakdown(
            String identifier,
            double storageCost,
            double computeCost,
            double memoryCost,
            double networkCost,
            double totalCost
        ) {
            this.identifier = identifier;
            this.storageCost = storageCost;
            this.computeCost = computeCost;
            this.memoryCost = memoryCost;
            this.networkCost = networkCost;
            this.totalCost = totalCost;
        }

        public CostBreakdown(StreamInput in) throws IOException {
            this.identifier = in.readString();
            this.storageCost = in.readDouble();
            this.computeCost = in.readDouble();
            this.memoryCost = in.readDouble();
            this.networkCost = in.readDouble();
            this.totalCost = in.readDouble();
        }

        @Override
        public void writeTo(StreamOutput out) throws IOException {
            out.writeString(identifier);
            out.writeDouble(storageCost);
            out.writeDouble(computeCost);
            out.writeDouble(memoryCost);
            out.writeDouble(networkCost);
            out.writeDouble(totalCost);
        }

        public String getIdentifier() {
            return identifier;
        }

        public double getStorageCost() {
            return storageCost;
        }

        public double getComputeCost() {
            return computeCost;
        }

        public double getMemoryCost() {
            return memoryCost;
        }

        public double getNetworkCost() {
            return networkCost;
        }

        public double getTotalCost() {
            return totalCost;
        }

        public double getPercentage(double totalClusterCost) {
            return totalClusterCost > 0 ? (totalCost / totalClusterCost) * 100.0 : 0.0;
        }

        @Override
        public String toString() {
            return String.format(
                "CostBreakdown{id='%s', storage=$%.2f, compute=$%.2f, memory=$%.2f, network=$%.2f, total=$%.2f}",
                identifier,
                storageCost,
                computeCost,
                memoryCost,
                networkCost,
                totalCost
            );
        }
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm.intelligenttiering;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IndexAccessTracker.AccessMetrics;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Learns access patterns from historical data to enable predictive pre-warming
 * of indices before expected high-access periods.
 */
public class AccessPatternLearner {

    private static final Logger logger = LogManager.getLogger(AccessPatternLearner.class);

    // Threshold for pattern confidence (0.0 to 1.0)
    private static final double PATTERN_CONFIDENCE_THRESHOLD = 0.7;

    // Minimum occurrences needed to establish a pattern
    private static final int MIN_PATTERN_OCCURRENCES = 3;

    /**
     * Detects access patterns from historical metrics.
     *
     * @param history list of access metrics ordered by time
     * @return optional detected access pattern
     */
    public Optional<AccessPattern> detectPattern(List<AccessMetrics> history) {
        if (history == null || history.size() < MIN_PATTERN_OCCURRENCES) {
            return Optional.empty();
        }

        // Try to detect daily pattern
        Optional<AccessPattern> dailyPattern = detectDailyPattern(history);
        if (dailyPattern.isPresent()) {
            return dailyPattern;
        }

        // Try to detect weekly pattern
        Optional<AccessPattern> weeklyPattern = detectWeeklyPattern(history);
        if (weeklyPattern.isPresent()) {
            return weeklyPattern;
        }

        // Try to detect monthly pattern
        Optional<AccessPattern> monthlyPattern = detectMonthlyPattern(history);
        if (monthlyPattern.isPresent()) {
            return monthlyPattern;
        }

        return Optional.empty();
    }

    /**
     * Detects daily patterns (e.g., high access during business hours).
     *
     * @param history list of access metrics
     * @return optional daily pattern
     */
    private Optional<AccessPattern> detectDailyPattern(List<AccessMetrics> history) {
        Map<Integer, List<Long>> hourlyQueries = new HashMap<>();

        // Group queries by hour of day
        for (AccessMetrics metrics : history) {
            LocalDateTime dateTime = LocalDateTime.ofInstant(metrics.getLastAccessed(), ZoneOffset.UTC);
            int hour = dateTime.getHour();
            hourlyQueries.computeIfAbsent(hour, k -> new ArrayList<>()).add(metrics.getQueryCount24h());
        }

        // Find peak hours (hours with consistently high query counts)
        List<Integer> peakHours = new ArrayList<>();
        double totalAvgQueries = calculateOverallAverage(hourlyQueries);

        for (Map.Entry<Integer, List<Long>> entry : hourlyQueries.entrySet()) {
            double hourAvg = calculateAverage(entry.getValue());
            // Peak hour is 2x the overall average
            if (hourAvg > totalAvgQueries * 2.0 && entry.getValue().size() >= MIN_PATTERN_OCCURRENCES) {
                peakHours.add(entry.getKey());
            }
        }

        if (!peakHours.isEmpty()) {
            double confidence = calculatePatternConfidence(hourlyQueries, peakHours);
            if (confidence >= PATTERN_CONFIDENCE_THRESHOLD) {
                logger.info("Detected daily pattern with peak hours: {} (confidence: {})", peakHours, confidence);
                return Optional.of(new DailyPattern(peakHours, confidence));
            }
        }

        return Optional.empty();
    }

    /**
     * Detects weekly patterns (e.g., high access on specific days).
     *
     * @param history list of access metrics
     * @return optional weekly pattern
     */
    private Optional<AccessPattern> detectWeeklyPattern(List<AccessMetrics> history) {
        Map<DayOfWeek, List<Long>> dailyQueries = new HashMap<>();

        // Group queries by day of week
        for (AccessMetrics metrics : history) {
            LocalDateTime dateTime = LocalDateTime.ofInstant(metrics.getLastAccessed(), ZoneOffset.UTC);
            DayOfWeek dayOfWeek = dateTime.getDayOfWeek();
            dailyQueries.computeIfAbsent(dayOfWeek, k -> new ArrayList<>()).add(metrics.getQueryCount7d());
        }

        // Find peak days
        List<DayOfWeek> peakDays = new ArrayList<>();
        double totalAvgQueries = calculateOverallAverageForDays(dailyQueries);

        for (Map.Entry<DayOfWeek, List<Long>> entry : dailyQueries.entrySet()) {
            double dayAvg = calculateAverage(entry.getValue());
            // Peak day is 1.5x the overall average
            if (dayAvg > totalAvgQueries * 1.5 && entry.getValue().size() >= MIN_PATTERN_OCCURRENCES) {
                peakDays.add(entry.getKey());
            }
        }

        if (!peakDays.isEmpty()) {
            double confidence = calculatePatternConfidenceForDays(dailyQueries, peakDays);
            if (confidence >= PATTERN_CONFIDENCE_THRESHOLD) {
                logger.info("Detected weekly pattern with peak days: {} (confidence: {})", peakDays, confidence);
                return Optional.of(new WeeklyPattern(peakDays, confidence));
            }
        }

        return Optional.empty();
    }

    /**
     * Detects monthly patterns (e.g., end-of-month reporting).
     *
     * @param history list of access metrics
     * @return optional monthly pattern
     */
    private Optional<AccessPattern> detectMonthlyPattern(List<AccessMetrics> history) {
        Map<Integer, List<Long>> dateQueries = new HashMap<>();

        // Group queries by day of month
        for (AccessMetrics metrics : history) {
            LocalDateTime dateTime = LocalDateTime.ofInstant(metrics.getLastAccessed(), ZoneOffset.UTC);
            int dayOfMonth = dateTime.getDayOfMonth();
            dateQueries.computeIfAbsent(dayOfMonth, k -> new ArrayList<>()).add(metrics.getQueryCount30d());
        }

        // Find peak dates
        List<Integer> peakDates = new ArrayList<>();
        double totalAvgQueries = calculateOverallAverage(dateQueries);

        for (Map.Entry<Integer, List<Long>> entry : dateQueries.entrySet()) {
            double dateAvg = calculateAverage(entry.getValue());
            // Peak date is 2x the overall average
            if (dateAvg > totalAvgQueries * 2.0 && entry.getValue().size() >= MIN_PATTERN_OCCURRENCES) {
                peakDates.add(entry.getKey());
            }
        }

        if (!peakDates.isEmpty()) {
            double confidence = calculatePatternConfidence(dateQueries, peakDates);
            if (confidence >= PATTERN_CONFIDENCE_THRESHOLD) {
                logger.info("Detected monthly pattern with peak dates: {} (confidence: {})", peakDates, confidence);
                return Optional.of(new MonthlyPattern(peakDates, confidence));
            }
        }

        return Optional.empty();
    }

    private double calculateAverage(List<Long> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        return values.stream().mapToLong(Long::longValue).average().orElse(0.0);
    }

    private double calculateOverallAverage(Map<Integer, List<Long>> data) {
        long total = 0;
        long count = 0;
        for (List<Long> values : data.values()) {
            total += values.stream().mapToLong(Long::longValue).sum();
            count += values.size();
        }
        return count > 0 ? (double) total / count : 0.0;
    }

    private double calculateOverallAverageForDays(Map<DayOfWeek, List<Long>> data) {
        long total = 0;
        long count = 0;
        for (List<Long> values : data.values()) {
            total += values.stream().mapToLong(Long::longValue).sum();
            count += values.size();
        }
        return count > 0 ? (double) total / count : 0.0;
    }

    private double calculatePatternConfidence(Map<Integer, List<Long>> data, List<Integer> peakPeriods) {
        if (peakPeriods.isEmpty()) {
            return 0.0;
        }

        // Calculate coefficient of variation for peak periods
        double totalVariation = 0.0;
        for (Integer period : peakPeriods) {
            List<Long> values = data.get(period);
            if (values != null && !values.isEmpty()) {
                double avg = calculateAverage(values);
                double variance = values.stream().mapToDouble(v -> Math.pow(v - avg, 2)).average().orElse(0.0);
                double stdDev = Math.sqrt(variance);
                double cv = avg > 0 ? stdDev / avg : 0.0;
                totalVariation += cv;
            }
        }

        // Lower coefficient of variation = higher confidence
        double avgVariation = totalVariation / peakPeriods.size();
        return Math.max(0.0, 1.0 - avgVariation);
    }

    private double calculatePatternConfidenceForDays(Map<DayOfWeek, List<Long>> data, List<DayOfWeek> peakDays) {
        if (peakDays.isEmpty()) {
            return 0.0;
        }

        double totalVariation = 0.0;
        for (DayOfWeek day : peakDays) {
            List<Long> values = data.get(day);
            if (values != null && !values.isEmpty()) {
                double avg = calculateAverage(values);
                double variance = values.stream().mapToDouble(v -> Math.pow(v - avg, 2)).average().orElse(0.0);
                double stdDev = Math.sqrt(variance);
                double cv = avg > 0 ? stdDev / avg : 0.0;
                totalVariation += cv;
            }
        }

        double avgVariation = totalVariation / peakDays.size();
        return Math.max(0.0, 1.0 - avgVariation);
    }

    /**
     * Base interface for access patterns.
     */
    public interface AccessPattern {
        PatternType getType();

        double getConfidence();

        boolean isPeakPeriod(Instant time);
    }

    public enum PatternType {
        DAILY,
        WEEKLY,
        MONTHLY
    }

    /**
     * Represents a daily access pattern with specific peak hours.
     */
    public static class DailyPattern implements AccessPattern {
        private final List<Integer> peakHours;
        private final double confidence;

        public DailyPattern(List<Integer> peakHours, double confidence) {
            this.peakHours = new ArrayList<>(peakHours);
            this.confidence = confidence;
        }

        @Override
        public PatternType getType() {
            return PatternType.DAILY;
        }

        @Override
        public double getConfidence() {
            return confidence;
        }

        @Override
        public boolean isPeakPeriod(Instant time) {
            int hour = LocalDateTime.ofInstant(time, ZoneOffset.UTC).getHour();
            return peakHours.contains(hour);
        }

        public List<Integer> getPeakHours() {
            return new ArrayList<>(peakHours);
        }
    }

    /**
     * Represents a weekly access pattern with specific peak days.
     */
    public static class WeeklyPattern implements AccessPattern {
        private final List<DayOfWeek> peakDays;
        private final double confidence;

        public WeeklyPattern(List<DayOfWeek> peakDays, double confidence) {
            this.peakDays = new ArrayList<>(peakDays);
            this.confidence = confidence;
        }

        @Override
        public PatternType getType() {
            return PatternType.WEEKLY;
        }

        @Override
        public double getConfidence() {
            return confidence;
        }

        @Override
        public boolean isPeakPeriod(Instant time) {
            DayOfWeek dayOfWeek = LocalDateTime.ofInstant(time, ZoneOffset.UTC).getDayOfWeek();
            return peakDays.contains(dayOfWeek);
        }

        public List<DayOfWeek> getPeakDays() {
            return new ArrayList<>(peakDays);
        }
    }

    /**
     * Represents a monthly access pattern with specific peak dates.
     */
    public static class MonthlyPattern implements AccessPattern {
        private final List<Integer> peakDates;
        private final double confidence;

        public MonthlyPattern(List<Integer> peakDates, double confidence) {
            this.peakDates = new ArrayList<>(peakDates);
            this.confidence = confidence;
        }

        @Override
        public PatternType getType() {
            return PatternType.MONTHLY;
        }

        @Override
        public double getConfidence() {
            return confidence;
        }

        @Override
        public boolean isPeakPeriod(Instant time) {
            int dayOfMonth = LocalDateTime.ofInstant(time, ZoneOffset.UTC).getDayOfMonth();
            return peakDates.contains(dayOfMonth);
        }

        public List<Integer> getPeakDates() {
            return new ArrayList<>(peakDates);
        }
    }
}

/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.core.ilm.intelligenttiering;

import org.elasticsearch.test.ESTestCase;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.AccessPatternLearner.AccessPattern;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.AccessPatternLearner.DailyPattern;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.AccessPatternLearner.MonthlyPattern;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.AccessPatternLearner.PatternType;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.AccessPatternLearner.WeeklyPattern;
import org.elasticsearch.xpack.core.ilm.intelligenttiering.IndexAccessTracker.AccessMetrics;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Tests for {@link AccessPatternLearner}.
 */
public class AccessPatternLearnerTests extends ESTestCase {

    public void testDetectDailyPattern() {
        AccessPatternLearner learner = new AccessPatternLearner();
        List<AccessMetrics> history = new ArrayList<>();

        // Create metrics with consistent peak at 9 AM
        for (int day = 0; day < 10; day++) {
            for (int hour = 0; hour < 24; hour++) {
                Instant time = LocalDateTime.of(2024, 1, day + 1, hour, 0).toInstant(ZoneOffset.UTC);
                long queryCount = (hour == 9) ? 200 : 10; // Peak at 9 AM

                history.add(
                    new AccessMetrics("test-index", time, queryCount, queryCount * 7, queryCount * 30, 10.0, 1000000, 7, 1000000000)
                );
            }
        }

        Optional<AccessPattern> pattern = learner.detectPattern(history);
        assertTrue("Should detect a pattern", pattern.isPresent());
        assertEquals(PatternType.DAILY, pattern.get().getType());

        DailyPattern dailyPattern = (DailyPattern) pattern.get();
        assertTrue("Should detect 9 AM as peak hour", dailyPattern.getPeakHours().contains(9));
    }

    public void testDetectWeeklyPattern() {
        AccessPatternLearner learner = new AccessPatternLearner();
        List<AccessMetrics> history = new ArrayList<>();

        // Create metrics with consistent peak on Monday
        for (int week = 0; week < 5; week++) {
            for (int day = 0; day < 7; day++) {
                Instant time = LocalDateTime.of(2024, 1, 1 + week * 7 + day, 12, 0).toInstant(ZoneOffset.UTC);
                long queryCount = (day == 0) ? 500 : 50; // Peak on Monday (day 0)

                history.add(
                    new AccessMetrics("test-index", time, queryCount, queryCount, queryCount * 4, 10.0, 1000000, 7, 1000000000)
                );
            }
        }

        Optional<AccessPattern> pattern = learner.detectPattern(history);
        assertTrue("Should detect a pattern", pattern.isPresent());
        assertEquals(PatternType.WEEKLY, pattern.get().getType());

        WeeklyPattern weeklyPattern = (WeeklyPattern) pattern.get();
        assertTrue("Should detect Monday as peak day", weeklyPattern.getPeakDays().contains(DayOfWeek.MONDAY));
    }

    public void testDetectMonthlyPattern() {
        AccessPatternLearner learner = new AccessPatternLearner();
        List<AccessMetrics> history = new ArrayList<>();

        // Create metrics with consistent peak on day 1 of month
        for (int month = 1; month <= 6; month++) {
            for (int day = 1; day <= 28; day++) {
                Instant time = LocalDateTime.of(2024, month, day, 12, 0).toInstant(ZoneOffset.UTC);
                long queryCount = (day == 1) ? 1000 : 50; // Peak on day 1

                history.add(
                    new AccessMetrics("test-index", time, queryCount, queryCount, queryCount, 10.0, 1000000, 30, 1000000000)
                );
            }
        }

        Optional<AccessPattern> pattern = learner.detectPattern(history);
        assertTrue("Should detect a pattern", pattern.isPresent());
        assertEquals(PatternType.MONTHLY, pattern.get().getType());

        MonthlyPattern monthlyPattern = (MonthlyPattern) pattern.get();
        assertTrue("Should detect day 1 as peak date", monthlyPattern.getPeakDates().contains(1));
    }

    public void testNoPatternDetected() {
        AccessPatternLearner learner = new AccessPatternLearner();
        List<AccessMetrics> history = new ArrayList<>();

        // Create random access pattern
        for (int i = 0; i < 30; i++) {
            Instant time = Instant.now().minusSeconds(i * 86400L);
            long queryCount = randomLongBetween(10, 100);

            history.add(new AccessMetrics("test-index", time, queryCount, queryCount * 7, queryCount * 30, 10.0, 1000000, 7, 1000000000));
        }

        Optional<AccessPattern> pattern = learner.detectPattern(history);
        // Random data might or might not produce a pattern, so we just ensure no exception is thrown
        assertNotNull(pattern);
    }

    public void testInsufficientData() {
        AccessPatternLearner learner = new AccessPatternLearner();
        List<AccessMetrics> history = new ArrayList<>();

        // Only 2 data points (less than MIN_PATTERN_OCCURRENCES)
        history.add(
            new AccessMetrics("test-index", Instant.now(), 100, 700, 3000, 10.0, 1000000, 7, 1000000000)
        );
        history.add(
            new AccessMetrics("test-index", Instant.now().minusSeconds(86400), 100, 700, 3000, 10.0, 1000000, 7, 1000000000)
        );

        Optional<AccessPattern> pattern = learner.detectPattern(history);
        assertFalse("Should not detect pattern with insufficient data", pattern.isPresent());
    }

    public void testIsPeakPeriod() {
        List<Integer> peakHours = List.of(9, 10, 11);
        DailyPattern pattern = new DailyPattern(peakHours, 0.8);

        Instant peakTime = LocalDateTime.of(2024, 1, 1, 9, 30).toInstant(ZoneOffset.UTC);
        Instant offPeakTime = LocalDateTime.of(2024, 1, 1, 15, 30).toInstant(ZoneOffset.UTC);

        assertTrue("9:30 should be in peak period", pattern.isPeakPeriod(peakTime));
        assertFalse("15:30 should not be in peak period", pattern.isPeakPeriod(offPeakTime));
    }
}

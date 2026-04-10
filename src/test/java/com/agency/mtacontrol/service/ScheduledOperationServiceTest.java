package com.agency.mtacontrol.service;

import com.agency.mtacontrol.service.ScheduledOperationService.ScheduledTask;
import com.agency.mtacontrol.service.ScheduledOperationService.TriggerType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for the {@link ScheduledTask#computeNextRun} trigger-type math.
 * These are pure logic tests — no service startup, no filesystem access.
 */
class ScheduledOperationServiceTest {

    @Test
    void everyMinutesAdvancesByN() {
        ScheduledTask t = new ScheduledTask();
        t.setTriggerType(TriggerType.EVERY_MINUTES);
        t.setIntervalValue(15);

        LocalDateTime from = LocalDateTime.of(2026, 4, 10, 12, 0);
        LocalDateTime next = t.computeNextRun(from);

        assertEquals(15, ChronoUnit.MINUTES.between(from, next));
    }

    @Test
    void everyHoursAdvancesByN() {
        ScheduledTask t = new ScheduledTask();
        t.setTriggerType(TriggerType.EVERY_HOURS);
        t.setIntervalValue(6);

        LocalDateTime from = LocalDateTime.of(2026, 4, 10, 12, 0);
        LocalDateTime next = t.computeNextRun(from);

        assertEquals(6, ChronoUnit.HOURS.between(from, next));
    }

    @Test
    void everyDaysAdvancesByN() {
        ScheduledTask t = new ScheduledTask();
        t.setTriggerType(TriggerType.EVERY_DAYS);
        t.setIntervalValue(3);

        LocalDateTime from = LocalDateTime.of(2026, 4, 10, 12, 0);
        LocalDateTime next = t.computeNextRun(from);

        assertEquals(3, ChronoUnit.DAYS.between(from, next));
    }

    @Test
    void dailyAtReturnsSameDayIfTimeIsFuture() {
        ScheduledTask t = new ScheduledTask();
        t.setTriggerType(TriggerType.DAILY_AT);
        t.setDailyAtTime("23:30");

        LocalDateTime from = LocalDateTime.of(2026, 4, 10, 12, 0);
        LocalDateTime next = t.computeNextRun(from);

        assertEquals(LocalDate.of(2026, 4, 10), next.toLocalDate());
        assertEquals(23, next.getHour());
        assertEquals(30, next.getMinute());
    }

    @Test
    void dailyAtRollsToNextDayIfTimeIsPast() {
        ScheduledTask t = new ScheduledTask();
        t.setTriggerType(TriggerType.DAILY_AT);
        t.setDailyAtTime("03:00");

        LocalDateTime from = LocalDateTime.of(2026, 4, 10, 12, 0); // 3am already passed
        LocalDateTime next = t.computeNextRun(from);

        assertEquals(LocalDate.of(2026, 4, 11), next.toLocalDate());
        assertEquals(3, next.getHour());
    }

    @Test
    void dailyAtFallsBackToThreeAmOnMalformedInput() {
        ScheduledTask t = new ScheduledTask();
        t.setTriggerType(TriggerType.DAILY_AT);
        t.setDailyAtTime("not-a-time");

        LocalDateTime from = LocalDateTime.of(2026, 4, 10, 0, 30);
        LocalDateTime next = t.computeNextRun(from);

        // Should snap to 03:00 same day.
        assertEquals(3, next.getHour());
        assertEquals(0, next.getMinute());
    }

    @Test
    void describeTriggerProducesHumanReadableText() {
        ScheduledTask t = new ScheduledTask();

        t.setTriggerType(TriggerType.EVERY_MINUTES);
        t.setIntervalValue(5);
        assertTrue(t.describeTrigger().contains("5"));
        assertTrue(t.describeTrigger().toLowerCase().contains("minute"));

        t.setTriggerType(TriggerType.DAILY_AT);
        t.setDailyAtTime("04:30");
        assertTrue(t.describeTrigger().contains("04:30"));
    }

    @Test
    void relativeTimeUntilHandlesNull() {
        assertEquals("—", ScheduledOperationService.relativeTimeUntil(null));
    }

    @Test
    void relativeTimeUntilReturnsDueForPastTimes() {
        LocalDateTime past = LocalDateTime.now().minusHours(1);
        assertEquals("due", ScheduledOperationService.relativeTimeUntil(past));
    }

    @Test
    void relativeTimeUntilIncludesMinutesForNearFuture() {
        LocalDateTime future = LocalDateTime.now().plusMinutes(30);
        String result = ScheduledOperationService.relativeTimeUntil(future);
        assertTrue(result.contains("min"), "Expected 'min' in: " + result);
    }
}

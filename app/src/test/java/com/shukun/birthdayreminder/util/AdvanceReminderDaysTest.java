package com.shukun.birthdayreminder.util;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class AdvanceReminderDaysTest {
    @Test
    public void parseAndEncodeFiltersUnsupportedAndPreservesOrder() {
        Set<Integer> parsed = AdvanceReminderDays.parse("7, 2, 1, bad, 3, 1");
        assertEquals(AdvanceReminderDays.of(1, 3, 7), parsed);
        assertEquals("1,3,7", AdvanceReminderDays.encode(parsed));
    }

    @Test
    public void activeOffsetsAlwaysStartsWithDayOf() {
        assertEquals(Arrays.asList(0), AdvanceReminderDays.activeOffsets(AdvanceReminderDays.parse("")));
        assertEquals(Arrays.asList(0, 1, 7), AdvanceReminderDays.activeOffsets(AdvanceReminderDays.of(7, 1)));
    }

    @Test
    public void formatSummaryCoversEmptyAndSelected() {
        assertEquals("仅生日当天", AdvanceReminderDays.formatSummary(AdvanceReminderDays.parse("")));
        assertEquals("当天 + 提前 1、3 天", AdvanceReminderDays.formatSummary(AdvanceReminderDays.of(3, 1)));
    }

    @Test
    public void nextBirthdayForAdvanceMovesToNextYearOnceTriggerPassed() {
        Calendar now = Calendar.getInstance();
        now.clear();
        now.set(2026, Calendar.DECEMBER, 10, 10, 0, 0);

        // Birthday Dec 11, 3 days before = Dec 8 (already passed) -> next year Dec 11
        SolarDate adv3 = SolarDateRules.nextBirthdayForAdvance(12, 11, now.getTimeInMillis(), 3, 9, 0);
        assertEquals(new SolarDate(2027, 12, 11), adv3);

        // Birthday Dec 11, 1 day before = Dec 10 at 12:00 (not passed yet) -> this year Dec 11
        SolarDate adv1 = SolarDateRules.nextBirthdayForAdvance(12, 11, now.getTimeInMillis(), 1, 12, 0);
        assertEquals(new SolarDate(2026, 12, 11), adv1);

        long trigger = AdvanceReminderDays.triggerAtMillis(adv1, 1, new ReminderTime(12, 0));
        assertTrue(trigger > now.getTimeInMillis());
    }
}

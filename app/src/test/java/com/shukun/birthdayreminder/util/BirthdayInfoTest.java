package com.shukun.birthdayreminder.util;

import com.shukun.birthdayreminder.model.BirthdayPerson;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class BirthdayInfoTest {
    @Test
    public void upcomingAgeCalculatesTurningAge() {
        assertEquals(31, BirthdayInfo.upcomingAge(1995, new SolarDate(2026, 8, 16)));
        assertEquals(0, BirthdayInfo.upcomingAge(2026, new SolarDate(2026, 8, 16)));
    }

    @Test
    public void chineseZodiacMatchesExtendedLunarYear() {
        // extendedYear in ICU ChineseCalendar: 1984 (甲子) -> 4621 -> (4621-1)%12 = 0 -> 鼠
        assertEquals("鼠", BirthdayInfo.chineseZodiac(4621));
        assertEquals("牛", BirthdayInfo.chineseZodiac(4622));
        assertEquals("猪", BirthdayInfo.chineseZodiac(4632));
    }

    @Test
    public void matchesQueryChecksNameAndNoteCaseInsensitively() {
        BirthdayPerson person = new BirthdayPerson(
                "1", "Alice 妈妈", 1970, 5, 1, 3, 26, false, "喜欢抹茶蛋糕", true);
        assertTrue(BirthdayInfo.matchesQuery(person, ""));
        assertTrue(BirthdayInfo.matchesQuery(person, "alice"));
        assertTrue(BirthdayInfo.matchesQuery(person, "抹茶"));
        assertFalse(BirthdayInfo.matchesQuery(person, "咖啡"));
    }
}

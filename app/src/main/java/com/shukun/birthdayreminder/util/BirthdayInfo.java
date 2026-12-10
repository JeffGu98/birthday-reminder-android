package com.shukun.birthdayreminder.util;

import com.shukun.birthdayreminder.model.BirthdayPerson;

import java.util.Locale;

public final class BirthdayInfo {
    private static final String[] CHINESE_ZODIAC = {
            "鼠", "牛", "虎", "兔", "龙", "蛇",
            "马", "羊", "猴", "鸡", "狗", "猪"
    };

    private BirthdayInfo() {}

    public static int upcomingAge(int birthYear, SolarDate nextSolarBirthday) {
        if (nextSolarBirthday == null) return 0;
        return Math.max(0, nextSolarBirthday.year - birthYear);
    }

    public static String chineseZodiac(int lunarExtendedYear) {
        int index = Math.floorMod(lunarExtendedYear - 1, 12);
        return CHINESE_ZODIAC[index];
    }

    public static boolean matchesQuery(BirthdayPerson person, String rawQuery) {
        if (rawQuery == null || rawQuery.trim().isEmpty()) return true;
        String query = rawQuery.trim().toLowerCase(Locale.ROOT);
        if (person.name != null && person.name.toLowerCase(Locale.ROOT).contains(query)) {
            return true;
        }
        return person.note != null && person.note.toLowerCase(Locale.ROOT).contains(query);
    }
}

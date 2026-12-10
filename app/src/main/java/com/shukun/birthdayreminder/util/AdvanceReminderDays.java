package com.shukun.birthdayreminder.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class AdvanceReminderDays {
    public static final int[] SUPPORTED_ADVANCE = {1, 3, 7};
    public static final int[] ALL_OFFSETS = {0, 1, 3, 7};

    private AdvanceReminderDays() {}

    public static Set<Integer> parse(String stored) {
        Set<Integer> result = new LinkedHashSet<>();
        if (stored == null || stored.trim().isEmpty()) {
            return result;
        }
        for (String part : stored.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            try {
                int days = Integer.parseInt(trimmed);
                if (isSupportedAdvance(days)) {
                    result.add(days);
                }
            } catch (NumberFormatException ignored) {
                // Ignore corrupted tokens.
            }
        }
        return sortSet(result);
    }

    public static String encode(Set<Integer> days) {
        if (days == null || days.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (int candidate : SUPPORTED_ADVANCE) {
            if (days.contains(candidate)) {
                if (out.length() > 0) out.append(',');
                out.append(candidate);
            }
        }
        return out.toString();
    }

    public static List<Integer> activeOffsets(Set<Integer> advanceDays) {
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);
        if (advanceDays != null) {
            for (int candidate : SUPPORTED_ADVANCE) {
                if (advanceDays.contains(candidate)) {
                    offsets.add(candidate);
                }
            }
        }
        return Collections.unmodifiableList(offsets);
    }

    public static boolean isSupportedAdvance(int days) {
        for (int candidate : SUPPORTED_ADVANCE) {
            if (candidate == days) return true;
        }
        return false;
    }

    public static long triggerAtMillis(SolarDate birthday, int daysBefore, ReminderTime time) {
        SolarDate triggerDate = daysBefore > 0 ? birthday.plusDays(-daysBefore) : birthday;
        return triggerDate.atLocalTimeMillis(time.hour, time.minute);
    }

    public static String formatSummary(Set<Integer> advanceDays) {
        if (advanceDays == null || advanceDays.isEmpty()) {
            return "仅生日当天";
        }
        StringBuilder sb = new StringBuilder("当天 + 提前 ");
        boolean first = true;
        for (int candidate : SUPPORTED_ADVANCE) {
            if (advanceDays.contains(candidate)) {
                if (!first) sb.append("、");
                sb.append(candidate);
                first = false;
            }
        }
        sb.append(" 天");
        return sb.toString();
    }

    private static Set<Integer> sortSet(Set<Integer> raw) {
        Set<Integer> ordered = new LinkedHashSet<>();
        for (int candidate : SUPPORTED_ADVANCE) {
            if (raw.contains(candidate)) {
                ordered.add(candidate);
            }
        }
        return ordered;
    }

    public static Set<Integer> of(Integer... values) {
        return sortSet(new LinkedHashSet<>(Arrays.asList(values)));
    }
}

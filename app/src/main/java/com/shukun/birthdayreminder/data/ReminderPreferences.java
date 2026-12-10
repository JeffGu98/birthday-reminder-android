package com.shukun.birthdayreminder.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.shukun.birthdayreminder.util.AdvanceReminderDays;
import com.shukun.birthdayreminder.util.ReminderTime;

import java.util.Set;

public final class ReminderPreferences {
    private static final String PREFS = "reminder_settings";
    private static final String KEY_HOUR = "reminder_hour";
    private static final String KEY_MINUTE = "reminder_minute";
    private static final String KEY_ADVANCE_DAYS = "advance_reminder_days";

    private ReminderPreferences() {}

    public static ReminderTime get(Context context) {
        SharedPreferences prefs = prefs(context);
        return ReminderTime.fromStored(
                prefs.getInt(KEY_HOUR, ReminderTime.MIDNIGHT.hour),
                prefs.getInt(KEY_MINUTE, ReminderTime.MIDNIGHT.minute));
    }

    public static void set(Context context, ReminderTime time) {
        prefs(context).edit()
                .putInt(KEY_HOUR, time.hour)
                .putInt(KEY_MINUTE, time.minute)
                .apply();
    }

    public static Set<Integer> getAdvanceDays(Context context) {
        return AdvanceReminderDays.parse(prefs(context).getString(KEY_ADVANCE_DAYS, ""));
    }

    public static void setAdvanceDays(Context context, Set<Integer> days) {
        prefs(context).edit()
                .putString(KEY_ADVANCE_DAYS, AdvanceReminderDays.encode(days))
                .apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

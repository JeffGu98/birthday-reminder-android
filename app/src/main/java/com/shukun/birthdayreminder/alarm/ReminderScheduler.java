package com.shukun.birthdayreminder.alarm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import com.shukun.birthdayreminder.MainActivity;
import com.shukun.birthdayreminder.data.BirthdayRepository;
import com.shukun.birthdayreminder.data.ReminderPreferences;
import com.shukun.birthdayreminder.lunar.LunarCalendarService;
import com.shukun.birthdayreminder.lunar.LunarDate;
import com.shukun.birthdayreminder.model.BirthdayPerson;
import com.shukun.birthdayreminder.util.AdvanceReminderDays;
import com.shukun.birthdayreminder.util.ReminderTime;
import com.shukun.birthdayreminder.util.SolarDate;
import com.shukun.birthdayreminder.util.SolarDateRules;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ReminderScheduler {
    private static final String TAG = "BirthdayScheduler";

    public static final String EXTRA_PERSON_ID = "person_id";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_DAYS_BEFORE = "days_before";
    public static final String KIND_SOLAR = "solar";
    public static final String KIND_LUNAR = "lunar";
    public static final String KIND_BOTH = "both";
    public static final String KIND_TEST = "test";

    private static final ExecutorService SERIAL_EXECUTOR =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "birthday-scheduler-serial"));
    private static final Object LOCK = new Object();

    private final Context context;
    private final AlarmManager alarmManager;
    private final LunarCalendarService lunarService = new LunarCalendarService();

    public ReminderScheduler(Context context) {
        this.context = context.getApplicationContext();
        this.alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
    }

    public static void executeSerial(Runnable task) {
        SERIAL_EXECUTOR.execute(task);
    }

    public boolean canScheduleExact() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms();
    }

    public long rescheduleAll() {
        synchronized (LOCK) {
            long earliest = Long.MAX_VALUE;
            List<BirthdayPerson> people = new BirthdayRepository(context).getAll();
            for (BirthdayPerson person : people) {
                try {
                    long next = schedulePersonLocked(person);
                    if (next > 0 && next < earliest) {
                        earliest = next;
                    }
                } catch (RuntimeException error) {
                    Log.e(TAG, "Failed to schedule reminders for " + person.id, error);
                }
            }
            return earliest == Long.MAX_VALUE ? 0L : earliest;
        }
    }

    public long schedulePerson(BirthdayPerson person) {
        synchronized (LOCK) {
            return schedulePersonLocked(person);
        }
    }

    private long schedulePersonLocked(BirthdayPerson person) {
        cancelPersonLocked(person.id);
        if (!person.enabled) return 0L;

        ReminderTime reminderTime = ReminderPreferences.get(context);
        Set<Integer> advanceDays = ReminderPreferences.getAdvanceDays(context);
        List<Integer> offsets = AdvanceReminderDays.activeOffsets(advanceDays);
        long now = System.currentTimeMillis();
        long earliest = Long.MAX_VALUE;

        for (int daysBefore : offsets) {
            SolarDate solarDate = person.solarEnabled
                    ? SolarDateRules.nextBirthdayForAdvance(
                    person.birthMonth, person.birthDay, now, daysBefore,
                    reminderTime.hour, reminderTime.minute)
                    : null;
            SolarDate lunarDate = null;
            if (person.lunarEnabled) {
                try {
                    LunarDate lunarBirthday = new LunarDate(
                            person.lunarMonth, person.lunarDay, person.lunarLeapMonth, 1);
                    lunarDate = lunarService.nextLunarBirthdayForAdvance(
                            lunarBirthday, now, daysBefore, reminderTime.hour, reminderTime.minute);
                } catch (IllegalStateException error) {
                    Log.w(TAG, "Unable to resolve lunar date for " + person.id, error);
                }
            }

            if (solarDate != null && lunarDate != null && solarDate.equals(lunarDate)) {
                long triggerAt = AdvanceReminderDays.triggerAtMillis(solarDate, daysBefore, reminderTime);
                schedule(person.id, KIND_BOTH, daysBefore, triggerAt);
                if (triggerAt < earliest) earliest = triggerAt;
            } else {
                if (solarDate != null) {
                    long triggerAt = AdvanceReminderDays.triggerAtMillis(solarDate, daysBefore, reminderTime);
                    schedule(person.id, KIND_SOLAR, daysBefore, triggerAt);
                    if (triggerAt < earliest) earliest = triggerAt;
                }
                if (lunarDate != null) {
                    long triggerAt = AdvanceReminderDays.triggerAtMillis(lunarDate, daysBefore, reminderTime);
                    schedule(person.id, KIND_LUNAR, daysBefore, triggerAt);
                    if (triggerAt < earliest) earliest = triggerAt;
                }
            }
        }
        return earliest == Long.MAX_VALUE ? 0L : earliest;
    }

    public void scheduleTestReminder(int delaySeconds) {
        long triggerAt = System.currentTimeMillis() + Math.max(1, delaySeconds) * 1_000L;
        schedule("self_test", KIND_TEST, 0, triggerAt);
    }

    public void cancelPerson(String personId) {
        synchronized (LOCK) {
            cancelPersonLocked(personId);
        }
    }

    private void cancelPersonLocked(String personId) {
        for (int daysBefore : AdvanceReminderDays.ALL_OFFSETS) {
            cancel(personId, KIND_SOLAR, daysBefore);
            cancel(personId, KIND_LUNAR, daysBefore);
            cancel(personId, KIND_BOTH, daysBefore);
        }
    }

    private void schedule(String personId, String kind, int daysBefore, long triggerAtMillis) {
        PendingIntent pendingIntent = pendingIntent(
                personId, kind, daysBefore, PendingIntent.FLAG_UPDATE_CURRENT);
        if (canScheduleExact()) {
            try {
                PendingIntent showIntent = PendingIntent.getActivity(
                        context,
                        0,
                        new Intent(context, MainActivity.class)
                                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                );
                alarmManager.setAlarmClock(
                        new AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent),
                        pendingIntent
                );
                return;
            } catch (SecurityException error) {
                Log.w(TAG, "setAlarmClock denied, falling back to exact/inexact alarm", error);
            }
        }
        try {
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
            }
        } catch (SecurityException error) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
        }
    }

    private void cancel(String personId, String kind, int daysBefore) {
        PendingIntent pendingIntent = pendingIntent(
                personId, kind, daysBefore, PendingIntent.FLAG_NO_CREATE);
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent);
            pendingIntent.cancel();
        }
    }

    private PendingIntent pendingIntent(String personId, String kind, int daysBefore, int lookupFlag) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction("com.shukun.birthdayreminder.REMIND");
        String uriText = daysBefore == 0
                ? "birthday://reminder/" + personId + "/" + kind
                : "birthday://reminder/" + personId + "/" + kind + "/adv" + daysBefore;
        intent.setData(Uri.parse(uriText));
        intent.putExtra(EXTRA_PERSON_ID, personId);
        intent.putExtra(EXTRA_KIND, kind);
        intent.putExtra(EXTRA_DAYS_BEFORE, daysBefore);
        int flags = lookupFlag | PendingIntent.FLAG_IMMUTABLE;
        int requestCode = (personId + ':' + kind + ':' + daysBefore).hashCode() & 0x7fffffff;
        return PendingIntent.getBroadcast(context, requestCode, intent, flags);
    }
}

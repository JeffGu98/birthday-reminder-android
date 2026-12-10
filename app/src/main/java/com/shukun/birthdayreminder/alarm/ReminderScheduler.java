package com.shukun.birthdayreminder.alarm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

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

public final class ReminderScheduler {
    public static final String EXTRA_PERSON_ID = "person_id";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_DAYS_BEFORE = "days_before";
    public static final String KIND_SOLAR = "solar";
    public static final String KIND_LUNAR = "lunar";
    public static final String KIND_BOTH = "both";

    private final Context context;
    private final AlarmManager alarmManager;
    private final LunarCalendarService lunarService = new LunarCalendarService();

    public ReminderScheduler(Context context) {
        this.context = context.getApplicationContext();
        this.alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
    }

    public boolean canScheduleExact() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms();
    }

    public void rescheduleAll() {
        List<BirthdayPerson> people = new BirthdayRepository(context).getAll();
        for (BirthdayPerson person : people) {
            try {
                schedulePerson(person);
            } catch (RuntimeException error) {
                // One broken entry must not stop the remaining reminders from being scheduled.
            }
        }
    }

    public void schedulePerson(BirthdayPerson person) {
        cancelPerson(person.id);
        if (!person.enabled) return;

        ReminderTime reminderTime = ReminderPreferences.get(context);
        Set<Integer> advanceDays = ReminderPreferences.getAdvanceDays(context);
        List<Integer> offsets = AdvanceReminderDays.activeOffsets(advanceDays);
        long now = System.currentTimeMillis();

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
                    // Unresolvable lunar data falls back to solar-only if enabled.
                }
            }

            if (solarDate != null && lunarDate != null && solarDate.equals(lunarDate)) {
                schedule(person.id, KIND_BOTH, daysBefore,
                        AdvanceReminderDays.triggerAtMillis(solarDate, daysBefore, reminderTime));
            } else {
                if (solarDate != null) {
                    schedule(person.id, KIND_SOLAR, daysBefore,
                            AdvanceReminderDays.triggerAtMillis(solarDate, daysBefore, reminderTime));
                }
                if (lunarDate != null) {
                    schedule(person.id, KIND_LUNAR, daysBefore,
                            AdvanceReminderDays.triggerAtMillis(lunarDate, daysBefore, reminderTime));
                }
            }
        }
    }

    public void cancelPerson(String personId) {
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
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
        } else {
            // Keep a best-effort reminder until the user enables exact alarm access.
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

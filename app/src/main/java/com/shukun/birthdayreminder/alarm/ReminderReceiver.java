package com.shukun.birthdayreminder.alarm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.shukun.birthdayreminder.data.BirthdayRepository;
import com.shukun.birthdayreminder.model.BirthdayPerson;
import com.shukun.birthdayreminder.notify.NotificationHelper;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String personId = intent.getStringExtra(ReminderScheduler.EXTRA_PERSON_ID);
        String kind = intent.getStringExtra(ReminderScheduler.EXTRA_KIND);
        int daysBefore = intent.getIntExtra(ReminderScheduler.EXTRA_DAYS_BEFORE, 0);
        if (personId == null || kind == null) return;

        if (ReminderScheduler.KIND_TEST.equals(kind)) {
            NotificationHelper.showTest(context);
            return;
        }

        BirthdayPerson person = new BirthdayRepository(context).findById(personId);
        if (person == null || !person.enabled) return;

        NotificationHelper.show(context, person, kind, daysBefore);
        // The fired one-shot alarm is replaced with next year's occurrence.
        PendingResult pendingResult = goAsync();
        ReminderScheduler.executeSerial(() -> {
            try {
                new ReminderScheduler(context).schedulePerson(person);
            } finally {
                pendingResult.finish();
            }
        });
    }
}

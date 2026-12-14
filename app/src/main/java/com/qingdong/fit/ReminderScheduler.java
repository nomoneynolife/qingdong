package com.qingdong.fit;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import java.util.Calendar;

public final class ReminderScheduler {
    private ReminderScheduler() {}

    public static boolean canScheduleExact(Context context) {
        AlarmManager am = context.getSystemService(AlarmManager.class);
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
    }

    public static long scheduleNext(Context context) {
        DbHelper db = new DbHelper(context);
        if (!db.prefs().getBoolean(DbHelper.KEY_REMINDER, true)) {
            db.prefs().edit().remove(DbHelper.KEY_REMINDER_NEXT_AT).apply();
            return 0;
        }
        int hour = db.prefs().getInt(DbHelper.KEY_REMINDER_HOUR, 19);
        int minute = db.prefs().getInt(DbHelper.KEY_REMINDER_MINUTE, 30);
        int second = Math.max(0, Math.min(59, db.prefs().getInt(DbHelper.KEY_REMINDER_SECOND, 0)));
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(System.currentTimeMillis());
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, second);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1);
        long triggerAt = cal.getTimeInMillis();
        db.prefs().edit().putLong(DbHelper.KEY_REMINDER_NEXT_AT, triggerAt).apply();

        AlarmManager am = context.getSystemService(AlarmManager.class);
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction("com.qingdong.fit.DAILY_REMINDER");
        PendingIntent pi = PendingIntent.getBroadcast(context, 1001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                // Vivo may freeze cached apps and drop ordinary exact alarms.
                // AlarmClock alarms are treated as user-visible alarms and are
                // exempt from Doze/app standby restrictions.
                Intent show = new Intent(context, MainActivity.class);
                show.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent showPi = PendingIntent.getActivity(context, 1004, show,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(triggerAt, showPi), pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        } catch (SecurityException e) {
            // Permission may have been revoked between the check and scheduling.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        }
        return triggerAt;
    }

    public static void scheduleIn(Context context, int minutes) {
        AlarmManager am = context.getSystemService(AlarmManager.class);
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ReminderReceiver.ACTION_TEST_REMINDER);
        intent.putExtra("snooze", true);
        PendingIntent pi = PendingIntent.getBroadcast(context, 2000, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long at = System.currentTimeMillis() + Math.max(1, minutes) * 60_000L;
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                Intent show = new Intent(context, MainActivity.class);
                show.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent showPi = PendingIntent.getActivity(context, 1005, show,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, showPi), pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (SecurityException ignored) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    public static void cancel(Context context) {
        new DbHelper(context).prefs().edit().remove(DbHelper.KEY_REMINDER_NEXT_AT).apply();
        AlarmManager am = context.getSystemService(AlarmManager.class);
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction("com.qingdong.fit.DAILY_REMINDER");
        PendingIntent pi = PendingIntent.getBroadcast(context, 1001, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
    }
}

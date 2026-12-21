package com.qingdong.fit;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class ReminderScheduler {
    public static final int MAX_TIMES = 10;
    private static final int REQUEST_BASE = 1001;
    private static final String ACTION_DAILY = "com.qingdong.fit.DAILY_REMINDER";

    private ReminderScheduler() {}

    public static boolean canScheduleExact(Context context) {
        AlarmManager am = context.getSystemService(AlarmManager.class);
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
    }

    public static String formatTime(int hour, int minute, int second) {
        return String.format(Locale.CHINA, "%02d:%02d:%02d", hour, minute, second);
    }

    public static boolean isValidTime(String text) {
        if (text == null) return false;
        String[] parts = text.trim().split(":");
        if (parts.length != 3 || parts[0].length() != 2 || parts[1].length() != 2 || parts[2].length() != 2) {
            return false;
        }
        try {
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            int s = Integer.parseInt(parts[2]);
            return h >= 0 && h <= 23 && m >= 0 && m <= 59 && s >= 0 && s <= 59;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static List<String> getTimes(SharedPreferences sp) {
        List<String> list = new ArrayList<>();
        String raw = sp.getString(DbHelper.KEY_REMINDER_TIMES, null);
        if (raw != null) {
            for (String part : raw.split(",")) {
                String t = part.trim();
                if (isValidTime(t) && !list.contains(t)) list.add(t);
            }
        }
        if (list.isEmpty()) {
            int hour = Math.max(0, Math.min(23, sp.getInt(DbHelper.KEY_REMINDER_HOUR, 19)));
            int minute = Math.max(0, Math.min(59, sp.getInt(DbHelper.KEY_REMINDER_MINUTE, 30)));
            int second = Math.max(0, Math.min(59, sp.getInt(DbHelper.KEY_REMINDER_SECOND, 0)));
            list.add(formatTime(hour, minute, second));
        }
        Collections.sort(list);
        return list;
    }

    public static void saveTimes(SharedPreferences sp, List<String> times) {
        List<String> clean = new ArrayList<>();
        if (times != null) {
            for (String t : times) {
                String value = t == null ? "" : t.trim();
                if (isValidTime(value) && !clean.contains(value)) clean.add(value);
            }
        }
        if (clean.isEmpty()) clean.add("19:30:00");
        Collections.sort(clean);
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < clean.size(); i++) {
            if (i > 0) joined.append(',');
            joined.append(clean.get(i));
        }
        String[] first = clean.get(0).split(":");
        sp.edit()
                .putString(DbHelper.KEY_REMINDER_TIMES, joined.toString())
                .putInt(DbHelper.KEY_REMINDER_HOUR, Integer.parseInt(first[0]))
                .putInt(DbHelper.KEY_REMINDER_MINUTE, Integer.parseInt(first[1]))
                .putInt(DbHelper.KEY_REMINDER_SECOND, Integer.parseInt(first[2]))
                .apply();
    }

    public static long scheduleNext(Context context) {
        DbHelper db = new DbHelper(context);
        if (!db.prefs().getBoolean(DbHelper.KEY_REMINDER, true)) {
            cancel(context);
            return 0;
        }
        List<String> times = getTimes(db.prefs());
        AlarmManager am = context.getSystemService(AlarmManager.class);
        long now = System.currentTimeMillis();
        long earliest = Long.MAX_VALUE;
        for (int i = 0; i < times.size(); i++) {
            String[] parts = times.get(i).split(":");
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(now);
            cal.set(Calendar.HOUR_OF_DAY, Integer.parseInt(parts[0]));
            cal.set(Calendar.MINUTE, Integer.parseInt(parts[1]));
            cal.set(Calendar.SECOND, Integer.parseInt(parts[2]));
            cal.set(Calendar.MILLISECOND, 0);
            if (cal.getTimeInMillis() <= now) cal.add(Calendar.DAY_OF_YEAR, 1);
            long triggerAt = cal.getTimeInMillis();
            if (triggerAt < earliest) earliest = triggerAt;
            scheduleAlarm(context, am, triggerAt, i);
        }
        for (int i = times.size(); i < MAX_TIMES; i++) {
            am.cancel(alarmIntent(context, i));
        }
        if (earliest == Long.MAX_VALUE) earliest = 0;
        db.prefs().edit().putLong(DbHelper.KEY_REMINDER_NEXT_AT, earliest).apply();
        return earliest;
    }

    private static PendingIntent alarmIntent(Context context, int index) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ACTION_DAILY);
        intent.putExtra("reminderIndex", index);
        return PendingIntent.getBroadcast(context, REQUEST_BASE + index, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void scheduleAlarm(Context context, AlarmManager am, long triggerAt, int index) {
        PendingIntent pi = alarmIntent(context, index);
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
        for (int i = 0; i < MAX_TIMES; i++) {
            am.cancel(alarmIntent(context, i));
        }
    }
}

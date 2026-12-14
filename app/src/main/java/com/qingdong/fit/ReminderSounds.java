package com.qingdong.fit;

import android.content.Context;
import android.net.Uri;

public final class ReminderSounds {
    public static final String GENTLE = "gentle";
    public static final String ALARM = "alarm";
    public static final String PULSE = "pulse";
    public static final String[] KEYS = {GENTLE, ALARM, PULSE};
    public static final String[] NAMES = {"轻柔提示音", "清脆闹铃", "节奏提醒"};

    private ReminderSounds() {}

    public static String selected(DbHelper db) {
        String key = db.prefs().getString(DbHelper.KEY_REMINDER_SOUND_NAME, GENTLE);
        for (String candidate : KEYS) if (candidate.equals(key)) return key;
        return GENTLE;
    }

    public static String name(String key) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return NAMES[i];
        return NAMES[0];
    }

    public static int rawRes(String key) {
        if (ALARM.equals(key)) return R.raw.remind_alarm;
        if (PULSE.equals(key)) return R.raw.remind_pulse;
        return R.raw.remind_gentle;
    }

    public static Uri uri(Context context, String key) {
        return Uri.parse("android.resource://" + context.getPackageName() + "/" + rawRes(key));
    }
}

package com.qingdong.fit;

import android.content.Context;
import android.net.Uri;

public final class ReminderSounds {
    public static final String GENTLE = "gentle";
    public static final String ALARM = "alarm";
    public static final String PULSE = "pulse";
    public static final String CUSTOM = "custom";
    public static final String[] KEYS = {GENTLE, ALARM, PULSE, CUSTOM};
    public static final String[] NAMES = {"轻柔提示音", "清脆闹铃", "节奏提醒", "自定义音频"};

    private ReminderSounds() {}

    public static String selected(DbHelper db) {
        String key = db.prefs().getString(DbHelper.KEY_REMINDER_SOUND_NAME, GENTLE);
        if (CUSTOM.equals(key) && !ReminderMedia.exists(db, DbHelper.KEY_REMINDER_CUSTOM_AUDIO_PATH)) {
            return GENTLE;
        }
        for (String candidate : KEYS) if (candidate.equals(key)) return candidate;
        return GENTLE;
    }

    public static String name(DbHelper db, String key) {
        if (CUSTOM.equals(key)) {
            String name = db.prefs().getString(DbHelper.KEY_REMINDER_CUSTOM_AUDIO_NAME, "自定义音频");
            return name.isEmpty() ? "自定义音频" : name;
        }
        return name(key);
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

    public static Uri uri(Context context, DbHelper db, String key) {
        if (CUSTOM.equals(key)) {
            String original = db.prefs().getString(DbHelper.KEY_REMINDER_CUSTOM_AUDIO_URI, "");
            if (!original.isEmpty()) return Uri.parse(original);
        }
        return Uri.parse("android.resource://" + context.getPackageName() + "/" + rawRes(key));
    }
}

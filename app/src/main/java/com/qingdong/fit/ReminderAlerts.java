package com.qingdong.fit;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;

public final class ReminderAlerts {
    // 响铃服务专用的静音高优先级渠道：声音由 MediaPlayer 循环播放，
    // 用静音渠道可以避免系统通知音与自播铃声重复叠加。
    private static final String RINGING_CHANNEL = "reminder_ringing_v1";

    private ReminderAlerts() {}

    public static String ringingChannelId() {
        return RINGING_CHANNEL;
    }

    public static void syncRingingChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(RINGING_CHANNEL,
                "运动提醒响铃", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("响铃期间持续显示，可打开提醒页或稍后提醒");
        channel.setSound(null, null);
        channel.enableVibration(false); // 震动由服务内的 Vibrator 持续驱动
        channel.setBypassDnd(false);
        manager.createNotificationChannel(channel);
    }

    public static void syncChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        DbHelper db = new DbHelper(context);
        boolean sound = db.prefs().getBoolean(DbHelper.KEY_REMINDER_SOUND, true);
        boolean vibrate = db.prefs().getBoolean(DbHelper.KEY_REMINDER_VIBRATE, true);
        boolean fullScreen = db.prefs().getBoolean(DbHelper.KEY_REMINDER_FULL_SCREEN, true);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(channelId(context, sound),
                "每日运动提醒", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("每日运动提醒；声音、震动与全屏由应用内设置控制");
        channel.setShowBadge(true);
        channel.enableVibration(vibrate);
        channel.setVibrationPattern(vibrate ? new long[]{0, 350, 180, 350} : null);
        if (sound) {
            channel.setSound(ReminderSounds.uri(context, db, ReminderSounds.selected(db)),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        } else {
            channel.setSound(null, null);
        }
        channel.setBypassDnd(false);
        manager.createNotificationChannel(channel);
        // IMPORTANCE_HIGH is required for a reliable full-screen intent.
        if (fullScreen && channel.getImportance() < NotificationManager.IMPORTANCE_HIGH) {
            channel.setImportance(NotificationManager.IMPORTANCE_HIGH);
            manager.createNotificationChannel(channel);
        }
    }

    public static String channelId(Context context, boolean sound) {
        DbHelper db = new DbHelper(context);
        // Android does not allow changing a channel's sound after creation. Including the
        // selected sound in the ID ensures music switches and alarm-volume migration apply.
        String selected = sound ? ReminderSounds.selected(db) : "silent";
        if (ReminderSounds.CUSTOM.equals(selected)) {
            selected += "_" + Integer.toHexString(db.prefs().getString(
                    DbHelper.KEY_REMINDER_CUSTOM_AUDIO_PATH, "").hashCode());
        }
        return "reminder_" + selected + "_alarm_v1";
    }

    public static boolean hasFullScreenPermission(Context context) {
        if (Build.VERSION.SDK_INT < 34) return true;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        return manager.canUseFullScreenIntent();
    }
}

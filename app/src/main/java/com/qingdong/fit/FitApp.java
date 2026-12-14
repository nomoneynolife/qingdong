package com.qingdong.fit;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;

public final class FitApp extends Application {
    public static final String CHANNEL_WORKOUT = "workout";
    public static final String CHANNEL_REMINDER = "reminder";

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            NotificationChannel workout = new NotificationChannel(CHANNEL_WORKOUT,
                    getString(R.string.notification_channel_workout), NotificationManager.IMPORTANCE_LOW);
            workout.setDescription("运动过程中保持计时和轨迹记录");
            workout.setShowBadge(false);
            manager.createNotificationChannel(workout);

            NotificationChannel reminder = new NotificationChannel(CHANNEL_REMINDER,
                    getString(R.string.notification_channel_reminder), NotificationManager.IMPORTANCE_DEFAULT);
            reminder.setDescription("每日运动提醒");
            manager.createNotificationChannel(reminder);
        }
        ReminderAlerts.syncChannel(this);
    }
}

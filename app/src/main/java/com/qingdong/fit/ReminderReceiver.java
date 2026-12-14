package com.qingdong.fit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        DbHelper db = new DbHelper(context);
        if (db.prefs().getBoolean(DbHelper.KEY_REMINDER, true)) {
            Intent open = new Intent(context, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(context, 1002, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder = new Notification.Builder(context, FitApp.CHANNEL_REMINDER);
            } else {
                builder = new Notification.Builder(context);
            }
            builder.setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle("今天也动一动")
                    .setContentText("散步、跑步或骑行都可以，累计 30 分钟更好。")
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .setPriority(Notification.PRIORITY_DEFAULT);
            try {
                NotificationManager manager = context.getSystemService(NotificationManager.class);
                manager.notify(1002, builder.build());
            } catch (SecurityException ignored) {
                // Notification permission can be revoked at any time.
            }
        }
        ReminderScheduler.scheduleNext(context);
    }
}

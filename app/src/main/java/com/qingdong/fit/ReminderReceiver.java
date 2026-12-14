package com.qingdong.fit;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public final class ReminderReceiver extends BroadcastReceiver {
    public static final String ACTION_TEST_REMINDER = "com.qingdong.fit.TEST_REMINDER";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && "com.qingdong.fit.DISMISS_REMINDER".equals(intent.getAction())) {
            context.getSystemService(NotificationManager.class).cancel(1002);
            return;
        }
        DbHelper db = new DbHelper(context);
        boolean snooze = intent != null && intent.getBooleanExtra("snooze", false);
        boolean test = intent != null && ACTION_TEST_REMINDER.equals(intent.getAction()) && !snooze;
        if (!test && !db.prefs().getBoolean(DbHelper.KEY_REMINDER, true)) return;
        if (test) {
            // A direct test must work even when Android declines to show a full-screen
            // notification while the screen is already on.
            Intent testPage = new Intent(context, ReminderActivity.class);
            testPage.putExtra(ReminderActivity.EXTRA_TEST, true);
            testPage.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                context.startActivity(testPage);
            } catch (Exception ignored) {
                // Background activity restrictions can still apply outside the app.
            }
            return;
        }

        ReminderAlerts.syncChannel(context);
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(context, 1002, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent fullScreen = new Intent(context, ReminderActivity.class);
        fullScreen.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent fullPi = PendingIntent.getActivity(context, 1003, fullScreen,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        // Exact alarms temporarily allow background activity starts. Launching directly
        // turns the screen on even when vivo declines the notification's full-screen intent.
        // The high-importance alarm notification remains as a fallback if the OS blocks it.
        boolean showFullScreen = Build.VERSION.SDK_INT < 34
                || (db.prefs().getBoolean(DbHelper.KEY_REMINDER_FULL_SCREEN, true)
                && ReminderAlerts.hasFullScreenPermission(context));
        boolean pageStarted = false;
        if (showFullScreen) {
            try {
                context.startActivity(fullScreen);
                pageStarted = true;
            } catch (Exception ignored) {
                // Notification full-screen intent may still work on restricted devices.
            }
        }
        Intent dismiss = new Intent("com.qingdong.fit.DISMISS_REMINDER");
        dismiss.setPackage(context.getPackageName());
        PendingIntent dismissPi = PendingIntent.getBroadcast(context, 1004, dismiss,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(context,
                ReminderAlerts.channelId(context, db.prefs().getBoolean(DbHelper.KEY_REMINDER_SOUND, true)))
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("今天也动一动")
                .setContentText("散步、跑步或骑行都可以，完成每日目标更好。")
                .setStyle(new Notification.BigTextStyle().bigText(
                        "放下手机，出去活动一下吧。散步、跑步或骑行都可以，完成每日目标更好。"))
                .setCategory(Notification.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .addAction(0, "知道了", dismissPi)
                .setPriority(Notification.PRIORITY_HIGH);
        if (showFullScreen && !pageStarted) {
            builder.setFullScreenIntent(fullPi, true);
        }
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager.areNotificationsEnabled()) manager.notify(1002, builder.build());
        } catch (SecurityException ignored) {
            // The user can revoke notification permission at any time.
        }
        ReminderScheduler.scheduleNext(context);
    }
}

package com.qingdong.fit;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class ReminderReceiver extends BroadcastReceiver {
    public static final String ACTION_TEST_REMINDER = "com.qingdong.fit.TEST_REMINDER";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && "com.qingdong.fit.DISMISS_REMINDER".equals(intent.getAction())) {
            ReminderService.stop(context);
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            manager.cancel(1002); // 兼容旧版本遗留的通知
            return;
        }

        DbHelper db = new DbHelper(context);
        boolean snooze = intent != null && intent.getBooleanExtra("snooze", false);
        boolean test = intent != null && ACTION_TEST_REMINDER.equals(intent.getAction()) && !snooze;
        if (!test && !db.prefs().getBoolean(DbHelper.KEY_REMINDER, true)) {
            ReminderService.stop(context);
            return;
        }

        if (test) {
            // 测试提醒：从设置页前台直接打开测试页，页面自己播放声光，不走服务。
            Intent testPage = new Intent(context, ReminderActivity.class);
            testPage.putExtra(ReminderActivity.EXTRA_TEST, true);
            testPage.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                context.startActivity(testPage);
            } catch (Exception ignored) {
            }
            return;
        }

        // 正式每日提醒（含稍后提醒）：交给前台服务持续响铃震动并拉起全屏页，
        // 这样即使页面被后台启动限制拦住，闹钟依然会响。
        ReminderAlerts.syncChannel(context);
        ReminderService.start(context);
        ReminderScheduler.scheduleNext(context);
    }
}

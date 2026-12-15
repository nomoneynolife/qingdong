package com.qingdong.fit;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * 独立的“闹钟”响铃服务。
 *
 * <p>把声音与震动从 ReminderActivity 中搬出来，这样即使全屏页面因为后台启动限制
 * 打不开（亮屏、后台被冻结、厂商拦截），依然能像真正的闹钟一样持续响铃震动。
 * 前台服务通知本身带 FullScreenIntent，锁屏时可以兜底弹出提醒页面。</p>
 */
public final class ReminderService extends Service {
    public static final String ACTION_ALARM = "com.qingdong.fit.REMINDER_ALARM";
    public static final String ACTION_STOP = "com.qingdong.fit.REMINDER_STOP";
    public static final String ACTION_SNOOZE = "com.qingdong.fit.REMINDER_SNOOZE";

    private static final int NOTIFICATION_ID = 1005;
    private static final long RING_DURATION_MS = 120_000L; // 最多响 2 分钟，避免无限响

    private MediaPlayer player;
    private Vibrator vibrator;
    private PowerManager.WakeLock wakeLock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::stopSelf;

    public static void start(Context context) {
        Intent intent = new Intent(context, ReminderService.class);
        intent.setAction(ACTION_ALARM);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (Exception ignored) {
            // 极端机型拒绝前台服务时，退回普通服务仍可响铃（只是保活变弱）。
            try {
                context.startService(intent);
            } catch (Exception ignoredAgain) {
            }
        }
    }

    public static void stop(Context context) {
        Intent intent = new Intent(context, ReminderService.class);
        intent.setAction(ACTION_STOP);
        try {
            context.startService(intent);
        } catch (Exception ignored) {
            context.stopService(new Intent(context, ReminderService.class));
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SNOOZE.equals(action)) {
            stopSelf();
            ReminderScheduler.scheduleIn(this, 10);
            return START_NOT_STICKY;
        }
        startRinging();
        return START_NOT_STICKY;
    }

    private void startRinging() {
        DbHelper db = new DbHelper(this);
        ReminderAlerts.syncRingingChannel(this);
        Notification notification = buildNotification(db);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception ignored) {
            // 某些 ROM 会拒绝特殊用途前台服务，响铃逻辑不依赖通知是否成功。
        }

        acquireWakeLock();
        playSoundAndVibration(db);
        handler.removeCallbacks(timeout);
        handler.postDelayed(timeout, RING_DURATION_MS);
        openPage();
    }

    private Notification buildNotification(DbHelper db) {
        Intent open = new Intent(this, ReminderActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 1101, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, ReminderService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1102, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent snooze = new Intent(this, ReminderService.class);
        snooze.setAction(ACTION_SNOOZE);
        PendingIntent snoozePi = PendingIntent.getService(this, 1103, snooze,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(this,
                ReminderAlerts.ringingChannelId())
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("今天也动一动")
                .setContentText("散步、跑步或骑行都可以，点击打开提醒")
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(0, "知道了", stopPi)
                .addAction(0, "稍后提醒", snoozePi)
                .setPriority(Notification.PRIORITY_HIGH);
        if (db.prefs().getBoolean(DbHelper.KEY_REMINDER_FULL_SCREEN, true)
                && ReminderAlerts.hasFullScreenPermission(this)) {
            builder.setFullScreenIntent(openPi, true);
        }
        return builder.build();
    }

    private void playSoundAndVibration(DbHelper db) {
        try {
            if (db.prefs().getBoolean(DbHelper.KEY_REMINDER_SOUND, true)) {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                String selected = ReminderSounds.selected(db);
                if (ReminderSounds.CUSTOM.equals(selected)) {
                    player.setDataSource(db.prefs().getString(
                            DbHelper.KEY_REMINDER_CUSTOM_AUDIO_PATH, ""));
                } else {
                    try (AssetFileDescriptor fd = getResources().openRawResourceFd(
                            ReminderSounds.rawRes(selected))) {
                        player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
                    }
                }
                player.setLooping(true);
                player.setVolume(1.0f, 1.0f);
                player.prepare();
                player.start();
            }
            if (db.prefs().getBoolean(DbHelper.KEY_REMINDER_VIBRATE, true)) {
                vibrator = getSystemService(Vibrator.class);
                if (vibrator != null && vibrator.hasVibrator()) {
                    vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 450, 250}, 0));
                }
            }
        } catch (Exception ignored) {
            // 系统拦截音频或震动时，至少保留前台通知作为可见提醒。
        }
    }

    private void openPage() {
        Intent page = new Intent(this, ReminderActivity.class);
        page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            // 前台服务状态下后台启动 Activity 的限制会放宽；失败还有 FullScreenIntent 兜底。
            startActivity(page);
        } catch (Exception ignored) {
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "qingdong:reminder");
                wakeLock.acquire(RING_DURATION_MS + 5_000L);
            }
        } catch (Exception ignored) {
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(timeout);
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
            }
            player.release();
            player = null;
        }
        if (vibrator != null) {
            vibrator.cancel();
            vibrator = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
            wakeLock = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}

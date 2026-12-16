package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.content.res.AssetFileDescriptor;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class ReminderActivity extends Activity {
    public static final String EXTRA_TEST = "test_reminder";
    private MediaPlayer player;
    private Vibrator vibrator;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean test = getIntent().getBooleanExtra(EXTRA_TEST, false);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        DbHelper db = new DbHelper(this);
        LinearLayout root = Ui.vertical(this);
        root.setGravity(Gravity.CENTER);
        // 半透明遮罩：既保证文字可读，又能透出底层提醒背景（正式提醒与测试提醒一致）。
        root.setBackgroundColor(0xC6101820);
        int p = Ui.dp(this, 28);
        root.setPadding(p, p, p, p);
        TextView title = Ui.text(this, test ? "提醒测试" : "今天也动一动", 30, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        root.addView(Ui.spacer(this, 14));
        TextView body = Ui.text(this, test
                ? "全屏页面已打开\n声音：" + (db.prefs().getBoolean(DbHelper.KEY_REMINDER_SOUND, true)
                        ? ReminderSounds.name(db, ReminderSounds.selected(db)) : "关")
                + (db.prefs().getBoolean(DbHelper.KEY_REMINDER_SOUND, true) ? "（使用闹钟音量）" : "")
                + "\n震动：" + (db.prefs().getBoolean(DbHelper.KEY_REMINDER_VIBRATE, true) ? "持续震动" : "关")
                : "现在出去活动一下吧\n散步、跑步或骑行都可以", 17, Ui.MUTED, false);
        body.setGravity(Gravity.CENTER);
        root.addView(body);
        root.addView(Ui.spacer(this, 30));
        Button start = Ui.button(this, "去开始运动", true);
        start.setOnClickListener(v -> {
            ReminderService.stop(this);
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(open);
            finish();
        });
        root.addView(start, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(Ui.spacer(this, 12));
        Button later = Ui.button(this, "稍后提醒", false);
        later.setOnClickListener(v -> {
            new AlertDialog.Builder(this).setTitle("稍后提醒")
                    .setItems(new String[]{"10 分钟后", "30 分钟后", "1 小时后"}, (d, which) -> {
                        int[] minutes = {10, 30, 60};
                        ReminderService.stop(this);
                        ReminderScheduler.scheduleIn(this, minutes[which]);
                        getSystemService(android.app.NotificationManager.class).cancel(1002);
                        finish();
                    }).show();
        });
        root.addView(later, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(Ui.spacer(this, 12));
        TextView dismiss = Ui.text(this, "今天不再提醒", 14, Ui.MUTED, false);
        dismiss.setGravity(Gravity.CENTER);
        dismiss.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        dismiss.setOnClickListener(v -> {
            ReminderService.stop(this);
            getSystemService(android.app.NotificationManager.class).cancel(1002);
            finish();
        });
        root.addView(dismiss);
        if (test) {
            root.addView(Ui.spacer(this, 18));
            TextView testService = Ui.text(this, "测试后台响铃（随后锁屏/切到微信验证）", 14, Ui.MINT, true);
            testService.setGravity(android.view.Gravity.CENTER);
            testService.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            testService.setOnClickListener(v -> {
                // 关掉页面自带的响铃，改用服务响铃；然后退到后台，验证页面关闭后闹钟依然在响。
                if (player != null) { player.stop(); player.release(); player = null; }
                if (vibrator != null) { vibrator.cancel(); vibrator = null; }
                ReminderService.start(this);
                finish();
            });
            root.addView(testService);
        }
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Ui.BG);
        // 背景对正式提醒与测试提醒一视同仁：原先只在 test 分支添加，导致锁屏弹出的
        // 全屏正式提醒没有背景图，只有测试页有。
        ReminderBackgroundView background = new ReminderBackgroundView(this);
        String customBackground = db.prefs().getString(DbHelper.KEY_REMINDER_BACKGROUND_PATH, "");
        if (customBackground.isEmpty() || !new java.io.File(customBackground).isFile()) {
            background.showDefault();
        } else {
            background.showFile(customBackground);
        }
        frame.addView(background, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(frame);
        Ui.applyInsets(frame);
        // 正式提醒的声光由 ReminderService 独立持续播放（即使本页面打不开也会响），
        // 这里只在“测试提醒”这种不走服务的情况下由页面自己播放，避免双重声音。
        if (test) playAlert(db);
    }

    private void playAlert(DbHelper db) {
        try {
            if (db.prefs().getBoolean(DbHelper.KEY_REMINDER_SOUND, true)) {
                // Set alarm attributes BEFORE attaching a data source. MediaPlayer.create()
                // first creates a default (media) player; on some vivo systems that initial
                // routing keeps the player muted when media volume is muted.
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                String selectedSound = ReminderSounds.selected(db);
                if (ReminderSounds.CUSTOM.equals(selectedSound)) {
                    player.setDataSource(db.prefs().getString(DbHelper.KEY_REMINDER_CUSTOM_AUDIO_PATH, ""));
                } else {
                    try (AssetFileDescriptor fd = getResources().openRawResourceFd(
                            ReminderSounds.rawRes(selectedSound))) {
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
                    vibrator.vibrate(VibrationEffect.createWaveform(
                            new long[]{0, 450, 250}, 0));
                }
            }
        } catch (Exception ignored) {
            // Keep the visual reminder usable if the OS blocks audio or vibration.
        }
    }

    @Override protected void onDestroy() {
        if (player != null) {
            player.stop();
            player.release();
            player = null;
        }
        if (vibrator != null) vibrator.cancel();
        super.onDestroy();
    }
}

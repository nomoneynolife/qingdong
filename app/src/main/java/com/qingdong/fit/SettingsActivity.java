package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class SettingsActivity extends Activity {
    private static final int REQ_EXPORT = 3001;
    private static final int REQ_IMPORT = 3002;
    private static final int REQ_NOTIFICATIONS = 3003;
    private static final int REQ_EXACT_ALARM = 3004;
    private static final int REQ_FULL_SCREEN = 3005;
    private static final int REQ_CUSTOM_AUDIO = 3006;
    private static final int REQ_CUSTOM_BACKGROUND = 3007;
    private DbHelper db;
    private Switch reminder;
    private TextView dailyGoal, batteryStatus, fullScreenStatus, autoStartStatus,
            reminderStatus, reminderMusic, reminderBackground;
    private Switch fullScreenSwitch, soundSwitch, vibrateSwitch;
    private LinearLayout reminderDetails, reminderTimesBox;
    private android.widget.Button reminderDetailsButton;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = new DbHelper(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 22);
        root.setPadding(p, p, p, p);
        scroll.addView(root);
        setContentView(scroll);
        Ui.applyInsets(scroll);

        root.addView(Ui.text(this, "设置与迁移", 25, Ui.TEXT, true));
        root.addView(Ui.text(this, "所有数据默认只保存在本机，导出文件请妥善保管。", 13, Ui.MUTED, false));
        root.addView(Ui.spacer(this, 18));

        LinearLayout remindCard = Ui.card(this);
        remindCard.addView(Ui.text(this, "每日运动提醒", 17, Ui.TEXT, true));
        remindCard.addView(Ui.spacer(this, 8));
        reminder = new Switch(this);
        reminder.setTextColor(Ui.TEXT);
        reminder.setText("每天提醒我运动");
        reminder.setChecked(db.prefs().getBoolean(DbHelper.KEY_REMINDER, true));
        reminder.setOnCheckedChangeListener((v, checked) -> {
            db.prefs().edit().putBoolean(DbHelper.KEY_REMINDER, checked).apply();
            if (checked) ReminderScheduler.scheduleNext(this); else ReminderScheduler.cancel(this);
        });
        remindCard.addView(reminder);
        reminderDetailsButton = Ui.button(this, "提醒方式  ▼", false);
        reminderDetailsButton.setOnClickListener(v -> {
            boolean show = reminderDetails.getVisibility() != View.VISIBLE;
            reminderDetails.setVisibility(show ? View.VISIBLE : View.GONE);
            reminderDetailsButton.setText(show ? "提醒方式  ▲" : "提醒方式  ▼");
        });
        remindCard.addView(Ui.spacer(this, 10));
        remindCard.addView(reminderDetailsButton);
        reminderDetails = Ui.vertical(this);
        reminderDetails.setVisibility(View.GONE);
        reminderDetails.addView(Ui.text(this, "提醒方式", 13, Ui.MUTED, true));
        reminderDetails.addView(Ui.spacer(this, 8));
        fullScreenSwitch = reminderSwitch("全屏提醒（锁屏时也可显示）", DbHelper.KEY_REMINDER_FULL_SCREEN, true);
        soundSwitch = reminderSwitch("提醒声音", DbHelper.KEY_REMINDER_SOUND, true);
        vibrateSwitch = reminderSwitch("提醒震动", DbHelper.KEY_REMINDER_VIBRATE, true);
        reminderDetails.addView(fullScreenSwitch);
        reminderDetails.addView(soundSwitch);
        reminderDetails.addView(vibrateSwitch);
        reminderMusic = Ui.text(this, "提醒音乐  " + ReminderSounds.name(db, ReminderSounds.selected(db)) + "  ›",
                14, Ui.MINT, true);
        reminderMusic.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 6));
        reminderMusic.setOnClickListener(v -> pickReminderSound());
        reminderDetails.addView(reminderMusic);
        reminderBackground = Ui.text(this, "提醒背景  " + backgroundName() + "  ›", 14, Ui.MINT, true);
        reminderBackground.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 6));
        reminderBackground.setOnClickListener(v -> pickReminderBackground());
        reminderDetails.addView(reminderBackground);
        reminderStatus = Ui.text(this, "", 12, Ui.ORANGE, false);
        reminderDetails.addView(reminderStatus);
        android.widget.Button permissions = Ui.button(this, "检查提醒权限", false);
        permissions.setOnClickListener(v -> openReminderPermissions());
        reminderDetails.addView(Ui.spacer(this, 12));
        reminderDetails.addView(permissions);
        reminderDetails.addView(Ui.spacer(this, 12));
        android.widget.Button test = Ui.button(this, "立即测试提醒", false);
        test.setOnClickListener(v -> {
            ReminderAlerts.syncChannel(this);
            Intent intent = new Intent(this, ReminderActivity.class);
            intent.putExtra(ReminderActivity.EXTRA_TEST, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        });
        reminderDetails.addView(test);
        remindCard.addView(reminderDetails);
        reminderTimesBox = Ui.vertical(this);
        reminderTimesBox.setPadding(0, Ui.dp(this, 14), 0, 0);
        remindCard.addView(reminderTimesBox);
        renderReminderTimes();
        dailyGoal = Ui.text(this, "每日目标  " + db.prefs().getInt(DbHelper.KEY_DAILY_GOAL, 30) + " 分钟", 14, Ui.MINT, true);
        dailyGoal.setPadding(0, Ui.dp(this, 12), 0, 0);
        dailyGoal.setOnClickListener(v -> pickGoal());
        remindCard.addView(dailyGoal);
        root.addView(remindCard);

        LinearLayout surviveCard = Ui.card(this);
        surviveCard.addView(Ui.text(this, "后台记录可靠性", 17, Ui.TEXT, true));
        surviveCard.addView(Ui.spacer(this, 8));
        surviveCard.addView(Ui.text(this, "运动中使用前台服务持续记录；系统回收后会尝试恢复。建议关闭电池优化，并在厂商设置中允许自启动和后台定位。", 13, Ui.MUTED, false));
        batteryStatus = Ui.text(this, batteryText(), 13, Ui.ORANGE, true);
        batteryStatus.setPadding(0, Ui.dp(this, 12), 0, 0);
        surviveCard.addView(batteryStatus);
        fullScreenStatus = Ui.text(this, fullScreenText(), 13, Ui.MINT, true);
        fullScreenStatus.setPadding(0, Ui.dp(this, 10), 0, 0);
        fullScreenStatus.setOnClickListener(v -> openFullScreenSettings());
        surviveCard.addView(fullScreenStatus);
        TextView lockScreenStatus = Ui.text(this, "锁屏显示：需手动确认（厂商设置）  ›", 13, Ui.MINT, true);
        lockScreenStatus.setPadding(0, Ui.dp(this, 10), 0, 0);
        lockScreenStatus.setOnClickListener(v -> openAppSettings("请在应用信息 → 权限管理中找到“锁屏显示”，并允许轻动在锁屏上显示。"));
        surviveCard.addView(lockScreenStatus);
        autoStartStatus = Ui.text(this, "应用自启动：需手动确认（厂商设置）  ›", 13, Ui.MINT, true);
        autoStartStatus.setPadding(0, Ui.dp(this, 10), 0, 0);
        autoStartStatus.setOnClickListener(v -> openAppSettings("请在应用信息中找到“自启动”，并允许轻动后台运行。"));
        surviveCard.addView(autoStartStatus);
        surviveCard.addView(Ui.spacer(this, 8));
        surviveCard.addView(Ui.text(this, "锁屏弹窗需同时开启“全屏通知”和“锁屏显示”两个权限，缺一不可；锁屏显示与自启动为厂商权限，没有统一读取接口，请以系统设置中的实际开关为准。", 12, Ui.MUTED, false));
        surviveCard.addView(Ui.spacer(this, 12));
        android.widget.Button battery = Ui.button(this, "申请忽略电池优化", false);
        battery.setOnClickListener(v -> requestBatteryWhitelist());
        surviveCard.addView(battery);
        surviveCard.addView(Ui.spacer(this, 12));
        android.widget.Button appSettings = Ui.button(this, "打开应用系统设置", false);
        appSettings.setOnClickListener(v -> openAppSettings("请检查自启动和后台运行权限。"));
        surviveCard.addView(appSettings);
        root.addView(surviveCard);

        DbHelper.Profile profile = db.getProfile();
        if (profile != null) {
            LinearLayout profileCard = Ui.card(this);
            profileCard.addView(Ui.text(this, "个人资料", 17, Ui.TEXT, true));
            profileCard.addView(Ui.text(this, "姓名和性别会显示在主界面的问候语中。", 12, Ui.MUTED, false));
            profileCard.addView(Ui.label(this, "姓名"));
            android.widget.EditText nameInput = Ui.input(this, "请输入姓名或昵称");
            nameInput.setText(profile.name);
            nameInput.setSingleLine(true);
            profileCard.addView(nameInput);
            profileCard.addView(Ui.spacer(this, 14));
            profileCard.addView(Ui.label(this, "性别"));
            android.widget.Spinner genderSpinner = new android.widget.Spinner(this);
            genderSpinner.setAdapter(new android.widget.ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, new String[]{"男", "女"}));
            genderSpinner.setSelection("女".equals(profile.gender) ? 1 : 0);
            genderSpinner.setBackground(Ui.shape(Ui.SURFACE_2, 14, Ui.color("#29405D"), 1));
            genderSpinner.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
            profileCard.addView(genderSpinner);
            profileCard.addView(Ui.spacer(this, 16));
            android.widget.Button saveProfile = Ui.button(this, "保存个人资料", true);
            saveProfile.setOnClickListener(v -> {
                String name = nameInput.getText().toString().trim();
                if (name.isEmpty()) {
                    Toast.makeText(this, "请输入姓名或昵称", Toast.LENGTH_SHORT).show();
                    return;
                }
                String gender = genderSpinner.getSelectedItemPosition() == 0 ? "男" : "女";
                db.updateProfile(name, gender);
                Toast.makeText(this, "个人资料已保存", Toast.LENGTH_SHORT).show();
            });
            profileCard.addView(saveProfile);
            root.addView(profileCard);
        }

        LinearLayout dataCard = Ui.card(this);
        dataCard.addView(Ui.text(this, "数据迁移", 17, Ui.TEXT, true));
        dataCard.addView(Ui.spacer(this, 8));
        dataCard.addView(Ui.text(this, "导出包含健康基线、复测数据、运动记录和轨迹。导入会替换当前全部数据。", 13, Ui.MUTED, false));
        dataCard.addView(Ui.spacer(this, 12));
        android.widget.Button export = Ui.button(this, "导出备份 JSON", true);
        export.setOnClickListener(v -> exportData());
        dataCard.addView(export);
        dataCard.addView(Ui.spacer(this, 12));
        android.widget.Button importButton = Ui.button(this, "导入备份", false);
        importButton.setOnClickListener(v -> confirmImport());
        dataCard.addView(importButton);
        root.addView(dataCard);

        LinearLayout about = Ui.card(this);
        about.addView(Ui.text(this, "轻动 " + appVersionName(), 16, Ui.TEXT, true));
        about.addView(Ui.text(this, "本地优先 · 无账号 · 可迁移\n健康指标仅供参考，不构成医疗建议。", 12, Ui.MUTED, false));
        root.addView(about);
    }

    private String appVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private Switch reminderSwitch(String label, String key, boolean defaultValue) {
        Switch view = new Switch(this);
        view.setText(label);
        view.setTextColor(Ui.TEXT);
        view.setChecked(db.prefs().getBoolean(key, defaultValue));
        view.setOnCheckedChangeListener((v, checked) -> {
            db.prefs().edit().putBoolean(key, checked).apply();
            ReminderAlerts.syncChannel(this);
            updateReminderStatus();
        });
        return view;
    }

    private void pickReminderSound() {
        String selected = ReminderSounds.selected(db);
        boolean hasCustom = ReminderMedia.exists(db, DbHelper.KEY_REMINDER_CUSTOM_AUDIO_PATH);
        String[] items = {
                ReminderSounds.NAMES[0], ReminderSounds.NAMES[1], ReminderSounds.NAMES[2],
                hasCustom ? ReminderSounds.name(db, ReminderSounds.CUSTOM) : "自定义音频（未选择）",
                "从设备选择音频…"
        };
        int checked = 0;
        for (int i = 0; i < ReminderSounds.KEYS.length; i++) {
            if (ReminderSounds.KEYS[i].equals(selected)) checked = i;
        }
        new AlertDialog.Builder(this).setTitle("选择提醒音乐")
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    if (which == 4) {
                        openCustomAudioPicker();
                    } else if (which == 3) {
                        if (hasCustom) selectCustomAudio();
                        else openCustomAudioPicker();
                    } else {
                        db.prefs().edit().putString(DbHelper.KEY_REMINDER_SOUND_NAME,
                                ReminderSounds.KEYS[which]).apply();
                        refreshMediaLabels();
                        ReminderAlerts.syncChannel(this);
                    }
                    dialog.dismiss();
                }).setNegativeButton("取消", null).show();
    }

    private void openCustomAudioPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*"});
        startActivityForResult(intent, REQ_CUSTOM_AUDIO);
    }

    private void selectCustomAudio() {
        db.prefs().edit().putString(DbHelper.KEY_REMINDER_SOUND_NAME, ReminderSounds.CUSTOM).apply();
        refreshMediaLabels();
        ReminderAlerts.syncChannel(this);
        Toast.makeText(this, "已使用自定义提醒音频", Toast.LENGTH_SHORT).show();
    }

    private void pickReminderBackground() {
        String[] items = {"默认减肥动态 GIF", "从设备选择图片或 GIF…"};
        new AlertDialog.Builder(this).setTitle("提醒背景")
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        db.prefs().edit().remove(DbHelper.KEY_REMINDER_BACKGROUND_PATH)
                                .remove(DbHelper.KEY_REMINDER_BACKGROUND_NAME).apply();
                        refreshMediaLabels();
                    } else {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("image/*");
                        startActivityForResult(intent, REQ_CUSTOM_BACKGROUND);
                    }
                    dialog.dismiss();
                }).show();
    }

    private String backgroundName() {
        String path = db.prefs().getString(DbHelper.KEY_REMINDER_BACKGROUND_PATH, "");
        if (path.isEmpty() || !new java.io.File(path).isFile()) return "默认减肥动态 GIF";
        String name = db.prefs().getString(DbHelper.KEY_REMINDER_BACKGROUND_NAME, "本机图片");
        return name.isEmpty() ? "本机图片" : name;
    }

    private void refreshMediaLabels() {
        reminderMusic.setText("提醒音乐  " + ReminderSounds.name(db, ReminderSounds.selected(db)) + "  ›");
        reminderBackground.setText("提醒背景  " + backgroundName() + "  ›");
    }

    private void openReminderPermissions() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
            return;
        }
        if (Build.VERSION.SDK_INT >= 31 && !ReminderScheduler.canScheduleExact(this)) {
            try {
                startActivityForResult(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + getPackageName())), REQ_EXACT_ALARM);
            } catch (Exception e) {
                Toast.makeText(this, "请在系统设置中允许闹钟和提醒", Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (fullScreenSwitch.isChecked() && !ReminderAlerts.hasFullScreenPermission(this)) {
            try {
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:" + getPackageName())), REQ_FULL_SCREEN);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
            return;
        }
        ReminderScheduler.scheduleNext(this);
        updateReminderStatus();
        Toast.makeText(this, "提醒权限正常，已重新校准下一次提醒", Toast.LENGTH_SHORT).show();
    }

    private void updateReminderStatus() {
        if (reminderStatus == null) return;
        StringBuilder status = new StringBuilder();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) status.append("通知权限未开启\n");
        if (!ReminderScheduler.canScheduleExact(this)) status.append("精确闹钟未开启，提醒可能延迟\n");
        if (fullScreenSwitch.isChecked() && !ReminderAlerts.hasFullScreenPermission(this)) {
            status.append("全屏通知权限未开启，将使用普通通知");
        }
        if (status.length() == 0) {
            long next = db.prefs().getLong(DbHelper.KEY_REMINDER_NEXT_AT, 0);
            int count = ReminderScheduler.getTimes(db.prefs()).size();
            status.append(reminder.isChecked() && next > 0
                    ? "提醒正常 · 每日 " + count + " 次 · 下次 " + new java.text.SimpleDateFormat("MM月dd日 HH:mm",
                            java.util.Locale.CHINA).format(new java.util.Date(next))
                    : "提醒权限正常 · 每日提醒已关闭");
        }
        reminderStatus.setText(status.toString());
    }

    private void renderReminderTimes() {
        if (reminderTimesBox == null) return;
        reminderTimesBox.removeAllViews();
        java.util.List<String> times = ReminderScheduler.getTimes(db.prefs());
        reminderTimesBox.addView(Ui.text(this, "提醒时间（可添加多个）", 13, Ui.MUTED, true));
        for (int i = 0; i < times.size(); i++) {
            final int index = i;
            String value = times.get(i);
            LinearLayout row = Ui.horizontal(this);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = Ui.dp(this, 10);
            row.setLayoutParams(rowLp);
            TextView timeView = Ui.text(this, "提醒时间  " + value + "  ›", 14, Ui.MINT, true);
            timeView.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            timeView.setOnClickListener(v -> pickTime(index));
            row.addView(timeView);
            TextView delete = Ui.text(this, "删除", 13, Ui.ORANGE, true);
            delete.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
            delete.setOnClickListener(v -> deleteTime(index));
            row.addView(delete);
            reminderTimesBox.addView(row);
        }
        android.widget.Button add = Ui.button(this, "＋ 添加提醒时间", false);
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = Ui.dp(this, 12);
        add.setLayoutParams(addLp);
        add.setOnClickListener(v -> pickTime(-1));
        reminderTimesBox.addView(add);
    }

    private void deleteTime(int index) {
        java.util.List<String> times = ReminderScheduler.getTimes(db.prefs());
        if (times.size() <= 1) {
            Toast.makeText(this, "至少保留一个提醒时间", Toast.LENGTH_SHORT).show();
            return;
        }
        if (index < 0 || index >= times.size()) return;
        times.remove(index);
        ReminderScheduler.saveTimes(db.prefs(), times);
        ReminderScheduler.scheduleNext(this);
        renderReminderTimes();
        updateReminderStatus();
    }

    private void pickTime(int editIndex) {
        java.util.List<String> times = ReminderScheduler.getTimes(db.prefs());
        String current = (editIndex >= 0 && editIndex < times.size())
                ? times.get(editIndex)
                : ReminderScheduler.formatTime(
                        db.prefs().getInt(DbHelper.KEY_REMINDER_HOUR, 19),
                        db.prefs().getInt(DbHelper.KEY_REMINDER_MINUTE, 30),
                        db.prefs().getInt(DbHelper.KEY_REMINDER_SECOND, 0));
        String[] parts = current.split(":");
        int h = Integer.parseInt(parts[0]);
        int m = Integer.parseInt(parts[1]);
        int s = Integer.parseInt(parts[2]);
        NumberPicker hourPicker = numberPicker(h, 0, 23);
        NumberPicker minutePicker = numberPicker(m, 0, 59);
        NumberPicker secondPicker = numberPicker(s, 0, 59);

        LinearLayout row = Ui.vertical(this);
        row.setGravity(android.view.Gravity.CENTER);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), 0);
        LinearLayout pickers = new LinearLayout(this);
        pickers.setGravity(android.view.Gravity.CENTER);
        pickers.addView(hourPicker);
        pickers.addView(timeSeparator(":"));
        pickers.addView(minutePicker);
        pickers.addView(timeSeparator(":"));
        pickers.addView(secondPicker);
        row.addView(pickers);
        row.addView(Ui.text(this, "时          分          秒", 12, Ui.MUTED, false));

        new AlertDialog.Builder(this)
                .setTitle(editIndex >= 0 ? "修改提醒时间" : "添加提醒时间")
                .setView(row)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (dialog, which) -> {
                    int hour = hourPicker.getValue();
                    int minute = minutePicker.getValue();
                    int second = secondPicker.getValue();
                    String value = ReminderScheduler.formatTime(hour, minute, second);
                    java.util.List<String> latest = ReminderScheduler.getTimes(db.prefs());
                    for (int i = 0; i < latest.size(); i++) {
                        if (i != editIndex && latest.get(i).equals(value)) {
                            Toast.makeText(this, "该时间已存在，请选择其他时间", Toast.LENGTH_SHORT).show();
                            return;
                        }
                    }
                    if (editIndex >= 0 && editIndex < latest.size()) {
                        latest.set(editIndex, value);
                    } else {
                        if (latest.size() >= ReminderScheduler.MAX_TIMES) {
                            Toast.makeText(this, "最多添加 " + ReminderScheduler.MAX_TIMES + " 个提醒时间", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        latest.add(value);
                    }
                    ReminderScheduler.saveTimes(db.prefs(), latest);
                    ReminderScheduler.scheduleNext(this);
                    renderReminderTimes();
                    updateReminderStatus();
                })
                .show();
    }

    private NumberPicker numberPicker(int value, int min, int max) {
        NumberPicker picker = new NumberPicker(this);
        picker.setMinValue(min);
        picker.setMaxValue(max);
        picker.setValue(value);
        picker.setFormatter(v -> String.format(java.util.Locale.CHINA, "%02d", v));
        return picker;
    }

    private TextView timeSeparator(String text) {
        TextView separator = Ui.text(this, text, 24, Ui.TEXT, true);
        separator.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), Ui.dp(this, 24));
        return separator;
    }

    private void pickGoal() {
        String[] items = {"15 分钟", "30 分钟", "45 分钟", "60 分钟", "90 分钟"};
        int[] values = {15, 30, 45, 60, 90};
        new AlertDialog.Builder(this).setTitle("每日运动目标")
                .setItems(items, (dialog, which) -> {
                    db.prefs().edit().putInt(DbHelper.KEY_DAILY_GOAL, values[which]).apply();
                    dailyGoal.setText("每日目标  " + values[which] + " 分钟");
                }).show();
    }

    private String fullScreenText() {
        boolean allowed = ReminderAlerts.hasFullScreenPermission(this);
        return allowed ? "全屏通知：已允许（正常）" : "全屏通知：未允许，点击去设置  ›";
    }

    private void openFullScreenSettings() {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:" + getPackageName())));
                return;
            } catch (Exception ignored) {
                // Fall through to the application details page.
            }
        }
        openAppSettings("请在通知管理中允许“全屏通知”。");
    }

    private void openAppSettings(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private String batteryText() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean ignored = Build.VERSION.SDK_INT < 23 || pm.isIgnoringBatteryOptimizations(getPackageName());
        return ignored ? "当前已在电池优化白名单" : "当前受电池优化限制";
    }

    private void requestBatteryWhitelist() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void exportData() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "轻动备份_" + System.currentTimeMillis() + ".json");
        startActivityForResult(intent, REQ_EXPORT);
    }

    private void confirmImport() {
        new AlertDialog.Builder(this)
                .setTitle("替换当前数据？")
                .setMessage("导入会删除当前全部运动、轨迹和健康数据。建议先导出备份。")
                .setNegativeButton("取消", null)
                .setPositiveButton("选择备份文件", (d, w) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    startActivityForResult(intent, REQ_IMPORT);
                }).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXACT_ALARM || requestCode == REQ_FULL_SCREEN) {
            updateReminderStatus();
            ReminderScheduler.scheduleNext(this);
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_CUSTOM_AUDIO) {
            try {
                String name = queryDisplayName(uri);
                java.io.File file = ReminderMedia.copyToPrivate(this, uri, "audio", ReminderMedia.MAX_AUDIO);
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                    // The private copy still powers the in-app test if persistence is unavailable.
                }
                db.prefs().edit().putString(DbHelper.KEY_REMINDER_CUSTOM_AUDIO_URI, uri.toString())
                        .putString(DbHelper.KEY_REMINDER_CUSTOM_AUDIO_PATH, file.getAbsolutePath())
                        .putString(DbHelper.KEY_REMINDER_CUSTOM_AUDIO_NAME, name).apply();
                selectCustomAudio();
            } catch (Exception e) {
                Toast.makeText(this, "音频导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (requestCode == REQ_CUSTOM_BACKGROUND) {
            try {
                String name = queryDisplayName(uri);
                java.io.File file = ReminderMedia.copyToPrivate(this, uri, "background", ReminderMedia.MAX_IMAGE);
                db.prefs().edit().putString(DbHelper.KEY_REMINDER_BACKGROUND_PATH, file.getAbsolutePath())
                        .putString(DbHelper.KEY_REMINDER_BACKGROUND_NAME, name).apply();
                refreshMediaLabels();
                Toast.makeText(this, "提醒背景已更新", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "背景导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (requestCode == REQ_EXPORT) {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("无法写入");
                os.write(db.exportJson().getBytes(StandardCharsets.UTF_8));
                os.flush();
                Toast.makeText(this, "备份已导出", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_IMPORT) {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) throw new Exception("无法读取");
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = is.read(buffer)) != -1) bos.write(buffer, 0, n);
                db.importJson(bos.toString(StandardCharsets.UTF_8.name()));
                ReminderScheduler.scheduleNext(this);
                Toast.makeText(this, "导入成功", Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            } catch (Exception e) {
                Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private String queryDisplayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int index = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0 && !c.isNull(index)) return c.getString(index);
            }
        } catch (Exception ignored) {
        }
        return "自定义文件";
    }

    @Override protected void onResume() {
        super.onResume();
        if (batteryStatus != null) batteryStatus.setText(batteryText());
        if (fullScreenStatus != null) fullScreenStatus.setText(fullScreenText());
        updateReminderStatus();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS) {
            updateReminderStatus();
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                ReminderScheduler.scheduleNext(this);
            }
        }
    }
}
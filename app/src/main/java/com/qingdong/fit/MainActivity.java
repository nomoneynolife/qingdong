package com.qingdong.fit;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MainActivity extends Activity {
    private static final int REQ_PERMISSIONS = 4001;
    private DbHelper db;
    private LinearLayout content;
    private TextView activeTimer;
    private android.widget.Button startButton;
    private TextView activeStatus;
    private String pendingType = "walk";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timerTask = new Runnable() {
        @Override public void run() {
            updateActiveTimer();
            handler.postDelayed(this, 1000);
        }
    };

    private final BroadcastReceiver workoutReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (WorkoutService.ACTION_UPDATED.equals(intent.getAction())) {
                updateActiveTimer();
            } else if (WorkoutService.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                refresh();
            } else if (WorkoutService.ACTION_FINISHED.equals(intent.getAction())) {
                refresh();
                Toast.makeText(MainActivity.this, "运动已保存", Toast.LENGTH_SHORT).show();
            }
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = new DbHelper(this);
        if (!db.hasProfile()) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }

        db.recalculateEstimatesIfNeeded();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = Ui.vertical(this);
        content.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 22);
        content.setPadding(p, p, p, p);
        scroll.addView(content);
        setContentView(scroll);
        Ui.applyInsets(scroll);

        ReminderScheduler.scheduleNext(this);
        requestNotificationPermission();
        restoreActiveServiceIfNeeded();
        refresh();
        handler.post(timerTask);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
        }
    }

    private void restoreActiveServiceIfNeeded() {
        if (isWorkoutActive() && hasLocationPermission()) {
            Intent service = new Intent(this, WorkoutService.class).setAction(WorkoutService.ACTION_START);
            startForegroundService(service);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (content != null) refresh();
        restoreActiveServiceIfNeeded();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter();
        filter.addAction(WorkoutService.ACTION_UPDATED);
        filter.addAction(WorkoutService.ACTION_STATE_CHANGED);
        filter.addAction(WorkoutService.ACTION_FINISHED);
        registerReceiver(workoutReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
    }

    @Override protected void onStop() {
        super.onStop();
        try { unregisterReceiver(workoutReceiver); } catch (IllegalArgumentException ignored) {}
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(timerTask);
        super.onDestroy();
    }

    private void refresh() {
        if (content == null) return;
        content.removeAllViews();
        DbHelper.Profile profile = db.getProfile();
        if (profile == null) return;
        List<DbHelper.MetricField> fields = db.getMetricFields();
        List<DbHelper.MetricRecord> records = db.getMetricRecords();
        long[] today = db.getTodayStats();
        int goal = db.prefs().getInt(DbHelper.KEY_DAILY_GOAL, 30);
        boolean active = isWorkoutActive();

        buildHeader();
        buildHero(active, today[0] / 60, goal);
        buildStats(today, profile, fields, records);
        buildHealth(fields, records);
        buildWeek(goal);
        buildActions();

        LinearLayout disclaimer = Ui.card(this);
        disclaimer.setBackground(Ui.shape(Ui.color("#0C192A"), 18, 0, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(this, 20);
        dlp.bottomMargin = Ui.dp(this, 14);
        disclaimer.setLayoutParams(dlp);
        disclaimer.addView(Ui.text(this, "数据仅保存在本机 · 可在设置中导出迁移", 12, Ui.MUTED, false));
        disclaimer.addView(Ui.text(this, "卡路里为估算值；健康指标变化以复测结果为准，不替代医疗建议。", 11, Ui.MUTED, false));
        content.addView(disclaimer);
    }

    private void buildHeader() {
        LinearLayout row = Ui.horizontal(this);
        LinearLayout title = Ui.vertical(this);
        title.addView(Ui.text(this, "轻动", 28, Ui.TEXT, true));
        String date = new SimpleDateFormat("M月dd日 EEEE", Locale.CHINA).format(new Date());
        title.addView(Ui.text(this, date, 12, Ui.MUTED, false));
        row.addView(title);
        View spacer = new View(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1, 1);
        spacer.setLayoutParams(sp);
        row.addView(spacer);
        android.widget.Button settings = Ui.button(this, "设置", false);
        settings.setMinWidth(Ui.dp(this, 78));
        settings.setMinHeight(Ui.dp(this, 42));
        settings.setTextSize(13);
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        row.addView(settings);
        content.addView(row);
        content.addView(Ui.spacer(this, 18));
    }

    private void buildHero(boolean active, long todayMinutes, int goal) {
        LinearLayout hero = Ui.vertical(this);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Ui.color("#153F39"), Ui.color("#102338")});
        gradient.setCornerRadius(Ui.dp(this, 24));
        hero.setBackground(gradient);
        int p = Ui.dp(this, 22);
        hero.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 14);
        hero.setLayoutParams(lp);

        TextView greetingView = Ui.text(this, greeting(), 13, Ui.MINT, true);
        greetingView.setCompoundDrawablesWithIntrinsicBounds(genderIcon(), 0, 0, 0);
        greetingView.setCompoundDrawablePadding(Ui.dp(this, 7));
        hero.addView(greetingView);
        hero.addView(Ui.spacer(this, 6));
        hero.addView(Ui.text(this, active ? "保持节奏，正在记录" : "今天，也为健康动一点", 23, Ui.TEXT, true));
        hero.addView(Ui.spacer(this, 8));
        activeStatus = Ui.text(this, active ? "轨迹与计时正在后台运行" : "从散步开始，累计 " + goal + " 分钟更好", 13, Ui.MUTED, false);
        hero.addView(activeStatus);

        if (active) {
            activeTimer = Ui.text(this, "00:00", 46, Ui.TEXT, true);
            activeTimer.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 8));
            hero.addView(activeTimer);
            updateActiveTimer();
        } else {
            hero.addView(Ui.spacer(this, 18));
        }

        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(Math.max(1, goal));
        progress.setProgress((int) Math.min(goal, todayMinutes));
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.MINT));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.color("#29405D")));
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8));
        progressLp.topMargin = Ui.dp(this, 18);
        progress.setLayoutParams(progressLp);
        hero.addView(progress);
        hero.addView(Ui.spacer(this, 6));
        hero.addView(Ui.text(this, "今日 " + todayMinutes + " / " + goal + " 分钟", 12, Ui.MUTED, false));

        startButton = Ui.button(this, active ? "停止运动" : "开始运动", !active);
        if (active) {
            startButton.setTextColor(Ui.BG);
            startButton.setBackground(Ui.shape(Ui.ORANGE, 18, 0, 0));
        }
        startButton.setOnClickListener(v -> {
            if (isWorkoutActive()) confirmStop(); else chooseWorkoutType();
        });
        LinearLayout.LayoutParams buttonLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
        buttonLp.topMargin = Ui.dp(this, 18);
        startButton.setLayoutParams(buttonLp);
        hero.addView(startButton);
        content.addView(hero);
    }

    private void buildStats(long[] today, DbHelper.Profile p,
                            List<DbHelper.MetricField> fields, List<DbHelper.MetricRecord> records) {
        double weight = 0, height = p.heightCm;
        for (DbHelper.MetricField f : fields) {
            Double latest = lastValue(records, f.id);
            if (latest == null) continue;
            if ("体重".equals(f.name)) weight = latest;
            else if ("身高".equals(f.name)) height = latest;
        }
        double bmi = height > 0 && weight > 0 ? HealthMath.bmi(weight, height) : 0;
        LinearLayout row1 = Ui.horizontal(this);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        half.rightMargin = Ui.dp(this, 7);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        half2.leftMargin = Ui.dp(this, 7);

        LinearLayout duration = Ui.statCard(this, "今日运动", String.valueOf(today[0] / 60), "分钟", Ui.MINT);
        duration.setLayoutParams(half);
        LinearLayout calories = Ui.statCard(this, "今日消耗", String.valueOf(today[1]), "千卡", Ui.ORANGE);
        calories.setLayoutParams(half2);
        row1.addView(duration);
        row1.addView(calories);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = Ui.dp(this, 14);
        row1.setLayoutParams(rowLp);
        content.addView(row1);

        LinearLayout row2 = Ui.horizontal(this);
        LinearLayout distance = Ui.statCard(this, "今日距离", String.format(Locale.CHINA, "%.2f", today[2] / 1000.0), "公里", Ui.MINT);
        distance.setLayoutParams(half);
        LinearLayout bmiCard = Ui.statCard(this, "当前 BMI",
                bmi > 0 ? Ui.oneDecimal(bmi) : "—", bmi > 0 ? HealthMath.bmiLabel(bmi) : "未录入", Ui.ORANGE);
        bmiCard.setLayoutParams(half2);
        row2.addView(distance);
        row2.addView(bmiCard);
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row2Lp.bottomMargin = Ui.dp(this, 14);
        row2.setLayoutParams(row2Lp);
        content.addView(row2);
    }

    private void buildHealth(List<DbHelper.MetricField> fields, List<DbHelper.MetricRecord> records) {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "健康指标变化", 18, Ui.TEXT, true));
        card.addView(Ui.text(this, "相对初始基线 · 使用最新复测数据", 12, Ui.MUTED, false));
        card.addView(Ui.spacer(this, 10));

        boolean any = false;
        for (DbHelper.MetricField f : fields) {
            Double first = firstValue(records, f.id);
            Double last = lastValue(records, f.id);
            if (first == null || last == null) continue;
            String values = MetricCatalog.formatValue(f.name, f.unit, f.kind, first)
                    + " → " + MetricCatalog.formatValue(f.name, f.unit, f.kind, last);
            String change;
            int color;
            if (MetricCatalog.isGrade(f.kind)) {
                int drop = (int) Math.round(first - last);
                change = drop > 0 ? "改善 " + drop + " 级" : drop == 0 ? "与基线一致" : "较基线需关注";
                color = drop >= 0 ? Ui.MINT : Ui.ORANGE;
            } else {
                double drop = first - last;
                change = deltaText(drop, f.unit);
                if (MetricCatalog.isNeutral(f.name, f.kind)) color = Ui.color("#8AB4FF");
                else color = MetricCatalog.isImprovement(f.name, drop, f.kind) ? Ui.MINT : Ui.ORANGE;
            }
            if (any) card.addView(Ui.divider(this));
            card.addView(healthRow(f.name, values, change, color));
            any = true;
        }
        if (!any) {
            card.addView(Ui.text(this, "还没有健康指标记录，点击“更新指标”选择要跟踪的参数开始记录。",
                    13, Ui.MUTED, false));
        }
        TextView more = Ui.text(this, "查看全部记录与趋势变化 ›", 12, Ui.MINT, true);
        more.setGravity(Gravity.END);
        more.setPadding(0, Ui.dp(this, 10), 0, 0);
        card.addView(more);
        card.setClickable(true);
        card.setForeground(getDrawable(android.R.drawable.list_selector_background));
        card.setOnClickListener(v -> startActivity(new Intent(this, MetricsHistoryActivity.class)));
        content.addView(card);
    }

    private LinearLayout healthRow(String name, String values, String change, int color) {
        LinearLayout row = Ui.horizontal(this);
        LinearLayout left = Ui.vertical(this);
        left.addView(Ui.text(this, name, 14, Ui.TEXT, true));
        left.addView(Ui.text(this, values, 12, Ui.MUTED, false));
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        left.setLayoutParams(leftLp);
        row.addView(left);
        TextView badge = Ui.text(this, change, 12, color, true);
        badge.setGravity(Gravity.END);
        row.addView(badge);
        return row;
    }

    private Double firstValue(List<DbHelper.MetricRecord> records, long fieldId) {
        for (DbHelper.MetricRecord r : records) {
            Double v = r.values.get(fieldId);
            if (v != null) return v;
        }
        return null;
    }

    private Double lastValue(List<DbHelper.MetricRecord> records, long fieldId) {
        for (int i = records.size() - 1; i >= 0; i--) {
            Double v = records.get(i).values.get(fieldId);
            if (v != null) return v;
        }
        return null;
    }

    private String deltaText(double drop, String unit) {
        if (Math.abs(drop) < 0.05) return "暂无变化";
        return (drop > 0 ? "↓ " : "↑ ") + Ui.oneDecimal(Math.abs(drop)) + " " + unit;
    }

    private void buildWeek(int goal) {
        LinearLayout card = Ui.card(this);
        LinearLayout head = Ui.horizontal(this);
        head.addView(Ui.text(this, "最近 7 天", 18, Ui.TEXT, true));
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1));
        head.addView(spacer);
        head.addView(Ui.text(this, "目标 " + goal + " 分钟", 12, Ui.MUTED, false));
        card.addView(head);
        card.addView(Ui.spacer(this, 8));
        WeeklyChart chart = new WeeklyChart(this);
        chart.setData(db.getWeeklyMinutes(), goal);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 130));
        chart.setLayoutParams(lp);
        card.addView(chart);
        content.addView(card);
    }

    private void buildActions() {
        LinearLayout row = Ui.horizontal(this);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        half.rightMargin = Ui.dp(this, 7);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        half2.leftMargin = Ui.dp(this, 7);
        android.widget.Button metrics = Ui.button(this, "更新指标", false);
        metrics.setLayoutParams(half);
        metrics.setOnClickListener(v -> startActivity(new Intent(this, MetricsActivity.class)));
        android.widget.Button history = Ui.button(this, "历史记录", false);
        history.setLayoutParams(half2);
        history.setOnClickListener(v -> startActivity(new Intent(this, HistoryActivity.class)));
        row.addView(metrics);
        row.addView(history);
        content.addView(row);
    }

    private String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String text;
        if (h < 6) text = "夜深了，注意休息";
        else if (h < 11) text = "早上好";
        else if (h < 14) text = "中午好";
        else if (h < 18) text = "下午好";
        else text = "晚上好";
        DbHelper.Profile profile = db.getProfile();
        if (profile == null || profile.name == null || profile.name.trim().isEmpty()) return text;
        return text + "  " + profile.name.trim();
    }

    private int genderIcon() {
        DbHelper.Profile profile = db.getProfile();
        return profile != null && "女".equals(profile.gender)
                ? R.drawable.ic_gender_female : R.drawable.ic_gender_male;
    }

    private void chooseWorkoutType() {
        String[] labels = {"散步", "跑步", "骑行", "徒步", "其他运动"};
        String[] types = {"walk", "run", "bike", "hike", "other"};
        new AlertDialog.Builder(this).setTitle("选择运动类型")
                .setItems(labels, (dialog, which) -> {
                    pendingType = types[which];
                    ensurePermissionsAndStart();
                }).show();
    }

    private void ensurePermissionsAndStart() {
        java.util.List<String> needed = new java.util.ArrayList<>();
        if (!hasLocationPermission()) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (!hasStepPermission()) needed.add(Manifest.permission.ACTIVITY_RECOGNITION);
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        } else if (!WorkoutService.isLocationEnabled(this)) {
            promptEnableLocation();
        } else {
            promptBackgroundLocationIfNeeded();
        }
    }

    /** 锁屏后继续记录轨迹需要“始终允许”定位；未授予时先提示，避免锁屏后整段轨迹为空。 */
    private void promptBackgroundLocationIfNeeded() {
        if (Build.VERSION.SDK_INT < 29
                || checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startWorkout();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("锁屏后也要记录轨迹")
                .setMessage("当前位置权限是“仅在使用中允许”，锁屏后部分手机（如 vivo/OriginOS）会停止 GPS，导致整段运动没有轨迹。\n\n建议将位置权限改为“始终允许”，并关闭电池优化、允许后台运行。")
                .setPositiveButton("始终允许定位", (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException e) {
                        Toast.makeText(this, "请到系统设置中修改位置权限", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("关闭电池优化", (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException e) {
                        startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    }
                })
                .setNegativeButton("仍要开始", (d, w) -> startWorkout())
                .show();
    }

    private boolean hasStepPermission() {
        return Build.VERSION.SDK_INT < 29
                || checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED;
    }

    private void promptEnableLocation() {
        new AlertDialog.Builder(this)
                .setTitle("请开启系统定位")
                .setMessage("手机当前关闭了“位置信息”总开关，GPS 不会提供任何数据，距离和轨迹会一直是 0。\n\n请打开系统定位开关后再点击开始运动。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("去开启", (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                    } catch (RuntimeException e) {
                        Toast.makeText(this, "无法打开定位设置，请从系统设置中开启位置信息", Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void startWorkout() {
        Intent service = new Intent(this, WorkoutService.class)
                .setAction(WorkoutService.ACTION_START)
                .putExtra("type", pendingType);
        startForegroundService(service);
        if (startButton != null) {
            startButton.setText("停止运动");
            startButton.setTextColor(Ui.BG);
            startButton.setBackground(Ui.shape(Ui.ORANGE, 18, 0, 0));
            startButton.setOnClickListener(v -> confirmStop());
        }
        if (activeStatus != null) activeStatus.setText("正在启动轨迹与计时…");
    }

    private void confirmStop() {
        new AlertDialog.Builder(this).setTitle("结束本次运动？")
                .setMessage("计时、距离和估算卡路里将保存到本机。")
                .setNegativeButton("继续运动", null)
                .setPositiveButton("结束并保存", (d, w) -> {
                    Intent service = new Intent(this, WorkoutService.class).setAction(WorkoutService.ACTION_STOP);
                    startService(service);
                }).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            if (hasLocationPermission()) {
                if (WorkoutService.isLocationEnabled(this)) startWorkout();
                else promptEnableLocation();
            } else {
                Toast.makeText(this, "需要定位权限才能记录轨迹；也可允许使用大致位置。", Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean isWorkoutActive() {
        return db.prefs().getLong(DbHelper.KEY_ACTIVE_ID, 0) > 0;
    }

    private void updateActiveTimer() {
        if (activeTimer == null) return;
        activeTimer.setText(HealthMath.duration(WorkoutService.elapsedMillis(this) / 1000));
        if (activeStatus != null && isWorkoutActive()) {
            if (!WorkoutService.isLocationEnabled(this)) {
                activeStatus.setText("定位已关闭 · 请开启系统位置信息");
                activeStatus.setTextColor(Ui.ORANGE);
            } else {
                long id = db.prefs().getLong(DbHelper.KEY_ACTIVE_ID, 0);
                DbHelper.Workout w = db.getWorkout(id);
                if (w != null && w.distanceM > 0) {
                    activeStatus.setText("轨迹与计时正在后台运行 · " + HealthMath.distance(w.distanceM)
                            + (w.steps > 0 ? " · " + w.steps + " 步" : ""));
                } else {
                    activeStatus.setText("轨迹与计时正在后台运行");
                }
                activeStatus.setTextColor(Ui.MUTED);
            }
        }
    }

}

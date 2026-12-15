package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MetricsActivity extends Activity {
    private static final int REQ_RESET_BACKUP = 5001;
    private MetricInputRows rows;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DbHelper db = new DbHelper(this);
        DbHelper.Profile p = db.getProfile();
        if (p == null) { finish(); return; }

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        int pad = Ui.dp(this, 24);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        setContentView(scroll);
        Ui.applyInsets(scroll);

        root.addView(Ui.text(this, "更新健康指标", 25, Ui.TEXT, true));
        root.addView(Ui.spacer(this, 4));
        root.addView(Ui.text(this, "按你已选择的指标记录本次复测，可点“新增一行”添加更多指标；降幅按最新一次记录计算。",
                13, Ui.MUTED, false));
        root.addView(Ui.spacer(this, 18));

        LinearLayout rowsBox = Ui.vertical(this);
        root.addView(rowsBox);
        rows = new MetricInputRows(this, rowsBox);

        List<DbHelper.MetricField> fields = db.getMetricFields();
        List<DbHelper.MetricRecord> records = db.getMetricRecords();
        Map<Long, Double> latest = new HashMap<>();
        for (DbHelper.MetricRecord r : records) {
            for (Map.Entry<Long, Double> e : r.values.entrySet()) latest.put(e.getKey(), e.getValue());
        }
        for (DbHelper.MetricField f : fields) {
            rows.addRow(f.name, latest.get(f.id));
        }
        if (fields.isEmpty()) rows.addRow(null, null);

        android.widget.Button addRow = Ui.button(this, "＋ 新增一行指标", false);
        addRow.setOnClickListener(v -> rows.addRow(null, null));
        root.addView(addRow);
        root.addView(Ui.spacer(this, 18));

        LinearLayout info = Ui.card(this);
        info.setBackground(Ui.shape(Ui.MINT_DARK, 18, 0, 0));
        info.addView(Ui.text(this, "以复测结果为准", 14, Ui.MINT, true));
        info.addView(Ui.text(this, "身高、体重用于 BMI 与运动消耗估算；血压、血糖、血脂、脂肪肝等以体检或复测结果为准，应用只展示变化，不做伪精确推算。",
                13, Ui.TEXT, false));
        root.addView(info);

        android.widget.Button save = Ui.button(this, "保存复测数据", true);
        save.setOnClickListener(v -> save());
        root.addView(save);
        root.addView(Ui.spacer(this, 22));
        root.addView(Ui.text(this, "重新开始", 17, Ui.TEXT, true));
        root.addView(Ui.text(this, "清空健康指标和运动记录，并重新建立个人基线。", 12, Ui.MUTED, false));
        android.widget.Button reset = Ui.button(this, "重置数据", false);
        reset.setOnClickListener(v -> confirmReset());
        root.addView(reset);
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle("重置数据")
                .setMessage("是否保存原有数据？\n\n保存后将生成“姓名+日期时间.json”备份文件；不保存则直接清空并重新开始。")
                .setNeutralButton("取消", null)
                .setNegativeButton("不保存，直接重置", (dialog, which) -> performReset())
                .setPositiveButton("保存后重置", (dialog, which) -> createBackup())
                .show();
    }

    private void createBackup() {
        DbHelper db = new DbHelper(this);
        DbHelper.Profile profile = db.getProfile();
        String name = profile == null || profile.name.trim().isEmpty() ? "用户" : profile.name.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, name + "_" + time + ".json");
        try {
            startActivityForResult(intent, REQ_RESET_BACKUP);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开文件保存器，未重置任何数据", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_RESET_BACKUP) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            Toast.makeText(this, "已取消保存，未重置任何数据", Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = data.getData();
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new Exception("无法创建文件");
            out.write(new DbHelper(this).exportJson().getBytes("UTF-8"));
            out.flush();
            performReset();
        } catch (Exception e) {
            Toast.makeText(this, "备份保存失败，未重置任何数据", Toast.LENGTH_LONG).show();
        }
    }

    private void performReset() {
        ReminderScheduler.cancel(this);
        stopService(new Intent(this, WorkoutService.class));
        DbHelper db = new DbHelper(this);
        db.resetAllData();
        db.prefs().edit().clear().apply();
        Intent onboarding = new Intent(this, OnboardingActivity.class);
        onboarding.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(onboarding);
        finish();
    }

    private void save() {
        List<DbHelper.FieldValue> values;
        try {
            values = rows.collect();
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        new DbHelper(this).saveMetricRecord(values);
        Toast.makeText(this, "已保存，仪表盘已更新", Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }
}

package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Toast;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class MetricsActivity extends Activity {
    private static final int REQ_RESET_BACKUP = 5001;
    private android.widget.EditText weight, ldl;
    private Spinner liver;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DbHelper db = new DbHelper(this);
        DbHelper.Profile p = db.getProfile();
        DbHelper.Metric m = db.getLatestMetric();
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
        root.addView(Ui.text(this, "建议按体检或固定周期录入，降幅按最新一次复测计算。", 13, Ui.MUTED, false));
        root.addView(Ui.spacer(this, 22));

        weight = field(root, "最新体重（kg）", m != null ? String.valueOf(m.weight) : String.valueOf(p.weightKg));
        ldl = field(root, "最新 LDL（mmol/L）", m != null ? String.valueOf(m.ldl) : String.valueOf(p.initialLdl));

        root.addView(Ui.label(this, "最新脂肪肝分级"));
        liver = new Spinner(this);
        liver.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"正常", "轻度", "中度", "重度"}));
        liver.setSelection(m != null ? m.liver : p.initialLiver);
        liver.setBackground(Ui.shape(Ui.SURFACE_2, 14, Ui.color("#29405D"), 1));
        liver.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        liver.setLayoutParams(lp);
        root.addView(liver);
        root.addView(Ui.spacer(this, 20));

        LinearLayout info = Ui.card(this);
        info.setBackground(Ui.shape(Ui.MINT_DARK, 18, 0, 0));
        info.addView(Ui.text(this, "脂肪肝无法靠运动时长直接换算", 14, Ui.MINT, true));
        info.addView(Ui.text(this, "请以肝脏超声等复测结果为准。应用只展示分级变化，不做伪精确推算。", 13, Ui.TEXT, false));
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

    private android.widget.EditText field(LinearLayout root, String label, String value) {
        root.addView(Ui.label(this, label));
        android.widget.EditText e = Ui.input(this, label);
        e.setText(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 7);
        lp.bottomMargin = Ui.dp(this, 16);
        e.setLayoutParams(lp);
        root.addView(e);
        return e;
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
        try {
            double w = Double.parseDouble(weight.getText().toString().trim());
            double l = Double.parseDouble(ldl.getText().toString().trim());
            if (w < 25 || w > 300 || l < 0.5 || l > 15) throw new NumberFormatException();
            new DbHelper(this).updateMetrics(w, l, liver.getSelectedItemPosition());
            Toast.makeText(this, "已保存，仪表盘已更新", Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "请输入有效数值", Toast.LENGTH_SHORT).show();
        }
    }
}

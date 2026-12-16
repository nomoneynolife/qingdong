package com.qingdong.fit;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class OnboardingActivity extends Activity {
    private static final int REQ_IMPORT = 4001;
    private android.widget.EditText nameInput;
    private Spinner genderSpinner;
    private MetricInputRows rows;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DbHelper db = new DbHelper(this);
        if (db.hasProfile()) { openMain(); return; }

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 24);
        root.setPadding(p, p, p, p);
        scroll.addView(root);
        setContentView(scroll);
        Ui.applyInsets(scroll);

        LinearLayout brand = Ui.horizontal(this);
        View mark = new View(this);
        mark.setBackground(Ui.shape(Ui.MINT, 16, 0, 0));
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52));
        markLp.rightMargin = Ui.dp(this, 14);
        mark.setLayoutParams(markLp);
        brand.addView(mark);
        LinearLayout titles = Ui.vertical(this);
        titles.addView(Ui.text(this, "轻动", 28, Ui.TEXT, true));
        titles.addView(Ui.text(this, "把每一次运动，变成看得见的改变", 13, Ui.MUTED, false));
        brand.addView(titles);
        root.addView(brand);
        root.addView(Ui.spacer(this, 28));

        root.addView(sectionTitle("先建立你的健康基线"));
        root.addView(helper("这些数据只保存在本机，不需要账号。之后可随时导出迁移。"));

        root.addView(Ui.label(this, "姓名"));
        nameInput = Ui.input(this, "请输入你的姓名或昵称");
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Ui.dp(this, 7);
        nameLp.bottomMargin = Ui.dp(this, 14);
        nameInput.setLayoutParams(nameLp);
        root.addView(nameInput);

        root.addView(Ui.label(this, "性别"));
        genderSpinner = new Spinner(this);
        genderSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, new String[]{"男", "女"}));
        genderSpinner.setBackground(Ui.shape(Ui.SURFACE_2, 14, Ui.color("#29405D"), 1));
        genderSpinner.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout.LayoutParams genderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        genderLp.topMargin = Ui.dp(this, 7);
        genderLp.bottomMargin = Ui.dp(this, 20);
        genderSpinner.setLayoutParams(genderLp);
        root.addView(genderSpinner);

        root.addView(sectionTitle("健康指标（自选）"));
        root.addView(helper("从下拉框选择要记录的指标并填写本次数值，可点“新增一行”添加更多指标；之后每次复测都按你选择的指标记录。"));
        LinearLayout rowsBox = Ui.vertical(this);
        root.addView(rowsBox);
        rows = new MetricInputRows(this, rowsBox);
        rows.addRow(null, null);

        android.widget.Button addRow = Ui.button(this, "＋ 新增一行指标", false);
        addRow.setOnClickListener(v -> rows.addRow(null, null));
        root.addView(addRow);
        root.addView(Ui.spacer(this, 20));

        LinearLayout notice = Ui.card(this);
        notice.setBackground(Ui.shape(Ui.MINT_DARK, 18, 0, 0));
        notice.addView(Ui.text(this, "健康说明", 14, Ui.MINT, true));
        notice.addView(Ui.text(this, "卡路里为运动估算值；健康指标变化依据你后续录入的复测数据计算，不替代医疗诊断。", 13, Ui.TEXT, false));
        root.addView(notice);

        android.widget.Button save = Ui.button(this, "建立基线，开始轻动", true);
        save.setOnClickListener(v -> save());
        root.addView(save);

        root.addView(Ui.spacer(this, 22));
        LinearLayout importCard = Ui.card(this);
        importCard.addView(Ui.text(this, "已有轻动备份？", 15, Ui.TEXT, true));
        importCard.addView(Ui.text(this,
                "换机或重装后，直接导入此前导出的 JSON 备份，会自动恢复姓名、健康基线、指标与运动记录，无需重新填写。",
                13, Ui.MUTED, false));
        android.widget.Button importButton = Ui.button(this, "导入 JSON 备份", false);
        importButton.setOnClickListener(v -> pickImportFile());
        importCard.addView(importButton);
        root.addView(importCard);
        root.addView(Ui.spacer(this, 12));
    }

    private void pickImportFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQ_IMPORT);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) throw new Exception("无法读取");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = is.read(buffer)) != -1) bos.write(buffer, 0, n);
            DbHelper db = new DbHelper(this);
            db.importJson(bos.toString(StandardCharsets.UTF_8.name()));
            db.prefs().edit().putBoolean(DbHelper.KEY_ONBOARDED, true).apply();
            ReminderScheduler.scheduleNext(this);
            Toast.makeText(this, "导入成功，已恢复档案与记录", Toast.LENGTH_SHORT).show();
            openMain();
        } catch (Exception e) {
            Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private TextView sectionTitle(String text) {
        TextView t = Ui.text(this, text, 19, Ui.TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 8);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView helper(String text) {
        TextView t = Ui.text(this, text, 12, Ui.MUTED, false);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 14);
        t.setLayoutParams(lp);
        return t;
    }

    private void save() {
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(this, "请输入姓名或昵称", Toast.LENGTH_SHORT).show();
            return;
        }
        List<DbHelper.FieldValue> values;
        try {
            values = rows.collect();
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        String gender = genderSpinner.getSelectedItemPosition() == 0 ? "男" : "女";
        DbHelper db = new DbHelper(this);
        db.saveInitialProfile(name, gender, values);
        db.prefs().edit().putBoolean(DbHelper.KEY_ONBOARDED, true).apply();
        ReminderScheduler.scheduleNext(this);
        openMain();
    }

    private void openMain() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }
}

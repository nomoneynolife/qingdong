package com.qingdong.fit;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

public final class OnboardingActivity extends Activity {
    private EditTexts fields;

    private static final class EditTexts {
        android.widget.EditText name, height, weight, age, ldl;
        Spinner gender, liver;
    }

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

        fields = new EditTexts();
        fields.name = addField(root, "姓名", "请输入你的姓名或昵称");
        fields.height = addField(root, "身高", "例如 172（厘米）");
        fields.weight = addField(root, "体重", "例如 75.5（千克）");
        fields.age = addField(root, "年龄", "例如 32");
        root.addView(Ui.label(this, "性别"));
        fields.gender = new Spinner(this);
        fields.gender.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, new String[]{"男", "女"}));
        fields.gender.setBackground(Ui.shape(Ui.SURFACE_2, 14, Ui.color("#29405D"), 1));
        fields.gender.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout.LayoutParams genderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        genderLp.topMargin = Ui.dp(this, 7);
        genderLp.bottomMargin = Ui.dp(this, 14);
        fields.gender.setLayoutParams(genderLp);
        root.addView(fields.gender);
        fields.ldl = addField(root, "低密度脂蛋白 LDL", "例如 3.6（mmol/L）");

        root.addView(Ui.label(this, "脂肪肝基线（以体检报告为准）"));
        fields.liver = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"正常", "轻度", "中度", "重度"});
        fields.liver.setAdapter(adapter);
        fields.liver.setBackground(Ui.shape(Ui.SURFACE_2, 14, Ui.color("#29405D"), 1));
        fields.liver.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = Ui.dp(this, 8);
        fields.liver.setLayoutParams(spLp);
        root.addView(fields.liver);
        root.addView(Ui.spacer(this, 20));

        LinearLayout notice = Ui.card(this);
        notice.setBackground(Ui.shape(Ui.MINT_DARK, 18, 0, 0));
        notice.addView(Ui.text(this, "健康说明", 14, Ui.MINT, true));
        notice.addView(Ui.text(this, "卡路里为运动估算值；LDL、体重和脂肪肝降幅依据你后续录入的复测数据计算，不替代医疗诊断。", 13, Ui.TEXT, false));
        root.addView(notice);

        android.widget.Button save = Ui.button(this, "建立基线，开始轻动", true);
        save.setOnClickListener(v -> save());
        root.addView(save);
        root.addView(Ui.spacer(this, 12));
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
        lp.bottomMargin = Ui.dp(this, 18);
        t.setLayoutParams(lp);
        return t;
    }

    private android.widget.EditText addField(LinearLayout root, String label, String hint) {
        root.addView(Ui.label(this, label));
        android.widget.EditText e = Ui.input(this, hint);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 7);
        lp.bottomMargin = Ui.dp(this, 14);
        e.setLayoutParams(lp);
        root.addView(e);
        return e;
    }

    private void save() {
        try {
            double height = Double.parseDouble(fields.height.getText().toString().trim());
            double weight = Double.parseDouble(fields.weight.getText().toString().trim());
            int age = Integer.parseInt(fields.age.getText().toString().trim());
            String name = fields.name.getText().toString().trim();
            String gender = fields.gender.getSelectedItemPosition() == 0 ? "男" : "女";
            double ldl = Double.parseDouble(fields.ldl.getText().toString().trim());
            int liver = fields.liver.getSelectedItemPosition();
            if (name.isEmpty() || height < 100 || height > 230 || weight < 25 || weight > 300
                    || age < 10 || age > 100 || ldl < 0.5 || ldl > 15) {
                throw new NumberFormatException();
            }
            DbHelper db = new DbHelper(this);
            db.saveInitialProfile(name, height, weight, age, gender, ldl, liver);
            db.prefs().edit().putBoolean(DbHelper.KEY_ONBOARDED, true).apply();
            ReminderScheduler.scheduleNext(this);
            openMain();
        } catch (Exception e) {
            Toast.makeText(this, "请检查输入：身高 100–230，体重 25–300，年龄 10–100", Toast.LENGTH_LONG).show();
        }
    }

    private void openMain() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }
}

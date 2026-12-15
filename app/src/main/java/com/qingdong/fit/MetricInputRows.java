package com.qingdong.fit;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 可复用的自选健康指标输入行：每行一个指标下拉框 + 数值/分级输入 + 移除按钮。 */
public final class MetricInputRows {
    private final Activity activity;
    private final LinearLayout container;
    private final List<Row> rows = new ArrayList<>();

    private static final class Row {
        LinearLayout box;
        Spinner fieldSpinner, gradeSpinner;
        EditText input;
    }

    public MetricInputRows(Activity activity, LinearLayout container) {
        this.activity = activity;
        this.container = container;
    }

    public int rowCount() {
        return rows.size();
    }

    public void addRow(String presetName, Double prefilled) {
        final Row row = new Row();
        int pad = Ui.dp(activity, 12);
        row.box = Ui.vertical(activity);
        row.box.setBackground(Ui.shape(Ui.SURFACE_2, 14, 0, 0));
        row.box.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boxLp.bottomMargin = Ui.dp(activity, 10);
        row.box.setLayoutParams(boxLp);

        LinearLayout top = Ui.horizontal(activity);
        List<String> options = new ArrayList<>();
        options.add("请选择指标");
        int selected = 0;
        for (int i = 0; i < MetricCatalog.PRESETS.size(); i++) {
            options.add(MetricCatalog.presetAt(i).label());
            if (presetName != null && MetricCatalog.presetAt(i).name.equals(presetName)) selected = i + 1;
        }
        row.fieldSpinner = new Spinner(activity);
        row.fieldSpinner.setAdapter(new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item, options));
        row.fieldSpinner.setBackground(Ui.shape(Ui.SURFACE, 12, Ui.color("#29405D"), 1));
        row.fieldSpinner.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 8), Ui.dp(activity, 10), Ui.dp(activity, 8));
        row.fieldSpinner.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(row.fieldSpinner);

        TextView remove = Ui.text(activity, "移除", 12, Ui.RED, true);
        remove.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 10), Ui.dp(activity, 4), Ui.dp(activity, 10));
        remove.setClickable(true);
        remove.setOnClickListener(v -> {
            container.removeView(row.box);
            rows.remove(row);
        });
        top.addView(remove);
        row.box.addView(top);
        row.box.addView(Ui.spacer(activity, 8));

        row.input = Ui.input(activity, "填写数值");
        row.box.addView(row.input);

        row.gradeSpinner = new Spinner(activity);
        row.gradeSpinner.setAdapter(new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item, MetricCatalog.GRADE_LABELS));
        row.gradeSpinner.setBackground(Ui.shape(Ui.SURFACE, 12, Ui.color("#29405D"), 1));
        row.gradeSpinner.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 8), Ui.dp(activity, 10), Ui.dp(activity, 8));
        row.box.addView(row.gradeSpinner);

        row.fieldSpinner.setSelection(selected, false);
        applyPreset(row);
        row.fieldSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                applyPreset(row);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        if (selected > 0 && prefilled != null) {
            MetricCatalog.Preset preset = MetricCatalog.presetAt(selected - 1);
            if (MetricCatalog.isGrade(preset.kind)) {
                int grade = (int) Math.round(prefilled);
                grade = Math.max(0, Math.min(MetricCatalog.GRADE_LABELS.length - 1, grade));
                row.gradeSpinner.setSelection(grade);
            } else {
                row.input.setText(formatInput(prefilled));
            }
        }

        container.addView(row.box);
        rows.add(row);
    }

    private void applyPreset(Row row) {
        int pos = row.fieldSpinner.getSelectedItemPosition();
        if (pos <= 0) {
            row.input.setVisibility(View.VISIBLE);
            row.input.setHint("先选择指标，再填写数值");
            row.gradeSpinner.setVisibility(View.GONE);
            return;
        }
        MetricCatalog.Preset preset = MetricCatalog.presetAt(pos - 1);
        if (MetricCatalog.isGrade(preset.kind)) {
            row.input.setVisibility(View.GONE);
            row.gradeSpinner.setVisibility(View.VISIBLE);
        } else {
            row.input.setVisibility(View.VISIBLE);
            row.input.setHint(preset.unit.isEmpty() ? "填写数值" : "填写数值（" + preset.unit + "）");
            row.gradeSpinner.setVisibility(View.GONE);
        }
    }

    private String formatInput(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.CHINA, "%s", v);
    }

    /** 校验并收集本次填写的指标；未选择指标且未填数值的空行会被忽略。 */
    public List<DbHelper.FieldValue> collect() {
        List<DbHelper.FieldValue> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Row row : rows) {
            int pos = row.fieldSpinner.getSelectedItemPosition();
            if (pos <= 0) {
                if (row.input.getVisibility() == View.VISIBLE && !row.input.getText().toString().trim().isEmpty()) {
                    throw new IllegalArgumentException("有一行还没选择指标，请选择或移除该行");
                }
                continue;
            }
            MetricCatalog.Preset preset = MetricCatalog.presetAt(pos - 1);
            if (!seen.add(preset.name)) {
                throw new IllegalArgumentException("指标重复：" + preset.name);
            }
            double value;
            if (MetricCatalog.isGrade(preset.kind)) {
                value = row.gradeSpinner.getSelectedItemPosition();
            } else {
                String text = row.input.getText().toString().trim();
                if (text.isEmpty()) throw new IllegalArgumentException("请填写「" + preset.name + "」的数值");
                try {
                    value = Double.parseDouble(text);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("「" + preset.name + "」请输入有效数字");
                }
                if (Double.isNaN(value) || Double.isInfinite(value) || value < 0 || value > 100000) {
                    throw new IllegalArgumentException("「" + preset.name + "」数值超出范围");
                }
            }
            result.add(new DbHelper.FieldValue(preset.name, preset.unit, preset.kind, value));
        }
        if (result.isEmpty()) throw new IllegalArgumentException("请至少添加一项健康指标");
        return result;
    }
}

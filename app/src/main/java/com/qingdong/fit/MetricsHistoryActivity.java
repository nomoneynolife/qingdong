package com.qingdong.fit;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 健康指标全部记录：用户选择的每个指标都有趋势线和复选框，时间线按复测记录展示从多少变到多少。 */
public final class MetricsHistoryActivity extends Activity {
    private LinearLayout timelineContainer;
    private List<DbHelper.MetricRecord> timelineRecords;
    private List<DbHelper.MetricField> fields;
    private DbHelper db;
    private int expandedCount = 0;

    private static final class Delta {
        String text;
        int color;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = new DbHelper(this);
        fields = db.getMetricFields();
        List<DbHelper.MetricRecord> records = db.getMetricRecords();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 22);
        root.setPadding(p, p, p, p);
        scroll.addView(root);
        setContentView(scroll);
        Ui.applyInsets(scroll);

        root.addView(Ui.text(this, "健康指标记录", 25, Ui.TEXT, true));
        root.addView(Ui.spacer(this, 4));
        root.addView(Ui.text(this, records.size() + " 次记录 · 展示你选择的 " + fields.size()
                + " 项指标，每次复测与上一次对比", 12, Ui.MUTED, false));
        root.addView(Ui.spacer(this, 16));

        if (records.isEmpty() || fields.isEmpty()) {
            LinearLayout empty = Ui.card(this);
            empty.addView(Ui.text(this, "还没有指标记录", 17, Ui.TEXT, true));
            empty.addView(Ui.spacer(this, 6));
            empty.addView(Ui.text(this, "返回仪表盘点击“更新指标”，选择要跟踪的健康指标并录入数值后，这里会显示趋势和时间线。",
                    13, Ui.MUTED, false));
            root.addView(empty);
            return;
        }

        // 总体变化：每个指标基线 → 最新
        LinearLayout summary = Ui.card(this);
        summary.setBackground(Ui.shape(Ui.MINT_DARK, 20, 0, 0));
        summary.addView(Ui.text(this, "从基线到现在", 14, Ui.MINT, true));
        summary.addView(Ui.spacer(this, 8));
        boolean anySummary = false;
        for (DbHelper.MetricField f : fields) {
            Double first = firstValue(records, f.id);
            Double last = lastValue(records, f.id);
            if (first == null || last == null) continue;
            Delta d = delta(f, first, last);
            if (anySummary) summary.addView(Ui.spacer(this, 4));
            summary.addView(row(f.name,
                    MetricCatalog.formatValue(f.name, f.unit, f.kind, first) + " → "
                            + MetricCatalog.formatValue(f.name, f.unit, f.kind, last),
                    d.text, d.color));
            anySummary = true;
        }
        root.addView(summary);

        root.addView(sectionTitle("指标趋势"));
        root.addView(trendCard(records));
        if (records.size() == 1) {
            root.addView(Ui.text(this, "目前只有 1 条基线记录，之后每次“更新指标”这里都会多一个点并连成趋势线。",
                    12, Ui.MUTED, false));
            root.addView(Ui.spacer(this, 12));
        }

        root.addView(sectionTitle("全部复测时间线"));
        timelineRecords = records;
        timelineContainer = Ui.vertical(this);
        root.addView(timelineContainer);
        renderTimeline();
    }

    private LinearLayout trendCard(List<DbHelper.MetricRecord> records) {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "每个指标一条线，按各自范围缩放看走势；勾选或取消下方复选框可显示/隐藏对应线",
                11, Ui.MUTED, false));
        card.addView(Ui.spacer(this, 8));

        List<Long> times = new ArrayList<>();
        for (DbHelper.MetricRecord r : records) times.add(r.time);
        List<MetricChartView.Series> seriesList = new ArrayList<>();
        for (int i = 0; i < fields.size(); i++) {
            DbHelper.MetricField f = fields.get(i);
            MetricChartView.Series s = new MetricChartView.Series();
            s.name = f.name;
            s.unit = f.unit;
            s.color = MetricCatalog.colorAt(i);
            s.categorical = MetricCatalog.isGrade(f.kind);
            for (DbHelper.MetricRecord r : records) {
                Double v = r.values.get(f.id);
                s.values.add(v == null ? Double.NaN : v);
            }
            seriesList.add(s);
        }
        MetricChartView chart = new MetricChartView(this);
        card.addView(chart);
        chart.getLayoutParams().height = Ui.dp(this, 220);
        chart.setData(times, seriesList);
        card.addView(Ui.spacer(this, 6));

        // 记住用户取消勾选的指标，下次打开默认不显示；新增指标默认显示。
        // getStringSet 返回的集合不可直接修改，先拷贝一份。
        final Set<String> hidden = new HashSet<>(db.prefs().getStringSet(
                DbHelper.KEY_HIDDEN_TREND_FIELDS, Collections.<String>emptySet()));
        for (int i = 0; i < fields.size(); i++) {
            DbHelper.MetricField f = fields.get(i);
            Double first = firstValue(records, f.id);
            Double last = lastValue(records, f.id);
            if (first == null || last == null) continue;
            CheckBox cb = checkbox(f.name, seriesList.get(i).color);
            final int index = i;
            final String fieldName = f.name;
            final boolean visible = !hidden.contains(fieldName);
            cb.setChecked(visible);
            chart.setVisible(index, visible);
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                chart.setVisible(index, isChecked);
                if (isChecked) hidden.remove(fieldName); else hidden.add(fieldName);
                db.prefs().edit()
                        .putStringSet(DbHelper.KEY_HIDDEN_TREND_FIELDS, new HashSet<>(hidden))
                        .apply();
            });
            card.addView(cb);
        }
        return card;
    }

    private CheckBox checkbox(String label, int dotColor) {
        CheckBox cb = new CheckBox(this);
        SpannableString ss = new SpannableString("● " + label);
        ss.setSpan(new ForegroundColorSpan(dotColor), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        cb.setText(ss);
        cb.setTextColor(Ui.TEXT);
        cb.setTextSize(13);
        cb.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        cb.setButtonTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Ui.MINT, Ui.MUTED}));
        cb.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 2));
        return cb;
    }

    private TextView sectionTitle(String text) {
        TextView tv = Ui.text(this, text, 17, Ui.TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        lp.bottomMargin = Ui.dp(this, 10);
        tv.setLayoutParams(lp);
        return tv;
    }

    /** 时间线默认只显示最新一条和最开始的基线，其余隐藏；每次展开多显示 5 条，收起恢复默认。 */
    private void renderTimeline() {
        timelineContainer.removeAllViews();
        int n = timelineRecords.size();
        int middle = Math.max(0, n - 2);
        expandedCount = Math.max(0, Math.min(expandedCount, middle));
        List<Integer> order = new ArrayList<>();
        order.add(n - 1);
        for (int k = 0; k < expandedCount; k++) order.add(n - 2 - k);
        if (n > 1) order.add(0);
        for (int idx : order) timelineContainer.addView(recordCard(timelineRecords, idx));

        if (middle <= 0) return;
        int remaining = middle - expandedCount;
        if (remaining > 0) {
            String label = expandedCount == 0
                    ? "展开更多（还有 " + remaining + " 条）"
                    : "再展开 5 条（还有 " + remaining + " 条）";
            android.widget.Button expand = Ui.button(this, label, false);
            expand.setOnClickListener(v -> {
                expandedCount = Math.min(middle, expandedCount + 5);
                renderTimeline();
            });
            timelineContainer.addView(expand);
        }
        if (expandedCount > 0) {
            TextView collapse = Ui.text(this, "收起（只保留最新和最早）", 12, Ui.MINT, true);
            collapse.setGravity(Gravity.CENTER);
            collapse.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
            collapse.setClickable(true);
            collapse.setOnClickListener(v -> {
                expandedCount = 0;
                renderTimeline();
            });
            timelineContainer.addView(collapse);
        }
    }

    private LinearLayout recordCard(List<DbHelper.MetricRecord> records, int index) {
        DbHelper.MetricRecord m = records.get(index);
        LinearLayout card = Ui.card(this);
        LinearLayout head = Ui.horizontal(this);
        head.addView(Ui.text(this, HealthMath.dateTime(m.time), 14, Ui.TEXT, true));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.leftMargin = Ui.dp(this, 8);
        TextView tag = Ui.text(this, index == 0 ? "基线" : index == records.size() - 1 ? "最新" : "第 " + (index + 1) + " 次",
                11, index == 0 ? Ui.MUTED : Ui.MINT, true);
        tag.setLayoutParams(badgeLp);
        head.addView(tag);
        card.addView(head);
        card.addView(Ui.divider(this));

        boolean any = false;
        for (DbHelper.MetricField f : fields) {
            Double cur = m.values.get(f.id);
            if (cur == null) continue;
            String curText = MetricCatalog.formatValue(f.name, f.unit, f.kind, cur);
            if (any) card.addView(Ui.spacer(this, 4));
            Double prev = null;
            for (int j = index - 1; j >= 0; j--) {
                prev = records.get(j).values.get(f.id);
                if (prev != null) break;
            }
            if (prev == null) {
                card.addView(row(f.name, curText, "初始值", Ui.MUTED));
            } else {
                Delta d = delta(f, prev, cur);
                String values = MetricCatalog.formatValue(f.name, f.unit, f.kind, prev) + " → " + curText;
                card.addView(row(f.name, values, d.text, d.color));
            }
            any = true;
        }
        if (!any) card.addView(Ui.text(this, "本次记录没有填写指标数值", 12, Ui.MUTED, false));
        return card;
    }

    private Delta delta(DbHelper.MetricField f, double prev, double cur) {
        Delta d = new Delta();
        if (MetricCatalog.isGrade(f.kind)) {
            int drop = (int) Math.round(prev - cur);
            d.text = drop > 0 ? "改善 " + drop + " 级" : drop == 0 ? "持平" : "加重 " + Math.abs(drop) + " 级";
            d.color = drop >= 0 ? Ui.MINT : Ui.ORANGE;
            return d;
        }
        double drop = prev - cur;
        if (Math.abs(drop) < 0.05) {
            d.text = "暂无变化";
            d.color = Ui.MUTED;
            return d;
        }
        String num = MetricCatalog.formatNumber(f.name, Math.abs(drop));
        d.text = (drop > 0 ? "↓ " : "↑ ") + num + (f.unit == null || f.unit.isEmpty() ? "" : " " + f.unit);
        if (MetricCatalog.isNeutral(f.name, f.kind)) d.color = Ui.color("#8AB4FF");
        else d.color = MetricCatalog.isImprovement(f.name, drop, f.kind) ? Ui.MINT : Ui.ORANGE;
        return d;
    }

    private LinearLayout row(String name, String values, String change, int color) {
        LinearLayout row = Ui.horizontal(this);
        LinearLayout left = Ui.vertical(this);
        left.addView(Ui.text(this, name, 13, Ui.TEXT, true));
        left.addView(Ui.text(this, values, 12, Ui.MUTED, false));
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(left);
        TextView badge = Ui.text(this, change, 12, color, true);
        badge.setGravity(Gravity.END);
        row.addView(badge);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 5);
        row.setLayoutParams(lp);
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
}

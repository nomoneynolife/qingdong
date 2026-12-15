package com.qingdong.fit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 多指标趋势图：每个指标一条线，各自按自身范围缩放，可单独隐藏；数值标签带描边避免被线遮挡。 */
public final class MetricChartView extends View {
    public static final class Series {
        public String name, unit;
        public int color;
        public boolean categorical, decimals, visible = true;
        /** 与时间轴对齐，缺失值用 Double.NaN 表示。 */
        public final List<Double> values = new ArrayList<>();
    }

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Series> seriesList = new ArrayList<>();
    private final List<Long> times = new ArrayList<>();

    public MetricChartView(Context c) {
        super(c);
        gridPaint.setColor(Ui.color("#22364F"));
        gridPaint.setStrokeWidth(1);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Ui.dp(c, 3));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        axisPaint.setColor(Ui.MUTED);
        axisPaint.setTextSize(Ui.dp(c, 10));
        valuePaint.setTextSize(Ui.dp(c, 10));
        valuePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valuePaint.setTextAlign(Paint.Align.CENTER);
        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeWidth(Ui.dp(c, 3));
        haloPaint.setStrokeJoin(Paint.Join.ROUND);
        haloPaint.setColor(Ui.SURFACE);
        haloPaint.setTextSize(Ui.dp(c, 10));
        haloPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        haloPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(List<Long> ts, List<Series> list) {
        times.clear();
        seriesList.clear();
        if (ts != null) times.addAll(ts);
        if (list != null) seriesList.addAll(list);
        invalidate();
    }

    public void setVisible(int index, boolean visible) {
        if (index < 0 || index >= seriesList.size()) return;
        seriesList.get(index).visible = visible;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || times.isEmpty()) return;
        int n = times.size();
        float left = Ui.dp(getContext(), 14);
        float right = Ui.dp(getContext(), 14);
        float top = Ui.dp(getContext(), 18);
        float bottom = Ui.dp(getContext(), 24);
        float cw = Math.max(1f, w - left - right);
        float ch = Math.max(1f, h - top - bottom);

        for (int i = 0; i < 4; i++) {
            float y = top + ch * i / 3f;
            canvas.drawLine(left, y, w - right, y, gridPaint);
        }

        float[] xs = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = n == 1 ? left + cw / 2f : left + cw * i / (n - 1f);
        }

        List<Series> active = new ArrayList<>();
        List<Integer> activeIndex = new ArrayList<>();
        List<float[]> activeYs = new ArrayList<>();
        int seriesIndex = -1;
        for (Series s : seriesList) {
            seriesIndex++;
            if (!s.visible || s.values.isEmpty()) continue;
            int m = Math.min(s.values.size(), n);
            double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
            int valid = 0;
            for (int i = 0; i < m; i++) {
                double v = s.values.get(i);
                if (Double.isNaN(v)) continue;
                min = Math.min(min, v);
                max = Math.max(max, v);
                valid++;
            }
            if (valid == 0) continue;
            double lo, hi;
            if (s.categorical) {
                lo = 0;
                hi = 3;
            } else {
                double span = max - min;
                if (span < 0.0001) span = Math.max(Math.abs(max) * 0.05, 0.5);
                double pad = span * 0.25;
                lo = min - pad;
                hi = max + pad;
            }
            float[] ys = new float[m];
            for (int i = 0; i < m; i++) {
                double v = s.values.get(i);
                if (Double.isNaN(v)) { ys[i] = Float.NaN; continue; }
                v = Math.max(lo, Math.min(hi, v));
                ys[i] = (float) (top + ch * (1 - (v - lo) / Math.max(0.0001, hi - lo)));
            }
            linePaint.setColor(s.color);
            Path path = new Path();
            boolean started = false;
            for (int i = 0; i < m; i++) {
                if (Float.isNaN(ys[i])) { started = false; continue; }
                if (!started) { path.moveTo(xs[i], ys[i]); started = true; }
                else path.lineTo(xs[i], ys[i]);
            }
            if (valid >= 2) canvas.drawPath(path, linePaint);
            for (int i = 0; i < m; i++) {
                if (Float.isNaN(ys[i])) continue;
                dotPaint.setColor(Ui.SURFACE);
                canvas.drawCircle(xs[i], ys[i], Ui.dp(getContext(), 6), dotPaint);
                dotPaint.setColor(s.color);
                canvas.drawCircle(xs[i], ys[i], Ui.dp(getContext(), 4), dotPaint);
            }
            active.add(s);
            activeIndex.add(seriesIndex);
            activeYs.add(ys);
        }

        // 所有线和点画完后统一画数值标签，避免后画的线/点盖住先画指标的标签。
        // 相邻指标标签上下错开：体重等在上方，LDL 等在下方。
        for (int k = 0; k < active.size(); k++) {
            Series s = active.get(k);
            float[] ys = activeYs.get(k);
            int m = ys.length;
            valuePaint.setColor(s.color);
            boolean below = activeIndex.get(k) % 2 == 1;
            int validCount = 0;
            int lastValid = -1;
            for (int i = 0; i < m; i++) {
                if (!Float.isNaN(ys[i])) {
                    validCount++;
                    lastValid = i;
                }
            }
            int step = validCount <= 7 ? 1 : Math.max(1, (validCount - 1) / 4);
            int seen = -1;
            for (int i = 0; i < m; i++) {
                if (Float.isNaN(ys[i])) continue;
                seen++;
                if (validCount > 7 && i != lastValid && i != 0 && seen % step != 0) continue;
                String text = s.categorical
                        ? MetricCatalog.gradeLabel((int) Math.round(s.values.get(i)))
                        : MetricCatalog.formatNumber(s.name, s.values.get(i)) + s.unit;
                float tx = Math.max(left + Ui.dp(getContext(), 20),
                        Math.min(w - right - Ui.dp(getContext(), 20), xs[i]));
                float ty = below ? ys[i] + Ui.dp(getContext(), 17) : ys[i] - Ui.dp(getContext(), 11);
                ty = Math.max(Ui.dp(getContext(), 12), Math.min(h - Ui.dp(getContext(), 30), ty));
                canvas.drawText(text, tx, ty, haloPaint);
                canvas.drawText(text, tx, ty, valuePaint);
            }
        }

        SimpleDateFormat fmt = new SimpleDateFormat("M/d", Locale.CHINA);
        axisPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(fmt.format(new Date(times.get(0))), left, h - Ui.dp(getContext(), 6), axisPaint);
        if (n >= 2) {
            axisPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(fmt.format(new Date(times.get(n - 1))), w - right, h - Ui.dp(getContext(), 6), axisPaint);
        }
    }
}

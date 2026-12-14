package com.qingdong.fit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import java.util.Calendar;

public final class WeeklyChart extends View {
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long[] minutes = new long[7];
    private int goal = 30;

    public WeeklyChart(Context c) {
        super(c);
        barPaint.setColor(Ui.MINT);
        trackPaint.setColor(Ui.color("#22364F"));
        textPaint.setColor(Ui.MUTED);
        textPaint.setTextSize(Ui.dp(c, 11));
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(long[] values, int dailyGoal) {
        minutes = values == null ? new long[7] : values;
        goal = Math.max(1, dailyGoal);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        int top = Ui.dp(getContext(), 12);
        int bottom = Ui.dp(getContext(), 24);
        int chartH = Math.max(1, h - top - bottom);
        int slot = w / 7;
        int barW = Math.min(Ui.dp(getContext(), 24), slot / 2);
        long max = goal;
        for (long m : minutes) max = Math.max(max, m);
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -6);
        String[] labels = {"日", "一", "二", "三", "四", "五", "六"};
        for (int i = 0; i < 7; i++) {
            int cx = slot * i + slot / 2;
            RectF track = new RectF(cx - barW / 2f, top, cx + barW / 2f, top + chartH);
            canvas.drawRoundRect(track, barW / 2f, barW / 2f, trackPaint);
            float bh = chartH * Math.min(1f, minutes[i] / (float) max);
            if (bh > 2) {
                RectF bar = new RectF(cx - barW / 2f, top + chartH - bh, cx + barW / 2f, top + chartH);
                barPaint.setColor(i == 6 ? Ui.MINT : Ui.color("#3DB59A"));
                canvas.drawRoundRect(bar, barW / 2f, barW / 2f, barPaint);
            }
            canvas.drawText(labels[cal.get(Calendar.DAY_OF_WEEK) - 1], cx, h - 4, textPaint);
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
    }
}

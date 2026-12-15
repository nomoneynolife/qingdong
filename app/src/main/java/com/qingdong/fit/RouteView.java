package com.qingdong.fit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import java.util.List;

public final class RouteView extends View {
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<DbHelper.Point> points;

    public RouteView(Context c) {
        super(c);
        gridPaint.setColor(Ui.color("#22364F"));
        gridPaint.setStrokeWidth(1);
        routePaint.setColor(Ui.MINT);
        routePaint.setStyle(Paint.Style.STROKE);
        routePaint.setStrokeWidth(Ui.dp(c, 4));
        routePaint.setStrokeCap(Paint.Cap.ROUND);
        routePaint.setStrokeJoin(Paint.Join.ROUND);
        dotPaint.setColor(Ui.ORANGE);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public void setPoints(List<DbHelper.Point> points) {
        this.points = points;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        float pad = Ui.dp(getContext(), 18);
        for (int i = 1; i < 6; i++) {
            float x = w * i / 6f;
            float y = h * i / 6f;
            canvas.drawLine(x, 0, x, h, gridPaint);
            canvas.drawLine(0, y, w, y, gridPaint);
        }
        if (points == null || points.size() < 2) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Ui.MUTED);
            p.setTextSize(Ui.dp(getContext(), 13));
            p.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("轨迹点不足", w / 2f, h / 2f, p);
            return;
        }
        double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
        double minLng = Double.MAX_VALUE, maxLng = -Double.MAX_VALUE;
        for (DbHelper.Point p : points) {
            minLat = Math.min(minLat, p.lat); maxLat = Math.max(maxLat, p.lat);
            minLng = Math.min(minLng, p.lng); maxLng = Math.max(maxLng, p.lng);
        }
        double latRange = Math.max(0.00001, maxLat - minLat);
        double lngRange = Math.max(0.00001, maxLng - minLng);
        float scale = (float) Math.min((w - pad * 2) / lngRange, (h - pad * 2) / latRange);
        float offsetX = (float) ((w - lngRange * scale) / 2);
        float offsetY = (float) ((h - latRange * scale) / 2);
        float[] xs = new float[points.size()];
        float[] ys = new float[points.size()];
        for (int i = 0; i < points.size(); i++) {
            DbHelper.Point p = points.get(i);
            xs[i] = (float) (offsetX + (p.lng - minLng) * scale);
            ys[i] = (float) (offsetY + (maxLat - p.lat) * scale);
        }
        int fromColor = Ui.color("#22C795");
        int toColor = Ui.color("#FF9F43");
        routePaint.setColor(fromColor);
        for (int i = 0; i < points.size() - 1; i++) {
            canvas.drawLine(xs[i], ys[i], xs[i + 1], ys[i + 1], routePaint);
        }
        double loop = distance(points.get(0), points.get(points.size() - 1));
        if (loop < 15.0) {
            drawBadge(canvas, xs[0], ys[0], "起终", Ui.color("#2F80ED"));
        } else {
            drawBadge(canvas, xs[0], ys[0], "起", fromColor);
            drawBadge(canvas, xs[points.size() - 1], ys[points.size() - 1], "终", toColor);
        }
    }

    private void drawBadge(Canvas canvas, float x, float y, String label, int color) {
        float r = Ui.dp(getContext(), 12);
        dotPaint.setColor(color);
        canvas.drawCircle(x, y, r, dotPaint);
        dotPaint.setStyle(Paint.Style.STROKE);
        dotPaint.setStrokeWidth(Ui.dp(getContext(), 2));
        dotPaint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, r - Ui.dp(getContext(), 1), dotPaint);
        dotPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextSize(Ui.dp(getContext(), label.length() > 1 ? 9 : 12));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        canvas.drawText(label, x, y - (fm.ascent + fm.descent) / 2f, textPaint);
    }

    private static double distance(DbHelper.Point a, DbHelper.Point b) {
        final double r = 6371000.0;
        double dLat = Math.toRadians(b.lat - a.lat);
        double dLng = Math.toRadians(b.lng - a.lng);
        double s = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat)) * Math.cos(Math.toRadians(b.lat))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.atan2(Math.sqrt(s), Math.sqrt(1 - s));
    }
}

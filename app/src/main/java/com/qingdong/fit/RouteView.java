package com.qingdong.fit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import java.util.List;

public final class RouteView extends View {
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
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
        path.reset();
        boolean first = true;
        for (DbHelper.Point p : points) {
            float x = (float) (offsetX + (p.lng - minLng) * scale);
            float y = (float) (offsetY + (maxLat - p.lat) * scale);
            if (first) { path.moveTo(x, y); first = false; } else path.lineTo(x, y);
        }
        canvas.drawPath(path, routePaint);
        DbHelper.Point start = points.get(0);
        DbHelper.Point end = points.get(points.size() - 1);
        canvas.drawCircle(projectX(start, minLng, maxLat, lngRange, scale, offsetX, offsetY),
                projectY(start, maxLat, latRange, scale, offsetY), Ui.dp(getContext(), 6), dotPaint);
        dotPaint.setColor(Ui.MINT);
        canvas.drawCircle(projectX(end, minLng, maxLat, lngRange, scale, offsetX, offsetY),
                projectY(end, maxLat, latRange, scale, offsetY), Ui.dp(getContext(), 6), dotPaint);
    }

    private float projectX(DbHelper.Point p, double minLng, double maxLat, double range,
                           float scale, float ox, float oy) {
        return (float) (ox + (p.lng - minLng) * scale);
    }
    private float projectY(DbHelper.Point p, double maxLat, double range,
                           float scale, float oy) {
        return (float) (oy + (maxLat - p.lat) * scale);
    }
}

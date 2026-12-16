package com.qingdong.fit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 轨迹分享视频的逐帧绘制器：深色运动卡片风格，不依赖腾讯地图与网络。
 * 画布固定 720x1280（竖屏 9:16），静态底图只画一次，每帧只重绘已走轨迹、光点、时刻与进度条。
 */
public final class RouteVideoRenderer {
    public static final int WIDTH = 720;
    public static final int HEIGHT = 1280;
    public static final float CARD_W = 640f;
    public static final float CARD_H = 670f;

    private static final int BG_TOP = 0xFF07111F;
    private static final int BG_MID = 0xFF0B1C30;
    private static final int BG_BOTTOM = 0xFF07111F;
    private static final int TEXT = 0xFFF4F8FC;
    private static final int MUTED = 0xFF93A7BD;
    private static final int MINT = 0xFF2FE0AC;
    private static final int MINT_SOFT = 0xFF63E6BE;
    private static final int BLUE = 0xFF2F80ED;
    private static final int ORANGE = 0xFFFF9F43;

    private final RectF card = new RectF(40, 282, 40 + CARD_W, 282 + CARD_H);
    private final float[] px;
    private final float[] py;
    private final long[] times;
    private final long startMs;
    private final long totalMs;
    private final String dateLine;
    private final String speedLabel;
    private final String pointsLabel;
    private final boolean loop;
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

    private final DbHelper.Workout workout;
    private final Bitmap frame;
    private final Canvas canvas;
    private final Bitmap base;
    private Bitmap mapBg;
    private android.graphics.Rect mapSrc;
    private android.graphics.Rect mapDst;
    private final Path traveled = new Path();
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trackPath = new Path();

    private float headX;
    private float headY;

    public RouteVideoRenderer(Context context, DbHelper.Workout workout,
                              float[] lats, float[] lngs, long[] times, long startMs,
                              long totalMs, String speedLabel) {
        int n = Math.min(lats.length, Math.min(lngs.length, times.length));
        this.px = new float[n];
        this.py = new float[n];
        this.times = new long[n];
        System.arraycopy(times, 0, this.times, 0, n);
        this.startMs = startMs;
        this.totalMs = Math.max(1000L, totalMs);
        this.speedLabel = speedLabel == null ? "" : speedLabel;
        this.workout = workout;
        this.dateLine = HealthMath.dateTime(workout.startedAt) + " · " + typeLabel(workout.type);
        this.pointsLabel = n + " 个定位点";

        // 经纬度投影到平面（以首点纬度做经度收缩），保持形状并等比缩放到地图卡片内。
        double lat0 = n > 0 ? lats[0] : 0, lng0 = n > 0 ? lngs[0] : 0;
        double cosLat = Math.cos(Math.toRadians(lat0));
        double[] xs = new double[n];
        double[] ys = new double[n];
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            xs[i] = (lngs[i] - lng0) * cosLat;
            ys[i] = -(lats[i] - lat0);
            minX = Math.min(minX, xs[i]);
            maxX = Math.max(maxX, xs[i]);
            minY = Math.min(minY, ys[i]);
            maxY = Math.max(maxY, ys[i]);
        }
        float pad = 58f;
        double availW = card.width() - pad * 2;
        double availH = card.height() - pad * 2;
        double spanX = Math.max(maxX - minX, 1e-9);
        double spanY = Math.max(maxY - minY, 1e-9);
        double scale = Math.min(availW / spanX, availH / spanY);
        if (!Double.isFinite(scale) || scale <= 0) scale = 1;
        double midX = (minX + maxX) / 2.0;
        double midY = (minY + maxY) / 2.0;
        for (int i = 0; i < n; i++) {
            px[i] = (float) (card.centerX() + (xs[i] - midX) * scale);
            py[i] = (float) (card.centerY() + (ys[i] - midY) * scale);
        }
        this.loop = n >= 2 && distanceMeters(lats[0], lngs[0], lats[n - 1], lngs[n - 1]) < 15.0;

        frame = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(frame);
        base = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        drawBase(new Canvas(base), workout);
    }

    /**
     * 设置腾讯地图底图快照：按“铺满卡片居中裁切”的方式放置底图，并用地图投影得到的屏幕坐标
     * 重新定位每个轨迹点，保证路线与底图道路严格对齐。快照不可用时保持深色网格底图。
     */
    public void setMapSnapshot(Bitmap snapshot, float[] sx, float[] sy) {
        if (snapshot == null || sx == null || sy == null) return;
        if (sx.length < n() || sy.length < n()) return;
        int sw = snapshot.getWidth();
        int sh = snapshot.getHeight();
        if (sw <= 0 || sh <= 0) return;
        float cover = Math.max(card.width() / sw, card.height() / sh);
        float drawW = sw * cover;
        float drawH = sh * cover;
        float left = card.left + (card.width() - drawW) / 2f;
        float top = card.top + (card.height() - drawH) / 2f;
        mapBg = snapshot;
        mapSrc = new android.graphics.Rect(0, 0, sw, sh);
        mapDst = new android.graphics.Rect(Math.round(left), Math.round(top),
                Math.round(left + drawW), Math.round(top + drawH));
        for (int i = 0; i < n(); i++) {
            px[i] = left + sx[i] * cover;
            py[i] = top + sy[i] * cover;
        }
        drawBase(new Canvas(base), workout);
    }

    public Bitmap render(long progressMs) {
        long p = Math.max(0, Math.min(totalMs, progressMs));
        canvas.drawBitmap(base, 0, 0, null);

        updateTraveled(p);

        // 已走过的轨迹：柔光 + 主线
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setShader(null);
        stroke.setColor(0x3A2FE0AC);
        stroke.setStrokeWidth(26f);
        canvas.drawPath(traveled, stroke);
        stroke.setColor(MINT);
        stroke.setStrokeWidth(11f);
        canvas.drawPath(traveled, stroke);

        // 回放光点（蓝色光晕随 1Hz 呼吸）
        double phase = (p / 1000.0) * Math.PI * 2.0;
        float pulse = 0.5f + 0.5f * (float) Math.sin(phase);
        float haloR = 24f + 9f * pulse;
        cursorPaint.setShader(new RadialGradient(headX, headY, haloR,
                new int[]{0xAA3F8CFF, 0x332F80ED, 0x002F80ED},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(headX, headY, haloR, cursorPaint);
        cursorPaint.setShader(null);
        cursorPaint.setColor(BLUE);
        canvas.drawCircle(headX, headY, 13f, cursorPaint);
        cursorPaint.setColor(0xFFFFFFFF);
        canvas.drawCircle(headX, headY, 5.5f, cursorPaint);

        // 起 / 终 / 起终 标记（与 App 内一致）
        if (loop) {
            drawMarker(canvas, px[0], py[0], "起终", BLUE);
        } else {
            drawMarker(canvas, px[0], py[0], "起", 0xFF22C795);
            drawMarker(canvas, px[n() - 1], py[n() - 1], "终", ORANGE);
        }

        // 底部：回放时刻 + 进度条 + 说明
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(22f);
        text.setColor(MUTED);
        canvas.drawText("回放时刻", 52f, 1014f, text);

        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(MINT_SOFT);
        canvas.drawText(speedLabel, 668f, 1014f, text);

        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(64f);
        text.setColor(TEXT);
        canvas.drawText(clockFormat.format(new Date(startMs + p)), 52f, 1076f, text);

        // 进度条
        RectF track = new RectF(52f, 1100f, 668f, 1112f);
        trackPath.reset();
        trackPath.addRoundRect(track, 6f, 6f, Path.Direction.CW);
        fill.setShader(null);
        fill.setColor(0xFF1A3048);
        canvas.drawPath(trackPath, fill);
        float frac = totalMs <= 0 ? 1f : Math.max(0f, Math.min(1f, p / (float) totalMs));
        if (frac > 0f) {
            canvas.save();
            canvas.clipPath(trackPath);
            fill.setShader(new LinearGradient(52f, 0, 668f, 0,
                    new int[]{0xFF22C795, 0xFF63E6BE}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(52f, 1100f, 52f + 616f * frac, 1112f, fill);
            fill.setShader(null);
            canvas.restore();
        }

        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(22f);
        text.setColor(MUTED);
        text.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("已回放 " + elapsed(p) + " / " + elapsed(totalMs), 52f, 1156f, text);
        text.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(pointsLabel, 668f, 1156f, text);

        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(20f);
        text.setColor(0xFF56708C);
        text.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("轻动 QingDong · 轨迹回放", 360f, 1238f, text);

        return frame;
    }

    private int n() {
        return px.length;
    }

    private void updateTraveled(long p) {
        traveled.reset();
        traveled.moveTo(px[0], py[0]);
        headX = px[0];
        headY = py[0];
        int last = n() - 1;
        if (last <= 0) return;
        long target = startMs + p;
        for (int i = 1; i <= last; i++) {
            if (times[i] <= target) {
                traveled.lineTo(px[i], py[i]);
                headX = px[i];
                headY = py[i];
            } else {
                long a = times[i - 1];
                long b = times[i];
                float f = b <= a ? 1f : (target - a) / (float) (b - a);
                f = Math.max(0f, Math.min(1f, f));
                float x = px[i - 1] + (px[i] - px[i - 1]) * f;
                float y = py[i - 1] + (py[i] - py[i - 1]) * f;
                traveled.lineTo(x, y);
                headX = x;
                headY = y;
                return;
            }
        }
    }

    private void drawMarker(Canvas c, float x, float y, String label, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = 19f;
        p.setColor(0x55000000);
        c.drawCircle(x, y + 2f, r + 1f, p);
        p.setColor(color);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.5f);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(x, y, r - 1.5f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(label.length() > 1 ? 18f : 24f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(label, x, y - (fm.ascent + fm.descent) / 2f, p);
    }

    private void drawBase(Canvas c, DbHelper.Workout workout) {
        // 背景渐变 + 顶部淡薄荷光晕
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, 0, HEIGHT,
                new int[]{BG_TOP, BG_MID, BG_BOTTOM},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, WIDTH, HEIGHT, bg);
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(90f, 40f, 420f,
                new int[]{0x2863E6BE, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, WIDTH, HEIGHT, glow);

        // 标题区
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setColor(MINT_SOFT);
        text.setTextSize(25f);
        c.drawText("轻动 · 轨迹分享", 52f, 84f, text);

        text.setColor(TEXT);
        text.setTextSize(38f);
        c.drawText(dateLine, 52f, 148f, text);

        // 三项统计：距离 / 用时 / 消耗
        String[] labels = {"距离", "用时", "消耗"};
        String[] values = {
                HealthMath.distance(workout.distanceM),
                HealthMath.duration(workout.durationSec),
                Math.round(workout.calories) + " 千卡"
        };
        float[] colX = {52f, 276f, 500f};
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        for (int i = 0; i < 3; i++) {
            text.setColor(MUTED);
            text.setTextSize(22f);
            c.drawText(labels[i], colX[i], 200f, text);
            text.setColor(TEXT);
            text.setTypeface(Typeface.DEFAULT_BOLD);
            text.setTextSize(32f);
            c.drawText(values[i], colX[i], 242f, text);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        // 地图卡片
        Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardPaint.setColor(0xFF0D1E32);
        c.drawRoundRect(card, 36f, 36f, cardPaint);
        cardPaint.setStyle(Paint.Style.STROKE);
        cardPaint.setStrokeWidth(2.5f);
        cardPaint.setColor(0xFF1E3854);
        c.drawRoundRect(card, 36f, 36f, cardPaint);

        // 卡片内部：有腾讯地图快照时铺底图，否则画淡网格
        Path clip = new Path();
        clip.addRoundRect(card, 36f, 36f, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        if (mapBg != null) {
            Paint mapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(mapBg, mapSrc, mapDst, mapPaint);
        } else {
            Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
            grid.setColor(0x0CFFFFFF);
            grid.setStrokeWidth(1.5f);
            for (float gx = card.left + 80f; gx < card.right; gx += 80f) {
                c.drawLine(gx, card.top, gx, card.bottom, grid);
            }
            for (float gy = card.top + 80f; gy < card.bottom; gy += 80f) {
                c.drawLine(card.left, gy, card.right, gy, grid);
            }
        }
        c.restore();

        // 完整轨迹底线：浅色地图上用白色描边，深色网格上保持淡蓝
        Path full = new Path();
        if (n() > 1) {
            full.moveTo(px[0], py[0]);
            for (int i = 1; i < n(); i++) full.lineTo(px[i], py[i]);
        }
        Paint ghost = new Paint(Paint.ANTI_ALIAS_FLAG);
        ghost.setStyle(Paint.Style.STROKE);
        ghost.setStrokeCap(Paint.Cap.ROUND);
        ghost.setStrokeJoin(Paint.Join.ROUND);
        if (mapBg != null) {
            ghost.setStrokeWidth(14f);
            ghost.setColor(0xE6FFFFFF);
        } else {
            ghost.setStrokeWidth(9f);
            ghost.setColor(0xFF243F5C);
        }
        if (n() > 1) c.drawPath(full, ghost);

        // 重新描一次卡片边框，避免被底图盖住
        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(2.5f);
        border.setColor(0xFF1E3854);
        c.drawRoundRect(card, 36f, 36f, border);
    }

    private static String typeLabel(String type) {
        if ("run".equals(type)) return "跑步";
        if ("bike".equals(type)) return "骑行";
        if ("hike".equals(type)) return "徒步";
        if ("other".equals(type)) return "其他运动";
        if ("walk".equals(type)) return "散步";
        return "运动";
    }

    private static String elapsed(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) return String.format(Locale.CHINA, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.CHINA, "%02d:%02d", m, sec);
    }

    private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        final double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}

package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.tencent.tencentmap.mapsdk.maps.CameraUpdateFactory;
import com.tencent.tencentmap.mapsdk.maps.MapView;
import com.tencent.tencentmap.mapsdk.maps.Projection;
import com.tencent.tencentmap.mapsdk.maps.TencentMap;
import com.tencent.tencentmap.mapsdk.maps.TencentMapInitializer;
import com.tencent.tencentmap.mapsdk.maps.model.BitmapDescriptor;
import com.tencent.tencentmap.mapsdk.maps.model.BitmapDescriptorFactory;
import com.tencent.tencentmap.mapsdk.maps.model.LatLng;
import com.tencent.tencentmap.mapsdk.maps.model.LatLngBounds;
import com.tencent.tencentmap.mapsdk.maps.model.Marker;
import com.tencent.tencentmap.mapsdk.maps.model.MarkerOptions;
import com.tencent.tencentmap.mapsdk.maps.model.Polyline;
import com.tencent.tencentmap.mapsdk.maps.model.PolylineOptions;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 腾讯地图轨迹弹窗：仅在用户同意隐私说明后初始化 SDK。 */
public final class RouteMapDialog {
    private RouteMapDialog() {}

    public static void show(Activity activity, DbHelper db, DbHelper.Workout workout) {
        if (!db.prefs().getBoolean(DbHelper.KEY_MAP_PRIVACY_AGREED, false)) {
            new AlertDialog.Builder(activity)
                    .setTitle("使用腾讯地图查看轨迹")
                    .setMessage("地图由腾讯地图 SDK 提供（深圳市腾讯计算机系统有限公司）。"
                            + "加载地图时会使用网络，并向腾讯传输设备信息、网络信息、IP 地址等地图服务所需信息。\n\n"
                            + "隐私政策：https://privacy.qq.com/document/preview/a10a8634f237464da9a95f4f07e73e40\n\n"
                            + "同意后才会初始化地图并显示真实道路底图。")
                    .setNegativeButton("暂不使用", null)
                    .setPositiveButton("同意并查看", (d, w) -> {
                        db.prefs().edit().putBoolean(DbHelper.KEY_MAP_PRIVACY_AGREED, true).apply();
                        openMap(activity, db, workout);
                    })
                    .show();
            return;
        }
        openMap(activity, db, workout);
    }

    private static void openMap(Activity activity, DbHelper db, DbHelper.Workout workout) {
        List<DbHelper.Point> raw = db.getPoints(workout.id);
        List<DbHelper.Point> clean = HealthMath.cleanRoute(raw);
        List<DbHelper.Point> points = HealthMath.displayRoute(raw);
        if (points.size() < 2) {
            new AlertDialog.Builder(activity)
                    .setTitle("轨迹点不足")
                    .setMessage("这次运动没有记录到足够的有效 GPS 轨迹点，无法绘制路线。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }

        MapView mapView = null;
        try {
            TencentMapInitializer.setAgreePrivacy(activity.getApplicationContext(), true);
            TencentMapInitializer.start(activity.getApplicationContext());
            mapView = new MapView(activity);
            TencentMap map = mapView.getMap();
            if (map == null) throw new IllegalStateException("map unavailable");

            // 始终绘制一条连续折线，不再因跳点断开。
            List<LatLng> route = new ArrayList<>();
            long[] times = new long[points.size()];
            LatLngBounds.Builder bounds = new LatLngBounds.Builder();
            for (int i = 0; i < points.size(); i++) {
                DbHelper.Point p = points.get(i);
                times[i] = p.time;
                double[] gcj = wgs84ToGcj02(p.lat, p.lng);
                LatLng latLng = new LatLng(gcj[0], gcj[1]);
                route.add(latLng);
                bounds.include(latLng);
            }
            LatLng start = route.get(0);
            LatLng end = route.get(route.size() - 1);
            List<LatLng> smoothed = smoothRoute(route);
            // 轨迹统一用绿色，起终点靠标记区分。
            int routeStartColor = Ui.color("#22C795");
            int routeEndColor = Ui.color("#FF9F43");
            final Polyline routeLine = map.addPolyline(new PolylineOptions()
                    .add(smoothed.toArray(new LatLng[0]))
                    .color(routeStartColor)
                    .width(12f));
            final Marker[] markers = new Marker[2];
            double loopMeters = distanceMeters(start, end);
            if (loopMeters < 15.0) {
                // 起点和终点几乎重合（绕一圈/原路返回），合并成一个标记，避免终点标记把起点完全盖住。
                markers[0] = map.addMarker(new MarkerOptions()
                        .position(start)
                        .icon(markerIcon(activity, "起终", Ui.color("#2F80ED")))
                        .anchor(0.5f, 0.5f)
                        .zIndex(10f));
            } else {
                markers[0] = map.addMarker(new MarkerOptions()
                        .position(start)
                        .icon(markerIcon(activity, "起", routeStartColor))
                        .anchor(0.5f, 0.5f)
                        .zIndex(10f));
                markers[1] = map.addMarker(new MarkerOptions()
                        .position(end)
                        .icon(markerIcon(activity, "终", routeEndColor))
                        .anchor(0.5f, 0.5f)
                        .zIndex(10f));
            }

            final MapView finalMapView = mapView;
            viewport(map, bounds, true, fitPadding(mapView));
            map.setOnMapLoadedCallback(() -> viewport(map, bounds, true, fitPadding(finalMapView)));

            LinearLayout box = Ui.vertical(activity);
            int pad = Ui.dp(activity, 16);
            box.setPadding(pad, pad, pad, pad);
            box.addView(Ui.text(activity, HealthMath.dateTime(workout.startedAt) + " 运动轨迹", 17, Ui.TEXT, true));
            box.addView(Ui.spacer(activity, 4));
            String info = HealthMath.duration(workout.durationSec)
                    + " · " + HealthMath.distance(workout.distanceM)
                    + " · " + clean.size() + " 个定位点";
            if (loopMeters < 15.0) info += " · 已回到起点";
            box.addView(Ui.text(activity, info, 12, Ui.MUTED, false));
            box.addView(Ui.spacer(activity, 10));

            int mapHeight = Ui.dp(activity, 320);
            FrameLayout mapBox = new FrameLayout(activity);
            LinearLayout.LayoutParams mapBoxLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, mapHeight);
            mapBox.setLayoutParams(mapBoxLp);
            mapBox.setBackground(Ui.shape(Ui.SURFACE_2, 18, 0, 0));
            mapView.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            mapBox.addView(mapView);
            box.addView(mapBox);

            // 轨迹回放：按每个定位点的 recorded_at 时间戳推进光点，并显示当前时刻。
            box.addView(Ui.spacer(activity, 10));
            LinearLayout controls = Ui.horizontal(activity);
            controls.setGravity(Gravity.CENTER_VERTICAL);

            final Button playBtn = Ui.button(activity, "▶ 播放", true);
            compactButton(activity, playBtn);
            controls.addView(playBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(activity, 42)));

            final int[] speeds = {1, 2, 4, 8, 16, 32, 64};
            final int[] speedIdx = {2};
            final Button speedBtn = Ui.button(activity, speeds[speedIdx[0]] + "×", false);
            compactButton(activity, speedBtn);
            LinearLayout.LayoutParams speedLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(activity, 42));
            speedLp.leftMargin = Ui.dp(activity, 8);
            controls.addView(speedBtn, speedLp);

            final Button exportBtn = Ui.button(activity, "导出视频", false);
            compactButton(activity, exportBtn);
            LinearLayout.LayoutParams exportLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(activity, 42));
            exportLp.leftMargin = Ui.dp(activity, 8);
            controls.addView(exportBtn, exportLp);

            final long playStart = times[0];
            final long rawTotal = times[times.length - 1] - playStart;
            // 极少数记录时间戳缺失或全部相同：退化为每个点固定 1 秒均匀回放。
            final long[] playTimes = new long[times.length];
            if (rawTotal > 0) {
                System.arraycopy(times, 0, playTimes, 0, times.length);
            } else {
                for (int i = 0; i < playTimes.length; i++) playTimes[i] = playStart + i * 1000L;
            }
            final long totalMs = Math.max(1000L, playTimes[playTimes.length - 1] - playStart);
            box.addView(controls);

            LinearLayout timeRow = Ui.horizontal(activity);
            timeRow.setGravity(Gravity.CENTER_VERTICAL);
            final TextView clockView = Ui.text(activity, clock(playStart), 15, Ui.TEXT, true);
            final TextView progressView = Ui.text(activity,
                    "已回放 00:00 / " + elapsed(totalMs), 11, Ui.MUTED, false);
            timeRow.addView(clockView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            progLp.leftMargin = Ui.dp(activity, 10);
            progressView.setGravity(Gravity.END);
            timeRow.addView(progressView, progLp);
            LinearLayout.LayoutParams timeRowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            timeRowLp.topMargin = Ui.dp(activity, 8);
            box.addView(timeRow, timeRowLp);

            final Handler playHandler = new Handler(Looper.getMainLooper());
            final boolean[] playing = {false};
            final boolean[] finished = {false};
            final long[] progress = {0};
            final long[] lastTick = {SystemClock.elapsedRealtime()};
            final Marker[] cursor = {null};
            final Runnable[] tick = new Runnable[1];

            final Runnable render = () -> {
                long p = Math.max(0, Math.min(totalMs, progress[0]));
                LatLng pos = pointAt(route, playTimes, playStart, p);
                if (cursor[0] != null) cursor[0].setPosition(pos);
                clockView.setText(clock(playStart + p));
                progressView.setText("已回放 " + elapsed(p) + " / " + elapsed(totalMs));
            };

            tick[0] = new Runnable() {
                @Override public void run() {
                    if (!playing[0]) return;
                    long now = SystemClock.elapsedRealtime();
                    progress[0] += (now - lastTick[0]) * speeds[speedIdx[0]];
                    lastTick[0] = now;
                    if (progress[0] >= totalMs) {
                        progress[0] = totalMs;
                        playing[0] = false;
                        finished[0] = true;
                        playBtn.setText("▶ 重播");
                    }
                    render.run();
                    if (playing[0]) playHandler.postDelayed(this, 33);
                }
            };

            playBtn.setOnClickListener(v -> {
                if (playing[0]) {
                    playing[0] = false;
                    playHandler.removeCallbacks(tick[0]);
                    playBtn.setText("▶ 继续");
                    return;
                }
                if (finished[0] || progress[0] >= totalMs) {
                    progress[0] = 0;
                    finished[0] = false;
                }
                if (cursor[0] == null) {
                    cursor[0] = map.addMarker(new MarkerOptions()
                            .position(route.get(0))
                            .icon(playbackIcon(activity))
                            .anchor(0.5f, 0.5f)
                            .zIndex(30f));
                } else {
                    cursor[0].setVisible(true);
                }
                playing[0] = true;
                lastTick[0] = SystemClock.elapsedRealtime();
                playBtn.setText("暂停");
                render.run();
                playHandler.post(tick[0]);
            });

            speedBtn.setOnClickListener(v -> {
                String[] labels = new String[speeds.length];
                for (int i = 0; i < speeds.length; i++) {
                    labels[i] = speeds[i] + "× · 整段约 " + elapsed(totalMs / speeds[i]);
                }
                new AlertDialog.Builder(activity)
                        .setTitle("回放倍速")
                        .setSingleChoiceItems(labels, speedIdx[0], (d, which) -> {
                            speedIdx[0] = which;
                            speedBtn.setText(speeds[which] + "×");
                            lastTick[0] = SystemClock.elapsedRealtime();
                            d.dismiss();
                        })
                        .setNegativeButton("取消", null)
                        .show();
            });

            exportBtn.setOnClickListener(v -> {
                if (playing[0]) {
                    playing[0] = false;
                    playHandler.removeCallbacks(tick[0]);
                    playBtn.setText("▶ 继续");
                }
                final int curSpeed = speeds[speedIdx[0]];
                final long curVideoMs = Math.max(1000L, totalMs / curSpeed);
                final String[] labels = {
                        "按当前倍速 " + curSpeed + "×（成片约 " + elapsed(curVideoMs) + "）",
                        "固定 15 秒（约 " + Math.max(1L, Math.round(totalMs / 15000.0)) + "× 快放）",
                        "固定 30 秒（约 " + Math.max(1L, Math.round(totalMs / 30000.0)) + "× 快放）",
                        "固定 60 秒（约 " + Math.max(1L, Math.round(totalMs / 60000.0)) + "× 快放）"
                };
                final int[] exportChoice = {0};
                new AlertDialog.Builder(activity)
                        .setTitle("导出轨迹视频")
                        .setSingleChoiceItems(labels, exportChoice[0], (d, which) -> exportChoice[0] = which)
                        .setPositiveButton("确定导出", (d, w) -> {
                            long videoMs;
                            String speedLabel;
                            if (exportChoice[0] == 0) {
                                videoMs = curVideoMs;
                                speedLabel = curSpeed + "×";
                            } else {
                                videoMs = exportChoice[0] == 1 ? 15000L
                                        : exportChoice[0] == 2 ? 30000L : 60000L;
                                long effective = Math.max(1L, Math.round(totalMs / (double) videoMs));
                                speedLabel = effective + "×";
                            }
                            startExport(activity, workout, points, playTimes, playStart, totalMs,
                                    videoMs, speedLabel, map, finalMapView, route,
                                    routeLine, markers, cursor[0]);
                        })
                        .setNegativeButton("取消", null)
                        .show();
            });

            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setView(box)
                    .setPositiveButton("关闭", null)
                    .create();
            dialog.setOnShowListener(d -> {
                try {
                    finalMapView.onStart();
                    finalMapView.onResume();
                    // 布局完成后按地图视图与视频卡片的比例重新适配视野，确保裁切后路线不被切到。
                    finalMapView.post(() -> viewport(map, bounds, false, fitPadding(finalMapView)));
                } catch (Throwable ignored) {}
            });
            dialog.setOnDismissListener(d -> {
                playing[0] = false;
                playHandler.removeCallbacks(tick[0]);
                finalMapView.onPause();
                finalMapView.onStop();
                finalMapView.onDestroy();
            });
            dialog.show();
        } catch (Throwable error) {
            if (mapView != null) {
                try { mapView.onDestroy(); } catch (Throwable ignored) {}
            }
            new AlertDialog.Builder(activity)
                    .setTitle("地图暂时无法加载")
                    .setMessage("请检查网络后重试。已为你保留简化轨迹图。")
                    .setPositiveButton("查看简化轨迹", (d, w) -> showFallback(activity, db, workout))
                    .setNegativeButton("关闭", null)
                    .show();
        }
    }

    /** 截取腾讯地图底图后，后台线程把回放动画渲染为 H.264 MP4，写入相册并提供分享（微信等）。 */
    private static void startExport(Activity activity, DbHelper.Workout workout,
                                    List<DbHelper.Point> points, long[] playTimes,
                                    long startMs, long totalMs, long videoMs, String speedLabel,
                                    TencentMap map, MapView mapView, List<LatLng> route,
                                    Polyline routeLine, Marker[] markers, Marker cursor) {
        int count = Math.min(points.size(), playTimes.length);
        if (count < 2) {
            Toast.makeText(activity, "轨迹点不足，无法导出", Toast.LENGTH_SHORT).show();
            return;
        }
        final float[] lats = new float[count];
        final float[] lngs = new float[count];
        final long[] times = new long[count];
        for (int i = 0; i < count; i++) {
            DbHelper.Point p = points.get(i);
            lats[i] = (float) p.lat;
            lngs[i] = (float) p.lng;
            times[i] = playTimes[i];
        }
        // 先截取当前腾讯地图底图（临时隐藏轨迹与标记），再开始渲染；截图失败则回退深色网格。
        captureMapBase(map, mapView, route, routeLine, markers, cursor, base ->
                beginExport(activity, workout, lats, lngs, times, startMs, totalMs,
                        videoMs, speedLabel, base));
    }

    private static final class MapBase {
        final Bitmap bitmap;
        final float[] sx;
        final float[] sy;

        MapBase(Bitmap bitmap, float[] sx, float[] sy) {
            this.bitmap = bitmap;
            this.sx = sx;
            this.sy = sy;
        }
    }

    private interface MapBaseCallback {
        void onReady(MapBase base);
    }

    /** 临时隐藏折线/标记/回放点后截取腾讯地图底图，并记录每个轨迹点在地图上的屏幕坐标。 */
    private static void captureMapBase(TencentMap map, MapView mapView, List<LatLng> route,
                                       Polyline routeLine, Marker[] markers, Marker cursor,
                                       MapBaseCallback callback) {
        final int vw = mapView.getWidth();
        final int vh = mapView.getHeight();
        if (map == null || vw <= 0 || vh <= 0) {
            callback.onReady(null);
            return;
        }
        final boolean cursorVisible = cursor != null && cursor.isVisible();
        final boolean[] finished = {false};
        final Handler main = new Handler(Looper.getMainLooper());
        final Runnable restore = () -> {
            try { if (routeLine != null) routeLine.setVisible(true); } catch (Throwable ignored) {}
            if (markers != null) {
                for (Marker m : markers) {
                    if (m != null) {
                        try { m.setVisible(true); } catch (Throwable ignored) {}
                    }
                }
            }
            if (cursor != null) {
                try { cursor.setVisible(cursorVisible); } catch (Throwable ignored) {}
            }
        };
        final Runnable[] timeout = new Runnable[1];
        timeout[0] = () -> {
            if (finished[0]) return;
            finished[0] = true;
            restore.run();
            callback.onReady(null);
        };
        main.postDelayed(timeout[0], 4500L);

        try {
            if (routeLine != null) routeLine.setVisible(false);
            if (markers != null) {
                for (Marker m : markers) {
                    if (m != null) m.setVisible(false);
                }
            }
            if (cursor != null) cursor.setVisible(false);
        } catch (Throwable ignored) {}

        // 等一帧让隐藏覆盖物生效后再截图。
        mapView.postDelayed(() -> {
            if (finished[0]) return;
            try {
                map.snapshot(bmp -> {
                    main.removeCallbacks(timeout[0]);
                    if (finished[0]) return;
                    finished[0] = true;
                    MapBase base = null;
                    try {
                        if (bmp != null && bmp.getWidth() > 0 && bmp.getHeight() > 0) {
                            float kx = bmp.getWidth() / (float) vw;
                            float ky = bmp.getHeight() / (float) vh;
                            float[] sx = new float[route.size()];
                            float[] sy = new float[route.size()];
                            Projection projection = map.getProjection();
                            for (int i = 0; i < route.size(); i++) {
                                Point pt = projection.toScreenLocation(route.get(i));
                                sx[i] = pt.x * kx;
                                sy[i] = pt.y * ky;
                            }
                            base = new MapBase(bmp, sx, sy);
                        }
                    } catch (Throwable ignored) {}
                    restore.run();
                    callback.onReady(base);
                });
            } catch (Throwable t) {
                main.removeCallbacks(timeout[0]);
                if (finished[0]) return;
                finished[0] = true;
                restore.run();
                callback.onReady(null);
            }
        }, 180L);
    }

    private static void beginExport(Activity activity, DbHelper.Workout workout,
                                    float[] lats, float[] lngs, long[] times,
                                    long startMs, long totalMs, long videoMs,
                                    String speedLabel, MapBase mapBase) {
        if (activity.isFinishing()) return;
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
        final String name = "轻动轨迹_" + stamp + ".mp4";
        File cacheDir = new File(activity.getCacheDir(), "route_export");
        if (!cacheDir.exists()) cacheDir.mkdirs();
        final File outFile = new File(cacheDir, name);

        final ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        final TextView status = Ui.text(activity, "正在渲染轨迹视频… 0%", 13, Ui.MUTED, false);
        TextView tip = Ui.text(activity, "倍速 " + speedLabel + " · 成片 " + elapsed(videoMs)
                + "\n导出期间请保持轻动在前台运行", 12, Ui.MUTED, false);
        LinearLayout pbox = Ui.vertical(activity);
        int pad = Ui.dp(activity, 20);
        pbox.setPadding(pad, pad, pad, pad);
        pbox.addView(status);
        pbox.addView(Ui.spacer(activity, 10));
        pbox.addView(bar);
        pbox.addView(Ui.spacer(activity, 10));
        pbox.addView(tip);

        final boolean[] cancelled = {false};
        final AlertDialog progress = new AlertDialog.Builder(activity)
                .setTitle("导出轨迹视频")
                .setView(pbox)
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> cancelled[0] = true)
                .create();
        progress.show();

        final Context appContext = activity.getApplicationContext();
        new Thread(() -> {
            try {
                RouteVideoRenderer renderer = new RouteVideoRenderer(appContext, workout,
                        lats, lngs, times, startMs, totalMs, speedLabel);
                if (mapBase != null) {
                    renderer.setMapSnapshot(mapBase.bitmap, mapBase.sx, mapBase.sy);
                }
                RouteVideoExporter.export(outFile, renderer, videoMs, totalMs,
                        new RouteVideoExporter.Callback() {
                            private int lastPct = -1;

                            @Override public void onProgress(int percent) {
                                if (percent == lastPct) return;
                                lastPct = percent;
                                activity.runOnUiThread(() -> {
                                    if (!progress.isShowing()) return;
                                    bar.setProgress(percent);
                                    status.setText("正在渲染轨迹视频… " + percent + "%");
                                });
                            }

                            @Override public boolean isCancelled() { return cancelled[0]; }
                        });
                final Uri uri = saveToGallery(activity, outFile, name);
                activity.runOnUiThread(() -> {
                    dismissQuietly(progress);
                    showExportDone(activity, uri, name, speedLabel, videoMs);
                });
            } catch (RouteVideoExporter.CancelledException ce) {
                activity.runOnUiThread(() -> {
                    dismissQuietly(progress);
                    if (!activity.isFinishing()) {
                        Toast.makeText(activity, "已取消导出", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Throwable error) {
                final String msg = error.getMessage() != null
                        ? error.getMessage() : error.getClass().getSimpleName();
                activity.runOnUiThread(() -> {
                    dismissQuietly(progress);
                    if (activity.isFinishing()) return;
                    new AlertDialog.Builder(activity)
                            .setTitle("导出失败")
                            .setMessage("轨迹视频未能导出：" + msg + "\n可稍后重试，或直接录屏分享回放动画。")
                            .setPositiveButton("知道了", null)
                            .show();
                });
            } finally {
                if (outFile.exists()) outFile.delete();
            }
        }, "route-video-export").start();
    }

    private static void dismissQuietly(AlertDialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (Throwable ignored) {}
    }

    /** API 29+ 写入系统相册 Movies/轻动；旧系统写入应用导出目录并通过 ContentProvider 分享。 */
    private static Uri saveToGallery(Activity activity, File src, String name) throws IOException {
        ContentResolver resolver = activity.getContentResolver();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/轻动");
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
            Uri uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("无法在相册中创建视频文件");
            try {
                try (OutputStream os = resolver.openOutputStream(uri)) {
                    if (os == null) throw new IOException("无法写入相册视频文件");
                    copyFile(src, os);
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Video.Media.IS_PENDING, 0);
                resolver.update(uri, done, null, null);
                return uri;
            } catch (IOException | RuntimeException e) {
                try { resolver.delete(uri, null, null); } catch (Throwable ignored) {}
                throw e;
            }
        }
        File dir = activity.getExternalFilesDir("exports");
        if (dir == null) throw new IOException("存储空间不可用");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建导出目录");
        File target = new File(dir, name);
        try (FileOutputStream os = new FileOutputStream(target)) {
            copyFile(src, os);
        }
        return ExportFileProvider.uriFor(activity, target);
    }

    private static void copyFile(File src, OutputStream os) throws IOException {
        try (FileInputStream in = new FileInputStream(src)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
        }
        os.flush();
    }

    private static void showExportDone(Activity activity, Uri uri, String name,
                                       String speedLabel, long videoMs) {
        if (activity.isFinishing()) return;
        String where = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? "已保存到相册：Movies/轻动/" + name
                : "已保存到应用目录：" + name;
        new AlertDialog.Builder(activity)
                .setTitle("导出完成")
                .setMessage("倍速 " + speedLabel + " · 成片 " + elapsed(videoMs) + "\n" + where)
                .setPositiveButton("分享到微信等", (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("video/mp4");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.setClipData(ClipData.newRawUri("轨迹视频", uri));
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        activity.startActivity(Intent.createChooser(send, "分享轨迹视频"));
                    } catch (Throwable t) {
                        Toast.makeText(activity, "没有可用于分享的应用", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("完成", null)
                .show();
    }

    private static double distanceMeters(LatLng a, LatLng b) {
        final double r = 6371000.0;
        double dLat = Math.toRadians(b.latitude - a.latitude);
        double dLng = Math.toRadians(b.longitude - a.longitude);
        double s = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.latitude)) * Math.cos(Math.toRadians(b.latitude))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.atan2(Math.sqrt(s), Math.sqrt(1 - s));
    }

    /** 回放控制按钮：缩小高度与内边距，放进地图下方一行。 */
    private static void compactButton(Activity activity, Button button) {
        int h = Ui.dp(activity, 42);
        button.setTextSize(14);
        button.setMinHeight(h);
        button.setMinimumHeight(h);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(Ui.dp(activity, 14), 0, Ui.dp(activity, 14), 0);
    }

    /** 回放光点：蓝色外晕 + 蓝环 + 白色圆心，和起/终点标记区分开。 */
    private static BitmapDescriptor playbackIcon(Activity activity) {
        int size = Ui.dp(activity, 28);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = size / 2f;
        float cy = size / 2f;
        float r = size / 2f;
        paint.setColor(0x552F80ED);
        canvas.drawCircle(cx, cy, r, paint);
        paint.setColor(0xFF2F80ED);
        canvas.drawCircle(cx, cy, r * 0.62f, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(cx, cy, r * 0.30f, paint);
        return BitmapDescriptorFactory.fromBitmap(bitmap);
    }

    /** 按时间戳在相邻两个轨迹点之间线性插值，保证回放速度与真实时间一致。 */
    private static LatLng pointAt(List<LatLng> route, long[] times, long start, long progressMs) {
        int last = route.size() - 1;
        if (last <= 0) return route.get(0);
        long target = start + progressMs;
        if (target <= times[0]) return route.get(0);
        if (target >= times[last]) return route.get(last);
        int lo = 0, hi = last;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= target) lo = mid;
            else hi = mid;
        }
        long span = times[hi] - times[lo];
        float f = span <= 0 ? 1f : (target - times[lo]) / (float) span;
        LatLng a = route.get(lo);
        LatLng b = route.get(hi);
        return new LatLng(a.latitude + (b.latitude - a.latitude) * f,
                a.longitude + (b.longitude - a.longitude) * f);
    }

    private static String clock(long millis) {
        return new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date(millis));
    }

    private static String elapsed(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) return String.format(Locale.CHINA, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.CHINA, "%02d:%02d", m, sec);
    }

    /** 自绘圆形标记（起/终/起终），不依赖 SDK 默认图标，保证任何机型都能看见。 */
    private static BitmapDescriptor markerIcon(Activity activity, String label, int fill) {
        int size = Ui.dp(activity, 36);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = size / 2f;
        float cy = size / 2f;
        float radius = size / 2f - Ui.dp(activity, 2);
        paint.setColor(0x55000000);
        canvas.drawCircle(cx, cy + Ui.dp(activity, 1), radius, paint);
        paint.setColor(fill);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(activity, 2));
        paint.setColor(Color.WHITE);
        canvas.drawCircle(cx, cy, radius - Ui.dp(activity, 1), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(Ui.dp(activity, label.length() > 1 ? 12 : 15));
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(label, cx, baseline, paint);
        return BitmapDescriptorFactory.fromBitmap(bitmap);
    }

    /** Chaikin 平滑：让折线转角更柔和，同时保留起终点与整体走向。 */
    private static List<LatLng> smoothRoute(List<LatLng> source) {
        if (source.size() < 3) return source;
        List<LatLng> out = new ArrayList<>();
        out.add(source.get(0));
        for (int i = 0; i < source.size() - 1; i++) {
            LatLng a = source.get(i);
            LatLng b = source.get(i + 1);
            out.add(new LatLng(a.latitude * 0.75 + b.latitude * 0.25,
                    a.longitude * 0.75 + b.longitude * 0.25));
            out.add(new LatLng(a.latitude * 0.25 + b.latitude * 0.75,
                    a.longitude * 0.25 + b.longitude * 0.75));
        }
        out.add(source.get(source.size() - 1));
        return out;
    }

    /** 让轨迹在视频卡片（640x670 居中裁切）内也完整可见：按地图视图与卡片比例预留裁切余量。 */
    private static int fitPadding(MapView mapView) {
        int w = mapView.getWidth();
        int h = mapView.getHeight();
        if (w <= 0 || h <= 0) return 70;
        float cover = Math.max(RouteVideoRenderer.CARD_W / w, RouteVideoRenderer.CARD_H / h);
        float visibleW = RouteVideoRenderer.CARD_W / cover;
        float visibleH = RouteVideoRenderer.CARD_H / cover;
        float cropX = Math.max(0f, (w - visibleW) / 2f);
        float cropY = Math.max(0f, (h - visibleH) / 2f);
        return (int) Math.ceil(Math.max(cropX, cropY)) + 40;
    }

    private static void viewport(TencentMap map, LatLngBounds.Builder bounds, boolean animate, int padding) {
        try {
            if (animate) map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), padding));
            else map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), padding));
        } catch (Throwable ignored) {}
    }

    private static void showFallback(Activity activity, DbHelper db, DbHelper.Workout workout) {
        RouteView route = new RouteView(activity);
        route.setPoints(HealthMath.displayRoute(db.getPoints(workout.id)));
        LinearLayout box = Ui.vertical(activity);
        int p = Ui.dp(activity, 20);
        box.setPadding(p, p, p, p);
        box.addView(Ui.text(activity, HealthMath.dateTime(workout.startedAt) + " 运动轨迹", 17, Ui.TEXT, true));
        box.addView(Ui.spacer(activity, 10));
        LinearLayout.LayoutParams routeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 260));
        route.setLayoutParams(routeLp);
        route.setBackground(Ui.shape(Ui.SURFACE_2, 18, 0, 0));
        box.addView(route);
        new AlertDialog.Builder(activity).setView(box).setPositiveButton("关闭", null).show();
    }

    /** GPS 使用 WGS-84，腾讯地图境内使用 GCJ-02；不转换路线会整体偏移。 */
    private static double[] wgs84ToGcj02(double lat, double lng) {
        if (lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271) {
            return new double[]{lat, lng};
        }
        double a = 6378245.0;
        double ee = 0.00669342162296594323;
        double dLat = transformLat(lng - 105.0, lat - 35.0);
        double dLng = transformLng(lng - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * Math.PI;
        double magic = Math.sin(radLat);
        magic = 1 - ee * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * Math.PI);
        dLng = (dLng * 180.0) / (a / sqrtMagic * Math.cos(radLat) * Math.PI);
        return new double[]{lat + dLat, lng + dLng};
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLng(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }
}

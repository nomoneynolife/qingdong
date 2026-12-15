package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.tencent.tencentmap.mapsdk.maps.CameraUpdateFactory;
import com.tencent.tencentmap.mapsdk.maps.MapView;
import com.tencent.tencentmap.mapsdk.maps.TencentMap;
import com.tencent.tencentmap.mapsdk.maps.TencentMapInitializer;
import com.tencent.tencentmap.mapsdk.maps.model.BitmapDescriptor;
import com.tencent.tencentmap.mapsdk.maps.model.BitmapDescriptorFactory;
import com.tencent.tencentmap.mapsdk.maps.model.LatLng;
import com.tencent.tencentmap.mapsdk.maps.model.LatLngBounds;
import com.tencent.tencentmap.mapsdk.maps.model.MarkerOptions;
import com.tencent.tencentmap.mapsdk.maps.model.PolylineOptions;

import java.util.ArrayList;
import java.util.List;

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
            LatLngBounds.Builder bounds = new LatLngBounds.Builder();
            for (DbHelper.Point p : points) {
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
            map.addPolyline(new PolylineOptions()
                    .add(smoothed.toArray(new LatLng[0]))
                    .color(routeStartColor)
                    .width(12f));
            double loopMeters = distanceMeters(start, end);
            if (loopMeters < 15.0) {
                // 起点和终点几乎重合（绕一圈/原路返回），合并成一个标记，避免终点标记把起点完全盖住。
                map.addMarker(new MarkerOptions()
                        .position(start)
                        .icon(markerIcon(activity, "起终", Ui.color("#2F80ED")))
                        .anchor(0.5f, 0.5f)
                        .zIndex(10f));
            } else {
                map.addMarker(new MarkerOptions()
                        .position(start)
                        .icon(markerIcon(activity, "起", routeStartColor))
                        .anchor(0.5f, 0.5f)
                        .zIndex(10f));
                map.addMarker(new MarkerOptions()
                        .position(end)
                        .icon(markerIcon(activity, "终", routeEndColor))
                        .anchor(0.5f, 0.5f)
                        .zIndex(10f));
            }

            final MapView finalMapView = mapView;
            viewport(map, bounds, true);
            map.setOnMapLoadedCallback(() -> viewport(map, bounds, true));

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

            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setView(box)
                    .setPositiveButton("关闭", null)
                    .create();
            dialog.setOnShowListener(d -> {
                try {
                    finalMapView.onStart();
                    finalMapView.onResume();
                } catch (Throwable ignored) {}
            });
            dialog.setOnDismissListener(d -> {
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

    private static double distanceMeters(LatLng a, LatLng b) {
        final double r = 6371000.0;
        double dLat = Math.toRadians(b.latitude - a.latitude);
        double dLng = Math.toRadians(b.longitude - a.longitude);
        double s = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.latitude)) * Math.cos(Math.toRadians(b.latitude))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.atan2(Math.sqrt(s), Math.sqrt(1 - s));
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

    private static void viewport(TencentMap map, LatLngBounds.Builder bounds, boolean animate) {
        try {
            if (animate) map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), 70));
            else map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), 70));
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

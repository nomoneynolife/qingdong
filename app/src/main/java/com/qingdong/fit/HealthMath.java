package com.qingdong.fit;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class HealthMath {
    private HealthMath() {}

    public static double bmi(double weightKg, double heightCm) {
        if (heightCm <= 0) return 0;
        double h = heightCm / 100.0;
        return weightKg / (h * h);
    }

    public static double metForType(String type) {
        if ("run".equals(type)) return 8.0;
        if ("bike".equals(type)) return 6.8;
        if ("hike".equals(type)) return 5.3;
        if ("walk".equals(type)) return 3.5;
        return 5.0;
    }

    public static double calories(double weightKg, String type, long durationSec) {
        double minutes = Math.max(0, durationSec) / 60.0;
        return metForType(type) * 3.5 * weightKg / 200.0 * minutes;
    }

    /**
     * GPS 静止时会围绕真实位置来回跳动数米，直接连线会形成杂乱折线。
     * 以最后保留的点为锚点：只有新点相对锚点产生足够位移、且速度合理时才保留。
     */
    public static List<DbHelper.Point> cleanRoute(List<DbHelper.Point> points) {
        List<DbHelper.Point> result = new ArrayList<>();
        DbHelper.Point anchor = null;
        for (DbHelper.Point p : points) {
            if (!isUsablePoint(p)) continue;
            if (anchor == null) {
                result.add(p);
                anchor = p;
                continue;
            }
            if (!shouldAcceptRoutePoint(anchor, p)) continue;
            result.add(p);
            anchor = p;
        }
        return result;
    }

    public static boolean shouldAcceptRoutePoint(DbHelper.Point from, DbHelper.Point to) {
        if (!isUsablePoint(from) || !isUsablePoint(to)) return false;
        long dtMillis = to.time - from.time;
        if (dtMillis <= 0) return false;
        double dt = dtMillis / 1000.0;
        double meters = haversine(from.lat, from.lng, to.lat, to.lng);
        // 位移阈值至少 8 米，精度越差要求越大，用来吞掉原地 GPS 漂移。
        double threshold = Math.max(8.0, Math.max(from.accuracy, to.accuracy) * 1.2);
        if (meters < threshold) return false;
        // 短时间内的巨大跳跃通常是多径或切换基站造成的异常点。
        return meters / dt <= 20.0;
    }

    /**
     * 地图展示用：在 cleanRoute 基础上把彼此距离很近的连续点合并成质心。
     * 这样原地停留产生的 GPS 小范围来回漂移会被压成少量点，同时整条轨迹始终首尾连续。
     */
    public static List<DbHelper.Point> displayRoute(List<DbHelper.Point> points) {
        List<DbHelper.Point> clean = cleanRoute(points);
        if (clean.size() < 3) return clean;
        List<DbHelper.Point> result = new ArrayList<>();
        List<DbHelper.Point> cluster = new ArrayList<>();
        for (DbHelper.Point p : clean) {
            if (!cluster.isEmpty()) {
                double lat = 0, lng = 0;
                for (DbHelper.Point q : cluster) { lat += q.lat; lng += q.lng; }
                lat /= cluster.size();
                lng /= cluster.size();
                if (haversine(lat, lng, p.lat, p.lng) > 20.0) {
                    result.add(average(cluster));
                    cluster.clear();
                }
            }
            cluster.add(p);
        }
        if (!cluster.isEmpty()) result.add(average(cluster));
        if (result.size() < 2) {
            result = new ArrayList<>(clean);
        }
        // 首尾必须用真实的第一/最后一个可用点：簇质心会让两端向内缩，而 cleanRoute
        // 会丢弃距上一个锚点不足 8m 的尾部小位移点，导致回程线末端离起点标记差一截。
        result.set(0, clean.get(0));
        DbHelper.Point trueEnd = clean.get(clean.size() - 1);
        for (int i = points.size() - 1; i >= 0; i--) {
            DbHelper.Point p = points.get(i);
            if (isUsablePoint(p)) {
                trueEnd = p;
                break;
            }
        }
        result.set(result.size() - 1, trueEnd);
        return result;
    }

    private static DbHelper.Point average(List<DbHelper.Point> cluster) {
        DbHelper.Point p = new DbHelper.Point();
        for (DbHelper.Point q : cluster) {
            p.lat += q.lat;
            p.lng += q.lng;
            p.altitude += q.altitude;
            p.accuracy += q.accuracy;
            p.speed += q.speed;
        }
        int n = cluster.size();
        p.lat /= n;
        p.lng /= n;
        p.altitude /= n;
        p.accuracy /= n;
        p.speed /= n;
        p.time = cluster.get(n - 1).time;
        return p;
    }

    public static double routeDistance(List<DbHelper.Point> points) {
        List<DbHelper.Point> clean = cleanRoute(points);
        double total = 0;
        for (int i = 1; i < clean.size(); i++) {
            total += haversine(clean.get(i - 1).lat, clean.get(i - 1).lng,
                    clean.get(i).lat, clean.get(i).lng);
        }
        return total;
    }

    public static long activeSeconds(List<DbHelper.Point> points) {
        List<DbHelper.Point> clean = cleanRoute(points);
        long total = 0;
        for (int i = 1; i < clean.size(); i++) {
            long dt = Math.max(0, (clean.get(i).time - clean.get(i - 1).time) / 1000);
            total += Math.min(dt, 30);
        }
        return total;
    }

    private static boolean isUsablePoint(DbHelper.Point p) {
        return p.accuracy > 0 && p.accuracy <= 20;
    }

    public static boolean isValidMovement(DbHelper.Point from, DbHelper.Point to) {
        return shouldAcceptRoutePoint(from, to);
    }

    public static double segmentDistance(double lat1, double lon1, double lat2, double lon2) {
        return haversine(lat1, lon1, lat2, lon2);
    }

    private static double haversine(double lat1, double lon1, double lat2, double lon2) {
        final double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public static String duration(long seconds) {
        long s = Math.max(0, seconds);
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) return String.format(Locale.CHINA, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.CHINA, "%02d:%02d", m, sec);
    }

    public static String distance(double meters) {
        if (meters >= 1000) return String.format(Locale.CHINA, "%.2f km", meters / 1000.0);
        return String.format(Locale.CHINA, "%.0f m", meters);
    }

    public static String dateTime(long millis) {
        return new SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(new Date(millis));
    }

    public static String liverLabel(int grade) {
        switch (grade) {
            case 0: return "正常";
            case 1: return "轻度";
            case 2: return "中度";
            case 3: return "重度";
            default: return "未录入";
        }
    }

    public static String bmiLabel(double bmi) {
        if (bmi < 18.5) return "偏瘦";
        if (bmi < 24) return "正常";
        if (bmi < 28) return "超重";
        return "肥胖";
    }
}

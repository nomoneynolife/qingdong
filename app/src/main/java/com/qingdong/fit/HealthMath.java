package com.qingdong.fit;

import java.text.SimpleDateFormat;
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

    public static double routeDistance(List<DbHelper.Point> points) {
        double total = 0;
        DbHelper.Point previous = null;
        for (DbHelper.Point p : points) {
            if (!isUsablePoint(p)) continue;
            if (previous != null && isValidMovement(previous, p)) {
                total += haversine(previous.lat, previous.lng, p.lat, p.lng);
            }
            previous = p;
        }
        return total;
    }

    public static long activeSeconds(List<DbHelper.Point> points) {
        long total = 0;
        DbHelper.Point previous = null;
        for (DbHelper.Point p : points) {
            if (!isUsablePoint(p)) continue;
            if (previous != null && isValidMovement(previous, p)) {
                long dt = Math.max(0, (p.time - previous.time) / 1000);
                total += Math.min(dt, 30);
            }
            previous = p;
        }
        return total;
    }

    private static boolean isUsablePoint(DbHelper.Point p) {
        return p.accuracy <= 30;
    }

    public static boolean isValidMovement(DbHelper.Point from, DbHelper.Point to) {
        if (from.accuracy > 30 || to.accuracy > 30) return false;
        long dt = Math.max(1, (to.time - from.time) / 1000);
        double meters = haversine(from.lat, from.lng, to.lat, to.lng);
        double speed = meters / dt;
        double maxReasonable = Math.max(25.0, dt * 55.0);
        return meters >= 1.5 && speed >= 0.4 && meters <= maxReasonable;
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

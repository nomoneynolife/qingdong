package com.qingdong.fit;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.Manifest;

public final class WorkoutService extends Service {
    public static final String ACTION_START = "com.qingdong.fit.START_WORKOUT";
    public static final String ACTION_STOP = "com.qingdong.fit.STOP_WORKOUT";
    public static final String ACTION_UPDATED = "com.qingdong.fit.WORKOUT_UPDATED";
    public static final String ACTION_STATE_CHANGED = "com.qingdong.fit.WORKOUT_STATE_CHANGED";
    public static final String ACTION_FINISHED = "com.qingdong.fit.WORKOUT_FINISHED";
    private static final int NOTIFICATION_ID = 2001;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private DbHelper db;
    private LocationManager locationManager;
    private long workoutId;
    private long startedAt;
    private String type = "walk";
    private double distance = 0;
    private long activeSeconds = 0;
    private DbHelper.Point lastPoint;
    private boolean stopping;

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location location) { acceptLocation(location); }
        @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) {}
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) {}
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (workoutId <= 0 || stopping) return;
            updateProgress(false);
            updateNotification();
            sendBroadcast(new Intent(ACTION_UPDATED).setPackage(getPackageName()));
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        db = new DbHelper(this);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopWorkout();
            return START_NOT_STICKY;
        }
        startForegroundNotification();
        restoreOrCreateWorkout(intent);
        startLocationUpdates();
        sendBroadcast(new Intent(ACTION_STATE_CHANGED).setPackage(getPackageName()));
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        return START_STICKY;
    }

    private void startForegroundNotification() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }

    private void restoreOrCreateWorkout(Intent intent) {
        if (workoutId > 0) return;
        workoutId = db.prefs().getLong(DbHelper.KEY_ACTIVE_ID, 0);
        startedAt = db.prefs().getLong(DbHelper.KEY_ACTIVE_START, 0);
        type = db.prefs().getString(DbHelper.KEY_ACTIVE_TYPE, "walk");
        DbHelper.Workout existing = workoutId > 0 ? db.getWorkout(workoutId) : null;
        if (existing == null || existing.endedAt > 0) {
            if (intent != null && intent.hasExtra("type")) type = intent.getStringExtra("type");
            startedAt = System.currentTimeMillis();
            workoutId = db.createWorkout(startedAt, type);
            db.prefs().edit()
                    .putLong(DbHelper.KEY_ACTIVE_ID, workoutId)
                    .putLong(DbHelper.KEY_ACTIVE_START, startedAt)
                    .putString(DbHelper.KEY_ACTIVE_TYPE, type)
                    .apply();
        } else {
            type = existing.type;
        }
        java.util.List<DbHelper.Point> points = db.getPoints(workoutId);
        distance = HealthMath.routeDistance(points);
        activeSeconds = HealthMath.activeSeconds(points);
        if (!points.isEmpty()) lastPoint = points.get(points.size() - 1);
    }

    private void startLocationUpdates() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 3, listener, Looper.getMainLooper());
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 8, listener, Looper.getMainLooper());
        } catch (SecurityException | IllegalArgumentException ignored) {}
    }

    private void acceptLocation(Location location) {
        if (workoutId <= 0 || stopping || location.getAccuracy() > 35) return;
        DbHelper.Point point = new DbHelper.Point();
        point.lat = location.getLatitude();
        point.lng = location.getLongitude();
        point.altitude = location.hasAltitude() ? location.getAltitude() : 0;
        point.accuracy = location.getAccuracy();
        point.speed = location.hasSpeed() ? location.getSpeed() : 0;
        point.time = System.currentTimeMillis();
        db.addPoint(workoutId, point.lat, point.lng, point.altitude, point.accuracy, point.speed, point.time);

        if (lastPoint != null && HealthMath.isValidMovement(lastPoint, point)) {
            long dt = Math.max(0, (point.time - lastPoint.time) / 1000);
            distance += HealthMath.segmentDistance(lastPoint.lat, lastPoint.lng, point.lat, point.lng);
            activeSeconds += Math.min(dt, 30);
        }
        lastPoint = point;
        updateProgress(true);
    }

    private void updateProgress(boolean persist) {
        if (workoutId <= 0) return;
        long duration = Math.max(0, (System.currentTimeMillis() - startedAt) / 1000);
        double weight = 65;
        DbHelper.Profile profile = db.getProfile();
        if (profile != null) weight = profile.weightKg;
        double kcal = HealthMath.calories(weight, type, activeSeconds);
        if (persist) db.updateWorkoutProgress(workoutId, duration, distance, kcal);
    }

    private void stopWorkout() {
        if (stopping) return;
        stopping = true;
        handler.removeCallbacks(ticker);
        try { locationManager.removeUpdates(listener); } catch (SecurityException ignored) {}
        if (workoutId > 0) {
            long end = System.currentTimeMillis();
            long duration = Math.max(0, (end - startedAt) / 1000);
            double weight = 65;
            DbHelper.Profile profile = db.getProfile();
            if (profile != null) weight = profile.weightKg;
            java.util.List<DbHelper.Point> points = db.getPoints(workoutId);
            distance = HealthMath.routeDistance(points);
            activeSeconds = HealthMath.activeSeconds(points);
            double kcal = HealthMath.calories(weight, type, activeSeconds);
            double avgSpeed = duration > 0 ? distance / duration : 0;
            db.finishWorkout(workoutId, end, duration, distance, kcal, avgSpeed);
            db.prefs().edit().remove(DbHelper.KEY_ACTIVE_ID)
                    .remove(DbHelper.KEY_ACTIVE_START).remove(DbHelper.KEY_ACTIVE_TYPE).apply();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        sendBroadcast(new Intent(ACTION_FINISHED).setPackage(getPackageName()));
    }

    private Notification buildNotification() {
        long elapsed = workoutId > 0 ? Math.max(0, System.currentTimeMillis() - startedAt) : 0;
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 2002, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, WorkoutService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2003, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, FitApp.CHANNEL_WORKOUT)
                : new Notification.Builder(this);
        return builder.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("轻动正在记录")
                .setContentText(HealthMath.duration(elapsed) + " · " + HealthMath.distance(distance))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPi)
                .addAction(0, "停止运动", stopPi)
                .build();
    }

    private void updateNotification() {
        try {
            NotificationManagerCompatShim.notify(this, NOTIFICATION_ID, buildNotification());
        } catch (SecurityException ignored) {}
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(ticker);
        try { locationManager.removeUpdates(listener); } catch (SecurityException ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private static final class NotificationManagerCompatShim {
        static void notify(Service service, int id, Notification notification) {
            NotificationManager manager = service.getSystemService(NotificationManager.class);
            manager.notify(id, notification);
        }
    }
}

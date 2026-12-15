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
import android.os.PowerManager;
import android.os.SystemClock;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.provider.Settings;
import android.util.Log;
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
    private volatile long steps = 0;
    private DbHelper.Point lastPoint;
    private boolean stopping;
    private boolean locationListening;
    private long lastFixElapsed;
    private long lastFilterElapsed;
    private volatile long lastProviderFixElapsed;
    private long lastListenerRestartElapsed;
    private PowerManager.WakeLock wakeLock;
    private long lastAccElapsed;
    private boolean lastLoggedStill;
    private long stepsAtLastFix;
    private int rejectedFixes;
    private PositionFilter positionFilter;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor stepCounter;
    private boolean stepRegistered;
    private long stepBase = -1;
    private long lastStepCounter = -1;
    private final float[] accWindow = new float[40];
    private int accIndex;
    private int accCount;
    private boolean accRegistered;
    private volatile boolean deviceStill;

    /** 手机静止时 GPS 会原地漂移，用加速度计方差判断“真的没动”，避免把漂移写成轨迹。 */
    private final SensorEventListener accListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;
            lastAccElapsed = SystemClock.elapsedRealtime();
            float x = event.values[0], y = event.values[1], z = event.values[2];
            float magnitude = (float) Math.sqrt(x * x + y * y + z * z);
            accWindow[accIndex] = magnitude;
            accIndex = (accIndex + 1) % accWindow.length;
            if (accCount < accWindow.length) accCount++;
            if (accCount < 15) return;
            double mean = 0;
            for (int i = 0; i < accCount; i++) mean += accWindow[i];
            mean /= accCount;
            double variance = 0;
            for (int i = 0; i < accCount; i++) {
                double diff = accWindow[i] - mean;
                variance += diff * diff;
            }
            deviceStill = Math.sqrt(variance / accCount) < 0.35;
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    /** 硬件计步器：TYPE_STEP_COUNTER 返回开机累计步数，用本次会话首次读数作为基准。 */
    private final SensorEventListener stepListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            if (event.sensor.getType() != Sensor.TYPE_STEP_COUNTER) return;
            long total = (long) event.values[0];
            if (stepBase < 0) {
                stepBase = total;
                lastStepCounter = total;
                return;
            }
            long delta = total - lastStepCounter;
            lastStepCounter = total;
            if (delta <= 0 || delta > 200) return;
            steps += delta;
            if (workoutId > 0) {
                db.updateWorkoutSteps(workoutId, steps);
                updateNotification();
            }
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            lastProviderFixElapsed = SystemClock.elapsedRealtime();
            acceptLocation(location);
        }
        @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) {}
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) {}
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (workoutId <= 0 || stopping) return;
            long now = SystemClock.elapsedRealtime();
            if (!locationListening && isLocationEnabled(WorkoutService.this)) {
                startLocationUpdates();
            } else if (locationListening && isLocationEnabled(WorkoutService.this)
                    && now - lastProviderFixElapsed > 15000
                    && now - lastListenerRestartElapsed > 15000) {
                // 部分机型锁屏后会冻结定位回调；长时间没有任何定位结果时主动重挂监听，
                // 避免 GPS 已恢复但监听悄悄失效，整段运动没有轨迹。
                Log.d("QdTrack", "watchdog restart location listeners");
                stopLocationUpdates();
                startLocationUpdates();
            }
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
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorManager != null) {
            accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            stepCounter = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        }
    }

    private boolean hasStepPermission() {
        if (Build.VERSION.SDK_INT < 29) return true;
        return checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED;
    }

    private void startStepCounter() {
        if (stepRegistered || sensorManager == null || stepCounter == null || !hasStepPermission()) return;
        try {
            stepRegistered = sensorManager.registerListener(stepListener, stepCounter,
                    SensorManager.SENSOR_DELAY_NORMAL);
        } catch (RuntimeException ignored) {}
    }

    private void stopStepCounter() {
        if (stepRegistered && sensorManager != null) {
            try { sensorManager.unregisterListener(stepListener); } catch (RuntimeException ignored) {}
        }
        stepRegistered = false;
        stepBase = -1;
        lastStepCounter = -1;
    }

    private void startStillnessMonitor() {
        if (accRegistered || sensorManager == null || accelerometer == null) return;
        try {
            accRegistered = sensorManager.registerListener(accListener, accelerometer,
                    SensorManager.SENSOR_DELAY_UI);
        } catch (RuntimeException ignored) {}
    }

    private void stopStillnessMonitor() {
        if (accRegistered && sensorManager != null) {
            try { sensorManager.unregisterListener(accListener); } catch (RuntimeException ignored) {}
        }
        accRegistered = false;
        accCount = 0;
        accIndex = 0;
        deviceStill = false;
        lastAccElapsed = 0;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopWorkout();
            return START_NOT_STICKY;
        }
        restoreOrCreateWorkout(intent);
        startForegroundNotification();
        acquireWakeLock();
        startLocationUpdates();
        startStillnessMonitor();
        startStepCounter();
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
            steps = 0;
            stepsAtLastFix = 0;
            lastPoint = null;
            positionFilter = null;
            lastFilterElapsed = 0;
            rejectedFixes = 0;
            lastLoggedStill = false;
            db.prefs().edit()
                    .putLong(DbHelper.KEY_ACTIVE_ID, workoutId)
                    .putLong(DbHelper.KEY_ACTIVE_START, startedAt)
                    .putLong(DbHelper.KEY_ACTIVE_ELAPSED_START, SystemClock.elapsedRealtime())
                    .putInt(DbHelper.KEY_ACTIVE_BOOT_COUNT, currentBootCount(this))
                    .putString(DbHelper.KEY_ACTIVE_TYPE, type)
                    .apply();
        } else {
            type = existing.type;
            steps = existing.steps;
            if (startedAt <= 0 || startedAt > System.currentTimeMillis()) {
                startedAt = existing.startedAt;
            }
            resolveElapsedStart(db, this, startedAt);
        }
        stepsAtLastFix = steps;
        rejectedFixes = 0;
        lastLoggedStill = false;
        java.util.List<DbHelper.Point> points = HealthMath.cleanRoute(db.getPoints(workoutId));
        distance = HealthMath.routeDistance(points);
        activeSeconds = HealthMath.activeSeconds(points);
        if (!points.isEmpty()) {
            lastPoint = points.get(points.size() - 1);
            positionFilter = new PositionFilter(lastPoint.lat, lastPoint.lng);
            positionFilter.seed(lastPoint.lat, lastPoint.lng, lastPoint.accuracy);
        }
    }

    public static boolean isLocationEnabled(Context context) {
        LocationManager manager = (LocationManager) context.getSystemService(LOCATION_SERVICE);
        if (manager == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) return manager.isLocationEnabled();
        try {
            return android.provider.Settings.Secure.getInt(context.getContentResolver(),
                    android.provider.Settings.Secure.LOCATION_MODE,
                    android.provider.Settings.Secure.LOCATION_MODE_OFF)
                    != android.provider.Settings.Secure.LOCATION_MODE_OFF;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void startLocationUpdates() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            locationListening = false;
            return;
        }
        if (!isLocationEnabled(this)) {
            locationListening = false;
            return;
        }
        lastProviderFixElapsed = SystemClock.elapsedRealtime();
        lastListenerRestartElapsed = lastProviderFixElapsed;
        boolean requested = false;
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 3, listener, Looper.getMainLooper());
            requested = true;
        } catch (SecurityException | IllegalArgumentException ignored) {}
        try {
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 8, listener, Looper.getMainLooper());
            requested = true;
        } catch (SecurityException | IllegalArgumentException ignored) {}
        locationListening = requested;
    }

    private void stopLocationUpdates() {
        locationListening = false;
        try { locationManager.removeUpdates(listener); } catch (SecurityException ignored) {}
    }

    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm == null) return;
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QingDong:workout");
                wakeLock.setReferenceCounted(false);
            }
            if (!wakeLock.isHeld()) wakeLock.acquire();
        } catch (RuntimeException ignored) {}
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (RuntimeException ignored) {}
    }

    private void acceptLocation(Location location) {
        if (workoutId <= 0 || stopping || location.getAccuracy() <= 0 || location.getAccuracy() > 20) return;
        long nowElapsed = SystemClock.elapsedRealtime();
        double lat = location.getLatitude();
        double lng = location.getLongitude();
        double accuracy = location.getAccuracy();
        if (positionFilter == null) positionFilter = new PositionFilter(lat, lng);

        // 静止判定：加速度计数据必须是新鲜的（熄屏后传感器可能停止回调，不能让旧的
        // still=true 粘住把返程全部吞掉）；同时用计步/可信 GPS 速度作为“确实在走”的佐证。
        boolean accFresh = lastAccElapsed > 0 && nowElapsed - lastAccElapsed <= 2500;
        boolean sensorStill = accFresh && deviceStill;
        boolean movingBySteps = steps - stepsAtLastFix >= 2;
        // GPS 的 speed 必须连同 speedAccuracy 一起看：静止时多径也可能报出 1~2m/s 的假速度
        // （实测 sAcc 5.7m/s 时 speed=1.8 完全不可信），不可信时不能用来解除静止冻结。
        boolean speedReliable = location.hasSpeed() && location.hasSpeedAccuracy()
                && location.getSpeedAccuracyMetersPerSecond() <= 1.5f;
        boolean movingByGps = speedReliable && location.getSpeed() > 1.2f;
        boolean still = sensorStill && !movingBySteps && !movingByGps;
        if (still) {
            // 原地停留：冻结位置，不再跟随 GPS 漂移写入轨迹。
            positionFilter.freeze();
            lastFixElapsed = nowElapsed;
            stepsAtLastFix = steps;
            if (!lastLoggedStill) {
                Log.d("QdTrack", "freeze at " + String.format(java.util.Locale.US, "%.1f,%.1f", lat, lng));
                lastLoggedStill = true;
            }
            return;
        }
        if (sensorStill && (movingBySteps || movingByGps)) {
            Log.d("QdTrack", "unfreeze steps=" + (steps - stepsAtLastFix)
                    + " gpsSpeed=" + (speedReliable ? location.getSpeed() : -1));
        }
        lastLoggedStill = false;

        if (positionFilter == null) positionFilter = new PositionFilter(lat, lng);
        boolean accepted;
        double dt = lastFilterElapsed > 0 ? (nowElapsed - lastFilterElapsed) / 1000.0 : 3.0;
        accepted = positionFilter.update(lat, lng, accuracy, dt);
        lastFilterElapsed = nowElapsed;
        if (!accepted) {
            rejectedFixes++;
            // 连续多次无法匹配预测，说明跟踪已经发散（急转弯、信号突变），
            // 重新以当前定位为锚点，避免整段回程永久被门限拒绝。
            if (rejectedFixes < 3) {
                lastFixElapsed = nowElapsed;
                Log.d("QdTrack", "filter reject " + rejectedFixes);
                return;
            }
            positionFilter = new PositionFilter(lat, lng);
            positionFilter.seed(lat, lng, accuracy);
            rejectedFixes = 0;
            Log.d("QdTrack", "filter reseed after rejects");
        } else {
            rejectedFixes = 0;
        }
        lastFixElapsed = nowElapsed;
        stepsAtLastFix = steps;

        DbHelper.Point point = new DbHelper.Point();
        point.lat = positionFilter.latitude();
        point.lng = positionFilter.longitude();
        point.altitude = location.hasAltitude() ? location.getAltitude() : 0;
        point.accuracy = accuracy;
        point.speed = location.hasSpeed() ? location.getSpeed() : positionFilter.speedMetersPerSecond();
        point.time = System.currentTimeMillis();
        if (lastPoint != null) {
            double moved = HealthMath.segmentDistance(lastPoint.lat, lastPoint.lng, point.lat, point.lng);
            if (moved < 1.5) return;
            long dtSec = Math.max(0, (point.time - lastPoint.time) / 1000);
            distance += moved;
            activeSeconds += Math.min(dtSec, 30);
        }
        db.addPoint(workoutId, point.lat, point.lng, point.altitude, point.accuracy, point.speed, point.time);
        lastPoint = point;
        updateProgress(true);
    }

    /**
     * elapsedRealtime() 不受系统日期、自动校时和时区变化影响，避免计时突然跳数小时。
     * 重启后单调时钟归零，此时才用数据库中的开始时间推算一次基准并保存。
     */
    private static long resolveElapsedStart(DbHelper db, Context context, long startedAt) {
        long nowElapsed = SystemClock.elapsedRealtime();
        int bootCount = currentBootCount(context);
        long savedStart = db.prefs().getLong(DbHelper.KEY_ACTIVE_ELAPSED_START, 0);
        int savedBoot = db.prefs().getInt(DbHelper.KEY_ACTIVE_BOOT_COUNT, -1);
        if (savedStart > 0 && savedStart <= nowElapsed && savedBoot == bootCount) return savedStart;
        long wallElapsed = startedAt > 0
                ? Math.max(0, System.currentTimeMillis() - startedAt) : 0;
        long recoveredStart = nowElapsed - Math.min(nowElapsed, wallElapsed);
        db.prefs().edit()
                .putLong(DbHelper.KEY_ACTIVE_ELAPSED_START, recoveredStart)
                .putInt(DbHelper.KEY_ACTIVE_BOOT_COUNT, bootCount).apply();
        return recoveredStart;
    }

    private static int currentBootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    public static long elapsedMillis(Context context) {
        DbHelper db = new DbHelper(context);
        long startedAt = db.prefs().getLong(DbHelper.KEY_ACTIVE_START, 0);
        if (db.prefs().getLong(DbHelper.KEY_ACTIVE_ID, 0) <= 0 || startedAt <= 0) return 0;
        return Math.max(0, SystemClock.elapsedRealtime() - resolveElapsedStart(db, context, startedAt));
    }

    private long elapsedMillis() {
        return Math.max(0, SystemClock.elapsedRealtime() - resolveElapsedStart(db, this, startedAt));
    }

    private void updateProgress(boolean persist) {
        if (workoutId <= 0) return;
        long duration = elapsedMillis() / 1000;
        double weight = 65;
        DbHelper.Profile profile = db.getProfile();
        if (profile != null) weight = profile.weightKg;
        double kcal = HealthMath.calories(weight, type, activeSeconds);
        if (persist) db.updateWorkoutProgress(workoutId, duration, distance, kcal, steps);
    }

    private void stopWorkout() {
        if (stopping) return;
        stopping = true;
        handler.removeCallbacks(ticker);
        locationListening = false;
        stopStillnessMonitor();
        stopStepCounter();
        positionFilter = null;
        lastFilterElapsed = 0;
        releaseWakeLock();
        try { locationManager.removeUpdates(listener); } catch (SecurityException ignored) {}
        if (workoutId > 0) {
            long end = System.currentTimeMillis();
            long duration = elapsedMillis() / 1000;
            double weight = 65;
            DbHelper.Profile profile = db.getProfile();
            if (profile != null) weight = profile.weightKg;
            java.util.List<DbHelper.Point> points = db.getPoints(workoutId);
            distance = HealthMath.routeDistance(points);
            activeSeconds = HealthMath.activeSeconds(points);
            double kcal = HealthMath.calories(weight, type, activeSeconds);
            double avgSpeed = duration > 0 ? distance / duration : 0;
            db.finishWorkout(workoutId, end, duration, distance, kcal, avgSpeed, steps);
            db.prefs().edit().remove(DbHelper.KEY_ACTIVE_ID)
                    .remove(DbHelper.KEY_ACTIVE_START)
                    .remove(DbHelper.KEY_ACTIVE_ELAPSED_START)
                    .remove(DbHelper.KEY_ACTIVE_BOOT_COUNT)
                    .remove(DbHelper.KEY_ACTIVE_TYPE).apply();
            steps = 0;
            stepsAtLastFix = 0;
            lastPoint = null;
            positionFilter = null;
            lastFilterElapsed = 0;
            rejectedFixes = 0;
            lastLoggedStill = false;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        sendBroadcast(new Intent(ACTION_FINISHED).setPackage(getPackageName()));
    }

    private String statusText(long elapsed) {
        if (!isLocationEnabled(this)) return "定位已关闭 · 请开启系统定位";
        if (lastFixElapsed <= 0) {
            return elapsed < 12000 ? "正在搜索定位信号…" : HealthMath.duration(elapsed / 1000) + " · 等待 GPS 信号";
        }
        String base = HealthMath.duration(elapsed / 1000) + " · " + HealthMath.distance(distance);
        return steps > 0 ? base + " · " + steps + " 步" : base;
    }

    private Notification buildNotification() {
        long elapsed = workoutId > 0 ? elapsedMillis() : 0;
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
                .setContentText(workoutId > 0 ? statusText(elapsed) : "正在准备记录…")
                .setWhen(startedAt)
                .setShowWhen(true)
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
        stopStillnessMonitor();
        stopStepCounter();
        releaseWakeLock();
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

package com.qingdong.fit;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class DbHelper extends SQLiteOpenHelper {
    public static final String PREFS = "qingdong_prefs";
    public static final String KEY_ONBOARDED = "onboarded";
    public static final String KEY_ACTIVE_ID = "active_workout_id";
    public static final String KEY_ACTIVE_START = "active_workout_start";
    public static final String KEY_ACTIVE_TYPE = "active_workout_type";
    public static final String KEY_REMINDER = "reminder_enabled";
    public static final String KEY_REMINDER_HOUR = "reminder_hour";
    public static final String KEY_REMINDER_MINUTE = "reminder_minute";
    public static final String KEY_REMINDER_SECOND = "reminder_second";
    public static final String KEY_REMINDER_FULL_SCREEN = "reminder_full_screen";
    public static final String KEY_REMINDER_SOUND = "reminder_sound";
    public static final String KEY_REMINDER_VIBRATE = "reminder_vibrate";
    public static final String KEY_REMINDER_SOUND_NAME = "reminder_sound_name";
    public static final String KEY_REMINDER_CUSTOM_AUDIO_URI = "reminder_custom_audio_uri";
    public static final String KEY_REMINDER_CUSTOM_AUDIO_PATH = "reminder_custom_audio_path";
    public static final String KEY_REMINDER_CUSTOM_AUDIO_NAME = "reminder_custom_audio_name";
    public static final String KEY_REMINDER_BACKGROUND_PATH = "reminder_background_path";
    public static final String KEY_REMINDER_BACKGROUND_NAME = "reminder_background_name";
    public static final String KEY_REMINDER_NEXT_AT = "reminder_next_at";
    public static final String KEY_DAILY_GOAL = "daily_goal_minutes";
    public static final String KEY_ESTIMATES_V2 = "calorie_estimates_v2";

    private static final String DB_NAME = "qingdong.db";
    private static final int DB_VERSION = 2;
    private final Context context;

    public DbHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
        this.context = context.getApplicationContext();
    }

    public SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE profile (" +
                "id INTEGER PRIMARY KEY CHECK(id=1), height_cm REAL NOT NULL, weight_kg REAL NOT NULL, " +
                "age INTEGER NOT NULL, gender TEXT NOT NULL, initial_weight REAL NOT NULL, " +
                "initial_ldl REAL NOT NULL, initial_liver INTEGER NOT NULL, created_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE metrics (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, measured_at INTEGER NOT NULL, weight_kg REAL NOT NULL, " +
                "ldl REAL NOT NULL, liver_grade INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE workouts (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, " +
                "duration_sec INTEGER NOT NULL, distance_m REAL NOT NULL, calories REAL NOT NULL, " +
                "avg_speed REAL NOT NULL, type TEXT NOT NULL)");
        db.execSQL("CREATE TABLE points (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, workout_id INTEGER NOT NULL, lat REAL NOT NULL, " +
                "lng REAL NOT NULL, altitude REAL NOT NULL, accuracy REAL NOT NULL, speed REAL NOT NULL, " +
                "recorded_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX idx_points_workout ON points(workout_id)");
        db.execSQL("CREATE INDEX idx_workouts_start ON workouts(started_at)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2 && !hasColumn(db, "profile", "name")) {
            db.execSQL("ALTER TABLE profile ADD COLUMN name TEXT NOT NULL DEFAULT ''");
        }
    }

    private boolean hasColumn(SQLiteDatabase db, String table, String column) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        try {
            int nameIndex = c.getColumnIndex("name");
            while (c.moveToNext()) {
                if (column.equals(c.getString(nameIndex))) return true;
            }
            return false;
        } finally { c.close(); }
    }

    public boolean hasProfile() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id FROM profile WHERE id=1", null);
        try { return c.moveToFirst(); } finally { c.close(); }
    }

    public void saveInitialProfile(String name, double heightCm, double weightKg, int age, String gender,
                                   double ldl, int liverGrade) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("profile", null, null);
            db.delete("metrics", null, null);
            ContentValues p = new ContentValues();
            p.put("id", 1);
            p.put("name", name);
            p.put("height_cm", heightCm);
            p.put("weight_kg", weightKg);
            p.put("age", age);
            p.put("gender", gender);
            p.put("initial_weight", weightKg);
            p.put("initial_ldl", ldl);
            p.put("initial_liver", liverGrade);
            p.put("created_at", System.currentTimeMillis());
            db.insertOrThrow("profile", null, p);
            insertMetric(db, weightKg, ldl, liverGrade, System.currentTimeMillis());
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void insertMetric(SQLiteDatabase db, double weight, double ldl, int liver, long time) {
        ContentValues v = new ContentValues();
        v.put("measured_at", time);
        v.put("weight_kg", weight);
        v.put("ldl", ldl);
        v.put("liver_grade", liver);
        db.insertOrThrow("metrics", null, v);
    }

    public void updateMetrics(double weight, double ldl, int liver) {
        SQLiteDatabase db = getWritableDatabase();
        insertMetric(db, weight, ldl, liver, System.currentTimeMillis());
        ContentValues p = new ContentValues();
        p.put("weight_kg", weight);
        db.update("profile", p, "id=1", null);
    }

    public void updateProfile(String name, String gender) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("gender", gender);
        getWritableDatabase().update("profile", values, "id=1", null);
    }

    public void resetAllData() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("points", null, null);
            db.delete("workouts", null, null);
            db.delete("metrics", null, null);
            db.delete("profile", null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public Profile getProfile() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT * FROM profile WHERE id=1", null);
        try {
            if (!c.moveToFirst()) return null;
            Profile p = new Profile();
            p.name = c.getString(c.getColumnIndexOrThrow("name"));
            p.heightCm = c.getDouble(c.getColumnIndexOrThrow("height_cm"));
            p.weightKg = c.getDouble(c.getColumnIndexOrThrow("weight_kg"));
            p.age = c.getInt(c.getColumnIndexOrThrow("age"));
            p.gender = c.getString(c.getColumnIndexOrThrow("gender"));
            p.initialWeight = c.getDouble(c.getColumnIndexOrThrow("initial_weight"));
            p.initialLdl = c.getDouble(c.getColumnIndexOrThrow("initial_ldl"));
            p.initialLiver = c.getInt(c.getColumnIndexOrThrow("initial_liver"));
            p.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
            return p;
        } finally { c.close(); }
    }

    public Metric getLatestMetric() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT * FROM metrics ORDER BY measured_at DESC, id DESC LIMIT 1", null);
        try {
            if (!c.moveToFirst()) return null;
            Metric m = new Metric();
            m.time = c.getLong(c.getColumnIndexOrThrow("measured_at"));
            m.weight = c.getDouble(c.getColumnIndexOrThrow("weight_kg"));
            m.ldl = c.getDouble(c.getColumnIndexOrThrow("ldl"));
            m.liver = c.getInt(c.getColumnIndexOrThrow("liver_grade"));
            return m;
        } finally { c.close(); }
    }

    public long createWorkout(long startedAt, String type) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("started_at", startedAt);
        v.put("ended_at", 0);
        v.put("duration_sec", 0);
        v.put("distance_m", 0);
        v.put("calories", 0);
        v.put("avg_speed", 0);
        v.put("type", type);
        return db.insertOrThrow("workouts", null, v);
    }

    public void addPoint(long workoutId, double lat, double lng, double altitude,
                         double accuracy, double speed, long time) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("workout_id", workoutId);
        v.put("lat", lat);
        v.put("lng", lng);
        v.put("altitude", altitude);
        v.put("accuracy", accuracy);
        v.put("speed", speed);
        v.put("recorded_at", time);
        db.insertOrThrow("points", null, v);
    }

    public void updateWorkoutProgress(long id, long durationSec, double distance, double calories) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("duration_sec", durationSec);
        v.put("distance_m", distance);
        v.put("calories", calories);
        db.update("workouts", v, "id=? AND ended_at=0", new String[]{String.valueOf(id)});
    }

    public void finishWorkout(long id, long endedAt, long durationSec, double distance,
                              double calories, double avgSpeed) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("ended_at", endedAt);
        v.put("duration_sec", durationSec);
        v.put("distance_m", distance);
        v.put("calories", calories);
        v.put("avg_speed", avgSpeed);
        db.update("workouts", v, "id=?", new String[]{String.valueOf(id)});
    }

    public Workout getWorkout(long id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT * FROM workouts WHERE id=?", new String[]{String.valueOf(id)});
        try {
            if (!c.moveToFirst()) return null;
            return readWorkout(c);
        } finally { c.close(); }
    }

    public double getDistance(long workoutId) {
        return HealthMath.routeDistance(getPoints(workoutId));
    }

    public List<Point> getPoints(long workoutId) {
        List<Point> result = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT * FROM points WHERE workout_id=? ORDER BY recorded_at,id",
                new String[]{String.valueOf(workoutId)});
        try {
            while (c.moveToNext()) {
                Point p = new Point();
                p.lat = c.getDouble(c.getColumnIndexOrThrow("lat"));
                p.lng = c.getDouble(c.getColumnIndexOrThrow("lng"));
                p.altitude = c.getDouble(c.getColumnIndexOrThrow("altitude"));
                p.accuracy = c.getDouble(c.getColumnIndexOrThrow("accuracy"));
                p.speed = c.getDouble(c.getColumnIndexOrThrow("speed"));
                p.time = c.getLong(c.getColumnIndexOrThrow("recorded_at"));
                result.add(p);
            }
        } finally { c.close(); }
        return result;
    }

    public List<Workout> getWorkouts(int limit) {
        List<Workout> result = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT * FROM workouts WHERE ended_at>0 ORDER BY started_at DESC LIMIT ?",
                new String[]{String.valueOf(limit)});
        try {
            while (c.moveToNext()) result.add(readWorkout(c));
        } finally { c.close(); }
        return result;
    }

    private Workout readWorkout(Cursor c) {
        Workout w = new Workout();
        w.id = c.getLong(c.getColumnIndexOrThrow("id"));
        w.startedAt = c.getLong(c.getColumnIndexOrThrow("started_at"));
        w.endedAt = c.getLong(c.getColumnIndexOrThrow("ended_at"));
        w.durationSec = c.getLong(c.getColumnIndexOrThrow("duration_sec"));
        w.distanceM = c.getDouble(c.getColumnIndexOrThrow("distance_m"));
        w.calories = c.getDouble(c.getColumnIndexOrThrow("calories"));
        w.avgSpeed = c.getDouble(c.getColumnIndexOrThrow("avg_speed"));
        w.type = c.getString(c.getColumnIndexOrThrow("type"));
        return w;
    }

    public long[] getTodayStats() {
        long now = System.currentTimeMillis();
        long start = startOfDay(now);
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COALESCE(SUM(duration_sec),0), COALESCE(SUM(calories),0), " +
                        "COALESCE(SUM(distance_m),0) FROM workouts WHERE ended_at>0 AND started_at>=? AND started_at<?",
                new String[]{String.valueOf(start), String.valueOf(now)});
        try {
            c.moveToFirst();
            return new long[]{c.getLong(0), Math.round(c.getDouble(1)), Math.round(c.getDouble(2))};
        } finally { c.close(); }
    }

    public long[] getWeeklyMinutes() {
        long[] result = new long[7];
        long today = startOfDay(System.currentTimeMillis());
        SQLiteDatabase db = getReadableDatabase();
        for (int i = 6; i >= 0; i--) {
            long start = today - i * 86400000L;
            Cursor c = db.rawQuery("SELECT COALESCE(SUM(duration_sec),0) FROM workouts " +
                            "WHERE ended_at>0 AND started_at>=? AND started_at<?",
                    new String[]{String.valueOf(start), String.valueOf(start + 86400000L)});
            try {
                c.moveToFirst();
                result[6 - i] = c.getLong(0) / 60;
            } finally { c.close(); }
        }
        return result;
    }

    public static long startOfDay(long time) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(time);
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    public void recalculateEstimatesIfNeeded() {
        if (prefs().getBoolean(KEY_ESTIMATES_V2, false)) return;
        Profile profile = getProfile();
        if (profile == null) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Workout workout : getWorkouts(10000)) {
                List<Point> points = getPoints(workout.id);
                double distance = HealthMath.routeDistance(points);
                long activeSec = HealthMath.activeSeconds(points);
                double kcal = HealthMath.calories(profile.weightKg, workout.type, activeSec);
                double avgSpeed = workout.durationSec > 0 ? distance / workout.durationSec : 0;
                ContentValues values = new ContentValues();
                values.put("distance_m", distance);
                values.put("calories", kcal);
                values.put("avg_speed", avgSpeed);
                db.update("workouts", values, "id=?", new String[]{String.valueOf(workout.id)});
            }
            prefs().edit().putBoolean(KEY_ESTIMATES_V2, true).apply();
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public String exportJson() throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "QingDongFit");
        root.put("version", 1);
        root.put("exportedAt", System.currentTimeMillis());
        SharedPreferences sp = prefs();
        JSONObject settings = new JSONObject();
        settings.put("reminderEnabled", sp.getBoolean(KEY_REMINDER, true));
        settings.put("reminderHour", sp.getInt(KEY_REMINDER_HOUR, 19));
        settings.put("reminderMinute", sp.getInt(KEY_REMINDER_MINUTE, 30));
        settings.put("reminderSecond", sp.getInt(KEY_REMINDER_SECOND, 0));
        settings.put("reminderFullScreen", sp.getBoolean(KEY_REMINDER_FULL_SCREEN, true));
        settings.put("reminderSound", sp.getBoolean(KEY_REMINDER_SOUND, true));
        settings.put("reminderVibrate", sp.getBoolean(KEY_REMINDER_VIBRATE, true));
        settings.put("reminderSoundName", sp.getString(KEY_REMINDER_SOUND_NAME, ReminderSounds.GENTLE));
        settings.put("dailyGoalMinutes", sp.getInt(KEY_DAILY_GOAL, 30));
        root.put("settings", settings);

        SQLiteDatabase db = getReadableDatabase();
        Profile p = getProfile();
        if (p != null) {
            JSONObject profile = new JSONObject();
            profile.put("name", p.name);
            profile.put("heightCm", p.heightCm);
            profile.put("weightKg", p.weightKg);
            profile.put("age", p.age);
            profile.put("gender", p.gender);
            profile.put("initialWeight", p.initialWeight);
            profile.put("initialLdl", p.initialLdl);
            profile.put("initialLiver", p.initialLiver);
            profile.put("createdAt", p.createdAt);
            root.put("profile", profile);
        }

        JSONArray metrics = new JSONArray();
        Cursor mc = db.rawQuery("SELECT * FROM metrics ORDER BY id", null);
        try {
            while (mc.moveToNext()) {
                JSONObject m = new JSONObject();
                m.put("measuredAt", mc.getLong(mc.getColumnIndexOrThrow("measured_at")));
                m.put("weightKg", mc.getDouble(mc.getColumnIndexOrThrow("weight_kg")));
                m.put("ldl", mc.getDouble(mc.getColumnIndexOrThrow("ldl")));
                m.put("liverGrade", mc.getInt(mc.getColumnIndexOrThrow("liver_grade")));
                metrics.put(m);
            }
        } finally { mc.close(); }
        root.put("metrics", metrics);

        JSONArray workouts = new JSONArray();
        Cursor wc = db.rawQuery("SELECT * FROM workouts ORDER BY id", null);
        try {
            while (wc.moveToNext()) {
                long id = wc.getLong(wc.getColumnIndexOrThrow("id"));
                JSONObject w = new JSONObject();
                w.put("id", id);
                w.put("startedAt", wc.getLong(wc.getColumnIndexOrThrow("started_at")));
                w.put("endedAt", wc.getLong(wc.getColumnIndexOrThrow("ended_at")));
                w.put("durationSec", wc.getLong(wc.getColumnIndexOrThrow("duration_sec")));
                w.put("distanceM", wc.getDouble(wc.getColumnIndexOrThrow("distance_m")));
                w.put("calories", wc.getDouble(wc.getColumnIndexOrThrow("calories")));
                w.put("avgSpeed", wc.getDouble(wc.getColumnIndexOrThrow("avg_speed")));
                w.put("type", wc.getString(wc.getColumnIndexOrThrow("type")));
                JSONArray points = new JSONArray();
                for (Point point : getPoints(id)) {
                    JSONObject jp = new JSONObject();
                    jp.put("lat", point.lat);
                    jp.put("lng", point.lng);
                    jp.put("altitude", point.altitude);
                    jp.put("accuracy", point.accuracy);
                    jp.put("speed", point.speed);
                    jp.put("recordedAt", point.time);
                    points.put(jp);
                }
                w.put("points", points);
                workouts.put(w);
            }
        } finally { wc.close(); }
        root.put("workouts", workouts);
        return root.toString(2);
    }

    public void importJson(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        if (!"QingDongFit".equals(root.optString("app"))) {
            throw new Exception("不是轻动导出的备份文件");
        }
        JSONObject profile = root.optJSONObject("profile");
        JSONArray metrics = root.optJSONArray("metrics");
        JSONArray workouts = root.optJSONArray("workouts");
        if (profile == null || metrics == null || workouts == null) {
            throw new Exception("备份文件内容不完整");
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("points", null, null);
            db.delete("workouts", null, null);
            db.delete("metrics", null, null);
            db.delete("profile", null, null);

            ContentValues p = new ContentValues();
            p.put("id", 1);
            p.put("name", profile.optString("name", "用户"));
            p.put("height_cm", profile.getDouble("heightCm"));
            p.put("weight_kg", profile.getDouble("weightKg"));
            p.put("age", profile.getInt("age"));
            p.put("gender", profile.getString("gender"));
            p.put("initial_weight", profile.getDouble("initialWeight"));
            p.put("initial_ldl", profile.getDouble("initialLdl"));
            p.put("initial_liver", profile.getInt("initialLiver"));
            p.put("created_at", profile.optLong("createdAt", System.currentTimeMillis()));
            db.insertOrThrow("profile", null, p);

            for (int i = 0; i < metrics.length(); i++) {
                JSONObject m = metrics.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("measured_at", m.getLong("measuredAt"));
                v.put("weight_kg", m.getDouble("weightKg"));
                v.put("ldl", m.getDouble("ldl"));
                v.put("liver_grade", m.getInt("liverGrade"));
                db.insertOrThrow("metrics", null, v);
            }

            for (int i = 0; i < workouts.length(); i++) {
                JSONObject w = workouts.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("started_at", w.getLong("startedAt"));
                v.put("ended_at", w.getLong("endedAt"));
                v.put("duration_sec", w.getLong("durationSec"));
                v.put("distance_m", w.getDouble("distanceM"));
                v.put("calories", w.getDouble("calories"));
                v.put("avg_speed", w.getDouble("avgSpeed"));
                v.put("type", w.getString("type"));
                long id = db.insertOrThrow("workouts", null, v);
                JSONArray points = w.optJSONArray("points");
                if (points != null) {
                    for (int j = 0; j < points.length(); j++) {
                        JSONObject jp = points.getJSONObject(j);
                        ContentValues pv = new ContentValues();
                        pv.put("workout_id", id);
                        pv.put("lat", jp.getDouble("lat"));
                        pv.put("lng", jp.getDouble("lng"));
                        pv.put("altitude", jp.optDouble("altitude", 0));
                        pv.put("accuracy", jp.optDouble("accuracy", 0));
                        pv.put("speed", jp.optDouble("speed", 0));
                        pv.put("recorded_at", jp.getLong("recordedAt"));
                        db.insertOrThrow("points", null, pv);
                    }
                }
            }

            JSONObject settings = root.optJSONObject("settings");
            if (settings != null) {
                spEdit()
                        .putBoolean(KEY_REMINDER, settings.optBoolean("reminderEnabled", true))
                        .putInt(KEY_REMINDER_HOUR, settings.optInt("reminderHour", 19))
                        .putInt(KEY_REMINDER_MINUTE, settings.optInt("reminderMinute", 30))
                        .putInt(KEY_REMINDER_SECOND, settings.optInt("reminderSecond", 0))
                        .putBoolean(KEY_REMINDER_FULL_SCREEN, settings.optBoolean("reminderFullScreen", true))
                        .putBoolean(KEY_REMINDER_SOUND, settings.optBoolean("reminderSound", true))
                        .putBoolean(KEY_REMINDER_VIBRATE, settings.optBoolean("reminderVibrate", true))
                        .putString(KEY_REMINDER_SOUND_NAME, settings.optString("reminderSoundName", ReminderSounds.GENTLE))
                        .putInt(KEY_DAILY_GOAL, settings.optInt("dailyGoalMinutes", 30))
                        .apply();
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private SharedPreferences.Editor spEdit() {
        return prefs().edit();
    }

    public static final class Profile {
        public double heightCm, weightKg, initialWeight, initialLdl;
        public int age, initialLiver;
        public String name, gender;
        public long createdAt;
    }

    public static final class Metric {
        public double weight, ldl;
        public int liver;
        public long time;
    }

    public static final class Workout {
        public long id, startedAt, endedAt, durationSec;
        public double distanceM, calories, avgSpeed;
        public String type;
    }

    public static final class Point {
        public double lat, lng, altitude, accuracy, speed;
        public long time;
    }
}

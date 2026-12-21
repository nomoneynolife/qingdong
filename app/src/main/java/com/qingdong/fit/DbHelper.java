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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class DbHelper extends SQLiteOpenHelper {
    public static final String PREFS = "qingdong_prefs";
    public static final String KEY_ONBOARDED = "onboarded";
    public static final String KEY_MAP_PRIVACY_AGREED = "map_privacy_agreed";
    public static final String KEY_ACTIVE_ID = "active_workout_id";
    public static final String KEY_ACTIVE_START = "active_workout_start";
    public static final String KEY_ACTIVE_ELAPSED_START = "active_workout_elapsed_start";
    public static final String KEY_ACTIVE_BOOT_COUNT = "active_workout_boot_count";
    public static final String KEY_ACTIVE_TYPE = "active_workout_type";
    public static final String KEY_REMINDER = "reminder_enabled";
    public static final String KEY_REMINDER_HOUR = "reminder_hour";
    public static final String KEY_REMINDER_MINUTE = "reminder_minute";
    public static final String KEY_REMINDER_SECOND = "reminder_second";
    public static final String KEY_REMINDER_TIMES = "reminder_times";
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
    /** 指标趋势页被取消勾选（隐藏）的指标名集合。 */
    public static final String KEY_HIDDEN_TREND_FIELDS = "hidden_trend_fields";
    public static final String KEY_DAILY_GOAL = "daily_goal_minutes";
    public static final String KEY_ESTIMATES_V2 = "calorie_estimates_v2";

    private static final String DB_NAME = "qingdong.db";
    private static final int DB_VERSION = 5;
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
                "id INTEGER PRIMARY KEY CHECK(id=1), name TEXT NOT NULL DEFAULT '', " +
                "height_cm REAL NOT NULL, weight_kg REAL NOT NULL, " +
                "age INTEGER NOT NULL, gender TEXT NOT NULL, initial_weight REAL NOT NULL, " +
                "initial_ldl REAL NOT NULL, initial_liver INTEGER NOT NULL, created_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE metrics (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, measured_at INTEGER NOT NULL, weight_kg REAL NOT NULL, " +
                "ldl REAL NOT NULL, liver_grade INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE workouts (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL, " +
                "duration_sec INTEGER NOT NULL, distance_m REAL NOT NULL, calories REAL NOT NULL, " +
                "avg_speed REAL NOT NULL, type TEXT NOT NULL, steps INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE points (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, workout_id INTEGER NOT NULL, lat REAL NOT NULL, " +
                "lng REAL NOT NULL, altitude REAL NOT NULL, accuracy REAL NOT NULL, speed REAL NOT NULL, " +
                "recorded_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX idx_points_workout ON points(workout_id)");
        db.execSQL("CREATE INDEX idx_workouts_start ON workouts(started_at)");
        createMetricTables(db);
    }

    private void createMetricTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS metric_fields (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, " +
                "unit TEXT NOT NULL DEFAULT '', kind TEXT NOT NULL DEFAULT 'number', " +
                "sort_order INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS metric_records (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, recorded_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS metric_values (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, record_id INTEGER NOT NULL, " +
                "field_id INTEGER NOT NULL, value REAL NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_metric_values_record ON metric_values(record_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_metric_values_field ON metric_values(field_id)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2 && !hasColumn(db, "profile", "name")) {
            db.execSQL("ALTER TABLE profile ADD COLUMN name TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 3 && !hasColumn(db, "workouts", "steps")) {
            db.execSQL("ALTER TABLE workouts ADD COLUMN steps INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 4) {
            createMetricTables(db);
            migrateLegacyMetrics(db);
        }
        // DB v4 及以前 onCreate 漏建 profile.name，导致全新安装建档时崩溃；此处兜底补列。
        if (oldVersion < 5 && !hasColumn(db, "profile", "name")) {
            db.execSQL("ALTER TABLE profile ADD COLUMN name TEXT NOT NULL DEFAULT ''");
        }
    }

    /** 旧版固定三项指标（体重/LDL/脂肪肝）迁移到动态指标表，保留所有历史复测记录。 */
    private void migrateLegacyMetrics(SQLiteDatabase db) {
        long weightField = insertFieldForMigration(db, "体重", "kg", "number", 0);
        long ldlField = insertFieldForMigration(db, "低密度脂蛋白 LDL", "mmol/L", "number", 1);
        long liverField = insertFieldForMigration(db, "脂肪肝", "", MetricCatalog.KIND_GRADE, 2);
        int migrated = 0;
        Cursor c = db.rawQuery("SELECT measured_at, weight_kg, ldl, liver_grade FROM metrics ORDER BY measured_at ASC, id ASC", null);
        try {
            while (c.moveToNext()) {
                long time = c.getLong(0);
                long recordId = db.insertOrThrow("metric_records", null, recordTime(time));
                insertMetricValue(db, recordId, weightField, c.getDouble(1));
                insertMetricValue(db, recordId, ldlField, c.getDouble(2));
                insertMetricValue(db, recordId, liverField, c.getInt(3));
                migrated++;
            }
        } finally { c.close(); }
        if (migrated == 0) {
            Cursor pc = db.rawQuery("SELECT initial_weight, initial_ldl, initial_liver, created_at FROM profile WHERE id=1", null);
            try {
                if (pc.moveToFirst()) {
                    long recordId = db.insertOrThrow("metric_records", null, recordTime(pc.getLong(3)));
                    insertMetricValue(db, recordId, weightField, pc.getDouble(0));
                    insertMetricValue(db, recordId, ldlField, pc.getDouble(1));
                    insertMetricValue(db, recordId, liverField, pc.getInt(2));
                }
            } finally { pc.close(); }
        }
    }

    private ContentValues recordTime(long time) {
        ContentValues v = new ContentValues();
        v.put("recorded_at", time);
        return v;
    }

    private long insertFieldForMigration(SQLiteDatabase db, String name, String unit, String kind, int order) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("unit", unit);
        v.put("kind", kind);
        v.put("sort_order", order);
        return db.insertOrThrow("metric_fields", null, v);
    }

    private void insertMetricValue(SQLiteDatabase db, long recordId, long fieldId, double value) {
        ContentValues v = new ContentValues();
        v.put("record_id", recordId);
        v.put("field_id", fieldId);
        v.put("value", value);
        db.insertOrThrow("metric_values", null, v);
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

    /* ---------- 动态健康指标（用户自选参数） ---------- */

    public List<MetricField> getMetricFields() {
        List<MetricField> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, unit, kind, sort_order FROM metric_fields ORDER BY sort_order ASC, id ASC", null);
        try {
            while (c.moveToNext()) {
                MetricField f = new MetricField();
                f.id = c.getLong(0);
                f.name = c.getString(1);
                f.unit = c.getString(2);
                f.kind = c.getString(3);
                f.sortOrder = c.getInt(4);
                list.add(f);
            }
        } finally { c.close(); }
        return list;
    }

    public long ensureMetricField(String name, String unit, String kind) {
        return ensureField(getWritableDatabase(), name, unit, kind);
    }

    private long ensureField(SQLiteDatabase db, String name, String unit, String kind) {
        Cursor c = db.rawQuery("SELECT id FROM metric_fields WHERE name=?", new String[]{name});
        try {
            if (c.moveToFirst()) return c.getLong(0);
        } finally { c.close(); }
        int order = 0;
        Cursor oc = db.rawQuery("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM metric_fields", null);
        try {
            if (oc.moveToFirst()) order = oc.getInt(0);
        } finally { oc.close(); }
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("unit", unit == null ? "" : unit);
        v.put("kind", kind == null ? "number" : kind);
        v.put("sort_order", order);
        return db.insertOrThrow("metric_fields", null, v);
    }

    public List<MetricRecord> getMetricRecords() {
        List<MetricRecord> list = new ArrayList<>();
        Map<Long, MetricRecord> map = new LinkedHashMap<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id, recorded_at FROM metric_records ORDER BY recorded_at ASC, id ASC", null);
        try {
            while (c.moveToNext()) {
                MetricRecord r = new MetricRecord();
                r.id = c.getLong(0);
                r.time = c.getLong(1);
                list.add(r);
                map.put(r.id, r);
            }
        } finally { c.close(); }
        if (!list.isEmpty()) {
            Cursor vc = db.rawQuery("SELECT record_id, field_id, value FROM metric_values ORDER BY record_id ASC, id ASC", null);
            try {
                while (vc.moveToNext()) {
                    MetricRecord r = map.get(vc.getLong(0));
                    if (r != null) r.values.put(vc.getLong(1), vc.getDouble(2));
                }
            } finally { vc.close(); }
        }
        return list;
    }

    /** 建档：只保存姓名、性别和用户自选的指标，不再强制体重/LDL/脂肪肝。 */
    public void saveInitialProfile(String name, String gender, List<FieldValue> entries) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("profile", null, null);
            db.delete("metrics", null, null);
            db.delete("metric_values", null, null);
            db.delete("metric_records", null, null);
            db.delete("metric_fields", null, null);
            double height = 0, weight = 0, ldl = 0, liver = 0;
            int age = 0;
            for (FieldValue e : entries) {
                if ("体重".equals(e.name)) weight = e.value;
                else if ("身高".equals(e.name)) height = e.value;
                else if ("年龄".equals(e.name)) age = (int) Math.round(e.value);
                else if ("低密度脂蛋白 LDL".equals(e.name)) ldl = e.value;
                else if ("脂肪肝".equals(e.name)) liver = e.value;
            }
            long now = System.currentTimeMillis();
            ContentValues p = new ContentValues();
            p.put("id", 1);
            p.put("name", name);
            p.put("height_cm", height);
            p.put("weight_kg", weight > 0 ? weight : 60.0);
            p.put("age", age);
            p.put("gender", gender);
            p.put("initial_weight", weight);
            p.put("initial_ldl", ldl);
            p.put("initial_liver", (int) Math.round(liver));
            p.put("created_at", now);
            db.insertOrThrow("profile", null, p);
            long recordId = db.insertOrThrow("metric_records", null, recordTime(now));
            for (FieldValue e : entries) {
                long fieldId = ensureField(db, e.name, e.unit, e.kind);
                insertMetricValue(db, recordId, fieldId, e.value);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** 新增一次复测记录：保存本次填写的用户自选指标，并同步档案里的身高/体重/年龄。 */
    public void saveMetricRecord(List<FieldValue> entries) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long now = System.currentTimeMillis();
            long recordId = db.insertOrThrow("metric_records", null, recordTime(now));
            Double weight = null, height = null, age = null;
            for (FieldValue e : entries) {
                long fieldId = ensureField(db, e.name, e.unit, e.kind);
                insertMetricValue(db, recordId, fieldId, e.value);
                if ("体重".equals(e.name)) weight = e.value;
                else if ("身高".equals(e.name)) height = e.value;
                else if ("年龄".equals(e.name)) age = e.value;
            }
            if (weight != null || height != null || age != null) {
                ContentValues p = new ContentValues();
                if (weight != null) p.put("weight_kg", weight);
                if (height != null) p.put("height_cm", height);
                if (age != null) p.put("age", (int) Math.round(age));
                db.update("profile", p, "id=1", null);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void resetAllData() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("points", null, null);
            db.delete("workouts", null, null);
            db.delete("metrics", null, null);
            db.delete("metric_values", null, null);
            db.delete("metric_records", null, null);
            db.delete("metric_fields", null, null);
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

    public List<Metric> getMetrics() {
        List<Metric> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM metrics ORDER BY measured_at ASC, id ASC", null);
        try {
            while (c.moveToNext()) {
                Metric m = new Metric();
                m.time = c.getLong(c.getColumnIndexOrThrow("measured_at"));
                m.weight = c.getDouble(c.getColumnIndexOrThrow("weight_kg"));
                m.ldl = c.getDouble(c.getColumnIndexOrThrow("ldl"));
                m.liver = c.getInt(c.getColumnIndexOrThrow("liver_grade"));
                list.add(m);
            }
        } finally { c.close(); }
        return list;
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
        v.put("steps", 0);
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

    public void updateWorkoutProgress(long id, long durationSec, double distance, double calories, long steps) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("duration_sec", durationSec);
        v.put("distance_m", distance);
        v.put("calories", calories);
        v.put("steps", steps);
        db.update("workouts", v, "id=? AND ended_at=0", new String[]{String.valueOf(id)});
    }

    public void updateWorkoutSteps(long id, long steps) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("steps", steps);
        db.update("workouts", v, "id=? AND ended_at=0", new String[]{String.valueOf(id)});
    }

    public void finishWorkout(long id, long endedAt, long durationSec, double distance,
                              double calories, double avgSpeed, long steps) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("ended_at", endedAt);
        v.put("duration_sec", durationSec);
        v.put("distance_m", distance);
        v.put("calories", calories);
        v.put("avg_speed", avgSpeed);
        v.put("steps", steps);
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

    public boolean deleteWorkout(long workoutId) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("points", "workout_id=?", new String[]{String.valueOf(workoutId)});
            int deleted = db.delete("workouts", "id=?", new String[]{String.valueOf(workoutId)});
            db.setTransactionSuccessful();
            return deleted > 0;
        } finally {
            db.endTransaction();
        }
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
        w.steps = c.getColumnIndex("steps") >= 0 ? c.getLong(c.getColumnIndexOrThrow("steps")) : 0;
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
        root.put("version", 2);
        root.put("exportedAt", System.currentTimeMillis());
        SharedPreferences sp = prefs();
        JSONObject settings = new JSONObject();
        settings.put("reminderEnabled", sp.getBoolean(KEY_REMINDER, true));
        settings.put("reminderHour", sp.getInt(KEY_REMINDER_HOUR, 19));
        settings.put("reminderMinute", sp.getInt(KEY_REMINDER_MINUTE, 30));
        settings.put("reminderSecond", sp.getInt(KEY_REMINDER_SECOND, 0));
        JSONArray reminderTimes = new JSONArray();
        for (String t : ReminderScheduler.getTimes(sp)) reminderTimes.put(t);
        settings.put("reminderTimes", reminderTimes);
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

        JSONArray fields = new JSONArray();
        Cursor fc = db.rawQuery("SELECT id, name, unit, kind, sort_order FROM metric_fields ORDER BY sort_order, id", null);
        try {
            while (fc.moveToNext()) {
                JSONObject f = new JSONObject();
                f.put("id", fc.getLong(0));
                f.put("name", fc.getString(1));
                f.put("unit", fc.getString(2));
                f.put("kind", fc.getString(3));
                f.put("sortOrder", fc.getInt(4));
                fields.put(f);
            }
        } finally { fc.close(); }
        root.put("metricFields", fields);

        JSONArray records = new JSONArray();
        Cursor rc = db.rawQuery("SELECT id, recorded_at FROM metric_records ORDER BY recorded_at, id", null);
        try {
            while (rc.moveToNext()) {
                long recordId = rc.getLong(0);
                JSONObject r = new JSONObject();
                r.put("recordedAt", rc.getLong(1));
                JSONArray vals = new JSONArray();
                Cursor vc = db.rawQuery("SELECT field_id, value FROM metric_values WHERE record_id=? ORDER BY id",
                        new String[]{String.valueOf(recordId)});
                try {
                    while (vc.moveToNext()) {
                        JSONObject jv = new JSONObject();
                        jv.put("fieldId", vc.getLong(0));
                        jv.put("value", vc.getDouble(1));
                        vals.put(jv);
                    }
                } finally { vc.close(); }
                r.put("values", vals);
                records.put(r);
            }
        } finally { rc.close(); }
        root.put("metricRecords", records);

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
                w.put("steps", wc.getColumnIndex("steps") >= 0
                        ? wc.getLong(wc.getColumnIndexOrThrow("steps")) : 0);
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
        JSONArray metricFields = root.optJSONArray("metricFields");
        JSONArray metricRecords = root.optJSONArray("metricRecords");
        JSONArray workouts = root.optJSONArray("workouts");
        if (profile == null || workouts == null || (metricRecords == null && metrics == null)) {
            throw new Exception("备份文件内容不完整");
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("points", null, null);
            db.delete("workouts", null, null);
            db.delete("metrics", null, null);
            db.delete("metric_values", null, null);
            db.delete("metric_records", null, null);
            db.delete("metric_fields", null, null);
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

            if (metrics != null) {
                for (int i = 0; i < metrics.length(); i++) {
                    JSONObject m = metrics.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("measured_at", m.getLong("measuredAt"));
                    v.put("weight_kg", m.getDouble("weightKg"));
                    v.put("ldl", m.getDouble("ldl"));
                    v.put("liver_grade", m.getInt("liverGrade"));
                    db.insertOrThrow("metrics", null, v);
                }
            }

            if (metricFields != null && metricRecords != null) {
                for (int i = 0; i < metricFields.length(); i++) {
                    JSONObject f = metricFields.getJSONObject(i);
                    ContentValues fv = new ContentValues();
                    fv.put("id", f.getLong("id"));
                    fv.put("name", f.getString("name"));
                    fv.put("unit", f.optString("unit", ""));
                    fv.put("kind", f.optString("kind", "number"));
                    fv.put("sort_order", f.optInt("sortOrder", i));
                    db.insertOrThrow("metric_fields", null, fv);
                }
                for (int i = 0; i < metricRecords.length(); i++) {
                    JSONObject r = metricRecords.getJSONObject(i);
                    ContentValues rv = new ContentValues();
                    rv.put("recorded_at", r.getLong("recordedAt"));
                    long recordId = db.insertOrThrow("metric_records", null, rv);
                    JSONArray vals = r.optJSONArray("values");
                    if (vals != null) {
                        for (int j = 0; j < vals.length(); j++) {
                            JSONObject jv = vals.getJSONObject(j);
                            ContentValues vv = new ContentValues();
                            vv.put("record_id", recordId);
                            vv.put("field_id", jv.getLong("fieldId"));
                            vv.put("value", jv.getDouble("value"));
                            db.insertOrThrow("metric_values", null, vv);
                        }
                    }
                }
            } else if (metrics != null) {
                // 兼容旧备份：把固定三项指标转换成动态指标字段与记录
                long weightField = ensureField(db, "体重", "kg", "number");
                long ldlField = ensureField(db, "低密度脂蛋白 LDL", "mmol/L", "number");
                long liverField = ensureField(db, "脂肪肝", "", MetricCatalog.KIND_GRADE);
                for (int i = 0; i < metrics.length(); i++) {
                    JSONObject m = metrics.getJSONObject(i);
                    ContentValues rv = new ContentValues();
                    rv.put("recorded_at", m.getLong("measuredAt"));
                    long recordId = db.insertOrThrow("metric_records", null, rv);
                    insertMetricValue(db, recordId, weightField, m.getDouble("weightKg"));
                    insertMetricValue(db, recordId, ldlField, m.getDouble("ldl"));
                    insertMetricValue(db, recordId, liverField, m.getInt("liverGrade"));
                }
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
                v.put("steps", w.optLong("steps", 0));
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
                int hour = settings.optInt("reminderHour", 19);
                int minute = settings.optInt("reminderMinute", 30);
                int second = settings.optInt("reminderSecond", 0);
                spEdit()
                        .putBoolean(KEY_REMINDER, settings.optBoolean("reminderEnabled", true))
                        .putInt(KEY_REMINDER_HOUR, hour)
                        .putInt(KEY_REMINDER_MINUTE, minute)
                        .putInt(KEY_REMINDER_SECOND, second)
                        .putBoolean(KEY_REMINDER_FULL_SCREEN, settings.optBoolean("reminderFullScreen", true))
                        .putBoolean(KEY_REMINDER_SOUND, settings.optBoolean("reminderSound", true))
                        .putBoolean(KEY_REMINDER_VIBRATE, settings.optBoolean("reminderVibrate", true))
                        .putString(KEY_REMINDER_SOUND_NAME, settings.optString("reminderSoundName", ReminderSounds.GENTLE))
                        .putInt(KEY_DAILY_GOAL, settings.optInt("dailyGoalMinutes", 30))
                        .apply();
                List<String> importedTimes = new ArrayList<>();
                JSONArray timesArray = settings.optJSONArray("reminderTimes");
                if (timesArray != null) {
                    for (int i = 0; i < timesArray.length(); i++) {
                        importedTimes.add(timesArray.optString(i));
                    }
                }
                if (importedTimes.isEmpty()) {
                    importedTimes.add(ReminderScheduler.formatTime(hour, minute, second));
                }
                ReminderScheduler.saveTimes(prefs(), importedTimes);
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

    public static final class MetricField {
        public long id;
        public String name, unit, kind;
        public int sortOrder;
    }

    public static final class FieldValue {
        public String name, unit, kind;
        public double value;
        public FieldValue(String name, String unit, String kind, double value) {
            this.name = name;
            this.unit = unit;
            this.kind = kind;
            this.value = value;
        }
    }

    public static final class MetricRecord {
        public long id, time;
        public final LinkedHashMap<Long, Double> values = new LinkedHashMap<>();
    }

    public static final class Workout {
        public long id, startedAt, endedAt, durationSec, steps;
        public double distanceM, calories, avgSpeed;
        public String type;
    }

    public static final class Point {
        public double lat, lng, altitude, accuracy, speed;
        public long time;
    }
}

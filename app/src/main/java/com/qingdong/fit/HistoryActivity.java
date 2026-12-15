package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

public final class HistoryActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DbHelper db = new DbHelper(this);
        List<DbHelper.Workout> workouts = db.getWorkouts(200);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 22);
        root.setPadding(p, p, p, p);
        scroll.addView(root);
        setContentView(scroll);
        Ui.applyInsets(scroll);

        root.addView(Ui.text(this, "运动记录", 25, Ui.TEXT, true));
        root.addView(Ui.text(this, workouts.size() + " 次已完成运动 · 点击看地图轨迹 · 长按删除", 13, Ui.MUTED, false));
        root.addView(Ui.spacer(this, 18));

        if (workouts.isEmpty()) {
            LinearLayout empty = Ui.card(this);
            empty.addView(Ui.text(this, "还没有运动记录", 18, Ui.TEXT, true));
            empty.addView(Ui.spacer(this, 8));
            empty.addView(Ui.text(this, "回到仪表盘，点击“开始运动”。第一次从散步开始就很好。", 14, Ui.MUTED, false));
            root.addView(empty);
            return;
        }

        long totalSec = 0;
        double totalKcal = 0, totalDistance = 0;
        for (DbHelper.Workout w : workouts) {
            totalSec += w.durationSec;
            totalKcal += w.calories;
            totalDistance += w.distanceM;
            root.addView(workoutCard(db, w));
        }
        LinearLayout total = Ui.card(this);
        total.setBackground(Ui.shape(Ui.MINT_DARK, 20, 0, 0));
        total.addView(Ui.label(this, "累计"));
        LinearLayout row = Ui.horizontal(this);
        row.addView(metric("分钟", totalSec / 60));
        row.addView(metric("千卡", Math.round(totalKcal)));
        row.addView(metric("公里", totalDistance / 1000.0));
        total.addView(row);
        root.addView(total);
    }

    private LinearLayout metric(String unit, double value) {
        LinearLayout m = Ui.vertical(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        m.setLayoutParams(lp);
        m.addView(Ui.value(this, Ui.oneDecimal(value)));
        m.addView(Ui.label(this, unit));
        return m;
    }

    private LinearLayout workoutCard(DbHelper db, DbHelper.Workout w) {
        LinearLayout card = Ui.card(this);
        card.setClickable(true);
        card.setForeground(getDrawable(android.R.drawable.list_selector_background));
        LinearLayout head = Ui.horizontal(this);
        head.addView(Ui.text(this, typeLabel(w.type), 17, Ui.TEXT, true));
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeLp.leftMargin = Ui.dp(this, 10);
        TextView time = Ui.text(this, HealthMath.dateTime(w.startedAt), 12, Ui.MUTED, false);
        time.setLayoutParams(timeLp);
        head.addView(time);
        card.addView(head);
        card.addView(Ui.spacer(this, 10));
        LinearLayout stats = Ui.horizontal(this);
        stats.addView(metric("时长", w.durationSec / 60));
        stats.addView(metric("千卡", Math.round(w.calories)));
        stats.addView(metric("公里", w.distanceM / 1000.0));
        if (w.steps > 0) {
            LinearLayout m = Ui.vertical(this);
            m.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            m.addView(Ui.value(this, String.valueOf(w.steps)));
            m.addView(Ui.label(this, "步"));
            stats.addView(m);
        }
        card.addView(stats);
        card.setOnClickListener(v -> RouteMapDialog.show(this, db, w));
        card.setOnLongClickListener(v -> {
            confirmDelete(db, w);
            return true;
        });
        return card;
    }

    private void confirmDelete(DbHelper db, DbHelper.Workout w) {
        new AlertDialog.Builder(this)
                .setTitle("删除这条运动记录？")
                .setMessage(typeLabel(w.type) + " · " + HealthMath.dateTime(w.startedAt)
                        + "\n" + HealthMath.duration(w.durationSec)
                        + " · " + HealthMath.distance(w.distanceM)
                        + "\n\n轨迹和统计数据会一并删除，无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    if (db.deleteWorkout(w.id)) {
                        Toast.makeText(this, "运动记录已删除", Toast.LENGTH_SHORT).show();
                        recreate();
                    } else {
                        Toast.makeText(this, "记录不存在或已删除", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private String typeLabel(String type) {
        if ("run".equals(type)) return "跑步";
        if ("bike".equals(type)) return "骑行";
        if ("hike".equals(type)) return "徒步";
        if ("walk".equals(type)) return "散步";
        return "其他运动";
    }

    private void showRoute(DbHelper db, DbHelper.Workout w) {
        RouteView route = new RouteView(this);
        route.setPoints(HealthMath.displayRoute(db.getPoints(w.id)));
        LinearLayout box = Ui.vertical(this);
        int p = Ui.dp(this, 20);
        box.setPadding(p, p, p, p);
        box.addView(Ui.text(this, HealthMath.dateTime(w.startedAt) + " 运动轨迹", 17, Ui.TEXT, true));
        box.addView(Ui.spacer(this, 10));
        LinearLayout.LayoutParams routeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 260));
        route.setLayoutParams(routeLp);
        route.setBackground(Ui.shape(Ui.SURFACE_2, 18, 0, 0));
        box.addView(route);
        new AlertDialog.Builder(this)
                .setView(box)
                .setPositiveButton("关闭", null)
                .show();
    }
}

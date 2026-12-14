package com.qingdong.fit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class ReminderActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        LinearLayout root = Ui.vertical(this);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.dp(this, 28);
        root.setPadding(p, p, p, p);
        TextView title = Ui.text(this, "今天也动一动", 30, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        root.addView(Ui.spacer(this, 14));
        TextView body = Ui.text(this, "现在出去活动一下吧\n散步、跑步或骑行都可以", 17, Ui.MUTED, false);
        body.setGravity(Gravity.CENTER);
        root.addView(body);
        root.addView(Ui.spacer(this, 30));
        Button start = Ui.button(this, "去开始运动", true);
        start.setOnClickListener(v -> {
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(open);
            finish();
        });
        root.addView(start, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(Ui.spacer(this, 12));
        Button later = Ui.button(this, "稍后提醒", false);
        later.setOnClickListener(v -> {
            new AlertDialog.Builder(this).setTitle("稍后提醒")
                    .setItems(new String[]{"10 分钟后", "30 分钟后", "1 小时后"}, (d, which) -> {
                        int[] minutes = {10, 30, 60};
                        ReminderScheduler.scheduleIn(this, minutes[which]);
                        getSystemService(android.app.NotificationManager.class).cancel(1002);
                        finish();
                    }).show();
        });
        root.addView(later, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(Ui.spacer(this, 12));
        TextView dismiss = Ui.text(this, "今天不再提醒", 14, Ui.MUTED, false);
        dismiss.setGravity(Gravity.CENTER);
        dismiss.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        dismiss.setOnClickListener(v -> finish());
        root.addView(dismiss);
        setContentView(root);
        Ui.applyInsets(root);
    }
}

package com.sgmwstarlight.starrange.screencheck;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.TextView;

/** A temporary foreground window for independent system-bar transitions, in Park only. */
public final class BarCheck extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView title = new TextView(this);
        title.setTextSize(22);
        title.setTextColor(0xffecf2fb);
        title.setBackgroundColor(0xff172639);
        title.setGravity(Gravity.CENTER);
        title.setText("正在检查续航组件与系统栏同步");
        setContentView(title);
        title.setOnClickListener(v -> finish());
        title.postDelayed(() -> {
            if (!isFinishing() && hasWindowFocus())
                getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
        }, 1700);
        title.postDelayed(() -> {
            if (!isFinishing() && hasWindowFocus()) {
                getWindow().getInsetsController().show(WindowInsets.Type.statusBars());
                getWindow().getInsetsController().hide(WindowInsets.Type.navigationBars());
            }
        }, 4200);
        title.postDelayed(() -> {
            if (!isFinishing() && hasWindowFocus())
                getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        }, 6700);
        title.postDelayed(() -> {
            if (!isFinishing() && hasWindowFocus())
                getWindow().getInsetsController().show(WindowInsets.Type.systemBars());
        }, 9200);
        title.postDelayed(this::finish, 11200);
    }
}

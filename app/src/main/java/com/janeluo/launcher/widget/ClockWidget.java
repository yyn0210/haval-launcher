package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 时钟组件（SMALL）：HH:mm 64px + 日期星期，12/24h 跟随 time_12_24；点击跳系统时间设置。 */
public class ClockWidget extends WidgetCard {
    private final TextView time, date;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            h.postDelayed(this, 5000);
        }
    };

    public ClockWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        time = new TextView(c);
        time.setTextColor(Theme.textPrimary());
        time.setTextSize(Theme.T_CLOCK * Ui.scale);
        time.setTypeface(Typeface.DEFAULT_BOLD);
        time.setGravity(Gravity.CENTER);
        date = new TextView(c);
        date.setTextColor(Theme.textSecondary());
        date.setTextSize(Theme.T_SUB * Ui.scale);
        date.setGravity(Gravity.CENTER);
        root.addView(time);
        root.addView(date);
        content.setOnClickListener(v -> DataHub.get().sys().openTimeSettings((android.app.Activity) getContext()));
        showContent();
        h.post(tick);
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.SETTING_CHANGE_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        time.setTextColor(Theme.textPrimary());
        date.setTextColor(Theme.textSecondary());
        com.janeluo.launcher.data.SysBridge sys = DataHub.get().sys();
        time.setText(sys.nowText());
        date.setText(sys.dateText());
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    @Override protected void onDetachedFromWindow() {
        h.removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override public void onThemeChanged() {
        time.setTextColor(Theme.textPrimary());
        date.setTextColor(Theme.textSecondary());
    }
}

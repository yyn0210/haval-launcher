package com.janeluo.launcher.widget;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 时钟组件（SMALL）：大数字 + 日期 + 小闹钟角标；12/24h 跟随系统。 */
public class ClockWidget extends WidgetCard {
    private final TextView time, period, date;
    private final IconView clockIcon;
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
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(Ui.px(20), 0, Ui.px(18), 0);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout timeRow = new LinearLayout(c);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.BOTTOM);
        root.addView(timeRow);
        time = new TextView(c);
        Design.number(time, 44f, Theme.ink());
        time.setLetterSpacing(-0.03f);
        timeRow.addView(time);
        period = new TextView(c);
        Design.label(period, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Ui.px(5);
        plp.bottomMargin = Ui.px(10);
        timeRow.addView(period, plp);

        date = new TextView(c);
        Design.body(date, 16f, Theme.inkSecondary());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.px(2);
        root.addView(date, dlp);

        clockIcon = new IconView(c);
        clockIcon.icon(Icons.CLOCK).stroke(1.6f).color(Theme.inkTertiary()).iconScale(0.4f);
        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(c);
        iconBox.addView(clockIcon, new android.widget.FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        android.widget.FrameLayout.LayoutParams ilp = new android.widget.FrameLayout.LayoutParams(
                Ui.px(20), Ui.px(20), Gravity.TOP | Gravity.END);
        ilp.topMargin = Ui.px(16);
        ilp.rightMargin = Ui.px(16);
        ((android.widget.FrameLayout) content).addView(iconBox, ilp);

        content.setOnClickListener(v -> DataHub.get().sys()
                .openTimeSettings((android.app.Activity) getContext()));
        showContent();
        h.post(tick);
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.SETTING_CHANGE_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        com.janeluo.launcher.data.SysBridge sys = DataHub.get().sys();
        String now = sys.nowText();
        int sp = now.lastIndexOf(' ');
        if (sp > 0) {
            time.setText(now.substring(0, sp));
            period.setText(now.substring(sp + 1));
            period.setVisibility(VISIBLE);
        } else {
            time.setText(now);
            period.setVisibility(GONE);
        }
        date.setText(sys.dateText());
        time.setTextColor(Theme.ink());
        period.setTextColor(Theme.inkTertiary());
        date.setTextColor(Theme.inkSecondary());
        clockIcon.color(Theme.inkTertiary());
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

    @Override public void onThemeChanged() { render(); }
}

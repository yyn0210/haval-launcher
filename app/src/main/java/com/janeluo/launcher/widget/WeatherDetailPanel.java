package com.janeluo.launcher.widget;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 天气详情面板（逐小时/三日，本地渲染）。 */
public final class WeatherDetailPanel {
    public static void show(Context c, WeatherState w) {
        Dialog d = new Dialog(c);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.px(40);
        root.setPadding(pad, pad, pad, pad);
        root.setBackground(new WidgetCard.CardDrawable(Theme.panelBg(), Theme.cardStroke(), Ui.px(Theme.R_PANEL)));

        TextView title = new TextView(c);
        title.setText(w.cityName + " · " + w.weatherTxt);
        title.setTextColor(Theme.textPrimary());
        title.setTextSize(Theme.T_MAIN * Ui.scale);
        root.addView(title);

        LinearLayout hours = new LinearLayout(c);
        hours.setOrientation(LinearLayout.HORIZONTAL);
        for (WeatherState.Hour h : w.hours) {
            TextView tv = new TextView(c);
            tv.setText(h.hour + "时\n" + h.tmp + "°");
            tv.setTextColor(Theme.textSecondary());
            tv.setTextSize(Theme.T_SUB * Ui.scale);
            tv.setGravity(Gravity.CENTER);
            hours.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(hours);

        for (WeatherState.Day day : w.days) {
            TextView tv = new TextView(c);
            tv.setText(day.day + "  " + day.maxTmp + "° / " + day.minTmp + "°");
            tv.setTextColor(Theme.textSecondary());
            tv.setTextSize(Theme.T_MAIN * Ui.scale);
            tv.setPadding(0, Ui.px(16), 0, 0);
            root.addView(tv);
        }

        TextView close = new TextView(c);
        close.setText("关闭");
        close.setTextColor(Theme.accent());
        close.setTextSize(Theme.T_MAIN * Ui.scale);
        close.setPadding(0, Ui.px(40), 0, 0);
        close.setGravity(Gravity.END);
        close.setOnClickListener(v -> d.dismiss());
        root.addView(close);

        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(root);
        Window win = d.getWindow();
        if (win != null) {
            win.setLayout(Ui.px(1100), Ui.px(560));
            win.setBackgroundDrawable(new WidgetCard.CardDrawable(Theme.panelBg(), Theme.cardStroke(), Ui.px(Theme.R_PANEL)));
        }
        d.show();
    }

    private WeatherDetailPanel() {}
}

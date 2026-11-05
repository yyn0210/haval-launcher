package com.janeluo.launcher.widget;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 胎压详情浮层：四轮胎压 + 胎温 + 告警状态。 */
public final class TireDetailPanel {
    public static void show(Context c, VehicleState s) {
        Dialog d = new Dialog(c);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.px(40);
        root.setPadding(pad, pad, pad, pad);
        root.setGravity(Gravity.CENTER);
        TextView title = new TextView(c);
        title.setText("胎压监测");
        title.setTextColor(Theme.textPrimary());
        title.setTextSize(Theme.T_MAIN * Ui.scale);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        String[] labels = {"左前", "右前", "左后", "右后"};
        for (int i = 0; i < 4; i++) {
            TextView tv = new TextView(c);
            tv.setText(labels[i] + "  " + Math.round(s.tire_pressures[i]) + " kPa · " + Math.round(s.tire_temps[i]) + " ℃");
            tv.setTextColor(s.tirepress_warning ? Theme.bad() : Theme.textPrimary());
            tv.setTextSize(Theme.T_MAIN * Ui.scale);
            tv.setPadding(0, Ui.px(12), 0, 0);
            root.addView(tv);
        }
        if (s.tirepress_warning || s.tiretemp_warning) {
            TextView warn = new TextView(c);
            warn.setText("⚠ 胎压/胎温异常，请检查");
            warn.setTextColor(Theme.bad());
            warn.setTextSize(Theme.T_MAIN * Ui.scale);
            root.addView(warn);
        }
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(root);
        Window win = d.getWindow();
        if (win != null) win.setLayout(Ui.px(760), Ui.px(480));
        d.show();
    }

    private TireDetailPanel() {}
}

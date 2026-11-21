package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 快捷开关（SMALL，2×2）：除霜 / 座椅加热 / 氛围灯 / 方向盘加热。
 * 图标 + 名称的方形磁贴，开启态用强调色底；点击写 CTL-04 键并等待回读。
 */
public class QuickTilesWidget extends WidgetCard {
    private final String[][] tiles = {
            {"front_defrost", "前除霜", Icons.DEFROST},
            {"seat_heat_d", "座椅加热", Icons.SEAT},
            {"ambient", "氛围灯", Icons.DROP},
            {"wheel_heat", "方向盘", Icons.TEMP},
    };
    private final FrameLayout[] cells = new FrameLayout[4];
    private final boolean[] localOn = new boolean[4];

    public QuickTilesWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(12), Ui.px(10), Ui.px(12), Ui.px(10));
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, 0, 1f);
            if (r == 1) rlp.topMargin = Ui.px(6);
            root.addView(row, rlp);
            for (int col = 0; col < 2; col++) {
                final int idx = r * 2 + col;
                FrameLayout cell = new FrameLayout(c);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, LayoutParams.MATCH_PARENT, 1f);
                if (col == 1) clp.leftMargin = Ui.px(6);
                row.addView(cell, clp);
                cells[idx] = cell;

                LinearLayout inner = new LinearLayout(c);
                inner.setOrientation(LinearLayout.HORIZONTAL);
                inner.setGravity(Gravity.CENTER_VERTICAL);
                inner.setPadding(Ui.px(10), 0, Ui.px(8), 0);
                cell.addView(inner, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                IconView iv = new IconView(c);
                iv.icon(tiles[idx][2]).stroke(1.7f).color(Theme.inkSecondary()).iconScale(0.58f);
                inner.addView(iv, new LinearLayout.LayoutParams(Ui.px(18), Ui.px(18)));
                TextView t = new TextView(c);
                t.setText(tiles[idx][1]);
                Design.label(t, 16f, Theme.inkSecondary());
                t.setMaxLines(1);
                t.setPadding(Ui.px(6), 0, 0, 0);
                inner.addView(t, new LinearLayout.LayoutParams(
                        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

                final int fIdx = idx;
                cell.setOnClickListener(v -> toggle(fIdx));
                Design.press(cell, 0.94f);
            }
        }
        showContent();
        render();
    }

    private void toggle(int idx) {
        HvacBridge hb = DataHub.get().hvac();
        switch (tiles[idx][0]) {
            case "front_defrost":
                hb.toggleFrontDefrost();
                break;
            case "seat_heat_d":
                hb.setSeatHeat(0, (DataHub.get().hvac.seatHeatDriver + 1) % 4);
                break;
            case "ambient":
                localOn[idx] = !localOn[idx];
                hb.request("car.light_setting.ambient_light.enable", localOn[idx] ? "1" : "0", null);
                render();
                break;
            case "wheel_heat":
                localOn[idx] = !localOn[idx];
                hb.request("car.comfort_setting.steering_wheel_heat", localOn[idx] ? "1" : "0", null);
                render();
                break;
            default:
                break;
        }
    }

    @Override protected int[] acceptIds() { return new int[]{EventConstant.V3_HVAC_POWER}; }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        boolean[] on = {
                DataHub.get().hvac.frontDefrost,
                DataHub.get().hvac.seatHeatDriver > 0,
                localOn[2],
                localOn[3],
        };
        for (int i = 0; i < 4; i++) {
            FrameLayout cell = cells[i];
            if (cell == null) continue;
            cell.setBackground(Design.ripple(Design.roundRect(
                    on[i] ? Theme.accentSoft(0x2E) : Theme.chipBg(), Ui.px(14)),
                    Ui.px(14), 0x22FFFFFF));
            LinearLayout inner = (LinearLayout) cell.getChildAt(0);
            IconView iv = (IconView) inner.getChildAt(0);
            TextView t = (TextView) inner.getChildAt(1);
            iv.color(on[i] ? Theme.accent() : Theme.inkSecondary());
            t.setTextColor(on[i] ? Theme.accent() : Theme.inkSecondary());
            if (i == 1 && DataHub.get().hvac.seatHeatDriver > 0) {
                t.setText("座椅加热 " + DataHub.get().hvac.seatHeatDriver);
            } else {
                t.setText(tiles[i][1]);
            }
        }
    }

    @Override public void onThemeChanged() { render(); }
}

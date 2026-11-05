package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 天气组件（MEDIUM 3×2，SMALL 精简=现象+温度）：城市/现象/当前温/最高最低/空气质量/预警；点卡 → 详情面板。 */
public class WeatherWidget extends WidgetCard {
    private final TextView city, temp, txt, range, air;
    private final LinearLayout root;

    public WeatherWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int pad = Ui.px(20);
        root.setPadding(pad, pad, pad, pad);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        city = new TextView(c);
        city.setTextColor(Theme.textSecondary());
        city.setTextSize(Theme.T_SUB * Ui.scale);
        temp = new TextView(c);
        temp.setTextColor(Theme.textPrimary());
        temp.setTextSize(Theme.T_CLOCK * Ui.scale);
        temp.setTypeface(Typeface.DEFAULT_BOLD);
        txt = new TextView(c);
        txt.setTextColor(Theme.textPrimary());
        txt.setTextSize(Theme.T_MAIN * Ui.scale);
        range = new TextView(c);
        range.setTextColor(Theme.textSecondary());
        range.setTextSize(Theme.T_SUB * Ui.scale);
        air = new TextView(c);
        air.setTextColor(Theme.textSecondary());
        air.setTextSize(Theme.T_SUB * Ui.scale);
        root.addView(city); root.addView(temp); root.addView(txt); root.addView(range); root.addView(air);
        content.setOnClickListener(v -> {
            WeatherDetailPanel.show(getContext(), DataHub.get().weather);
        });
        showState(ST_LOADING);
        render();
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.WEATHER_INFO, EventConstant.WEATHER_HOUR, EventConstant.WEATHER_RECENT};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        WeatherState w = DataHub.get().weather;
        if (!w.hasData) { showState(ST_EMPTY); return; }
        showContent();
        boolean small = fav.sizeMode == WidgetSpec.SIZE_SMALL;
        if (small) {
            // SMALL 精简：现象 + 温度（page-design 精简卡）
            city.setText(w.weatherTxt);
            temp.setText(w.currentTmp + "°");
            txt.setVisibility(GONE);
            range.setVisibility(GONE);
            air.setVisibility(GONE);
        } else {
            city.setText(w.cityName + " " + w.weatherTxt);
            temp.setText(w.currentTmp + "°");
            txt.setVisibility(VISIBLE);
            range.setVisibility(VISIBLE);
            air.setVisibility(VISIBLE);
            txt.setText(w.wind);
            range.setText(w.maxTmp + "° / " + w.minTmp + "°");
            air.setText("AQI " + w.air + " " + w.airQuality + (w.warnings.isEmpty() ? "" : "  ⚠" + w.warnings.get(0)));
        }
        setDemoBadge(demoActive());
    }

    @Override public void onThemeChanged() {
        city.setTextColor(Theme.textSecondary());
        temp.setTextColor(Theme.textPrimary());
        txt.setTextColor(Theme.textPrimary());
        range.setTextColor(Theme.textSecondary());
        air.setTextColor(Theme.textSecondary());
    }

    @Override protected String emptyText() { return getContext().getString(R.string.state_no_weather); }

    @Override protected void onRetry() { DataHub.get().weather().refresh(); }
}

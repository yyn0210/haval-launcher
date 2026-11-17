package com.janeluo.launcher.widget;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.List;

/**
 * 天气组件（MEDIUM 4×2 / SMALL 2×1，2026-11-11 重构）。
 *
 * 参考灵控球大天气卡与原车 ClockWeatherWidget 的信息层级，把「城市 → 大温度 → 现象 →
 * 高低温 → 空气质量/风力 → 逐小时」重新排成一条从主到次的阅读路径：
 *
 *   MEDIUM 4×2：城市 + AQI/预警（顶栏）/ 88px 主温度 + 132px 现象图形 / 逐小时温度曲线 /
 *               三日预报；天空底随晴雨昼夜变化，是氛围而不是第二张图片。
 *   SMALL 2×1：城市 + AQI / 54px 温度 + 现象图形 / 高低温；不塞逐小时，保证 2×1 可读。
 *
 * 没有数据时仍是基类的「天气数据未连接」空态，不伪造读数。
 */
public class WeatherWidget extends WidgetCard {
    private final boolean small;

    private final WeatherBackdropView backdrop;
    private final WeatherIconView icon;
    private final TextView city, temp, unit, cond, range;
    private final TextView aqiText, windText, warnText;
    private final LinearLayout aqiChip, warnChip;
    private final View aqiDot, warnDot;
    private final WeatherHourlyView hourly;
    private final LinearLayout dailyBox;
    private final View hourlyDivider, dailyDivider;
    private final DayColumn[] dayColumns = new DayColumn[3];
    private final java.util.List<View> dayDividers = new java.util.ArrayList<>();

    public WeatherWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        small = fav.sizeMode == WidgetSpec.SIZE_SMALL;

        backdrop = new WeatherBackdropView(c);
        content.addView(backdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(Ui.px(small ? 16 : 26), Ui.px(small ? 14 : 16),
                Ui.px(small ? 16 : 26), Ui.px(small ? 12 : 14));
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---------- 顶栏：城市 + 预警 / AQI / 风力 ----------
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout place = new LinearLayout(c);
        place.setOrientation(LinearLayout.HORIZONTAL);
        place.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(place, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        IconView pin = new IconView(c);
        pin.icon(Icons.LOCATE).stroke(1.7f).color(Theme.inkTertiary()).iconScale(0.52f);
        place.addView(pin, new LinearLayout.LayoutParams(
                Ui.px(small ? 13 : 15), Ui.px(small ? 13 : 15)));

        city = new TextView(c);
        Design.type(city, small ? 13f : 15f, Theme.inkSecondary(), Design.medium(), 0.01f);
        city.setMaxLines(1);
        city.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.px(5);
        place.addView(city, clp);
        place.setContentDescription("定位城市");

        warnDot = new View(c);
        warnDot.setBackground(Design.roundRect(Theme.warn(), Ui.px(2.5f)));
        LinearLayout.LayoutParams wdlp = new LinearLayout.LayoutParams(Ui.px(5), Ui.px(5));
        wdlp.leftMargin = Ui.px(5);
        warnDot.setVisibility(GONE);
        place.addView(warnDot, wdlp);

        warnChip = chip(c, small ? 10f : 11.5f, Theme.warn(), 0x1FFFC46B);
        warnText = (TextView) warnChip.getChildAt(1);
        warnChip.setVisibility(GONE);
        header.addView(warnChip);

        aqiChip = chip(c, small ? 10f : 11.5f, Theme.inkTertiary(), 0x140C1626);
        aqiDot = aqiChip.getChildAt(0);
        aqiText = (TextView) aqiChip.getChildAt(1);
        LinearLayout.LayoutParams aqlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        aqlp.leftMargin = Ui.px(8);
        header.addView(aqiChip, aqlp);

        windText = new TextView(c);
        Design.body(windText, 12f, Theme.inkTertiary());
        windText.setVisibility(GONE);

        // ---------- 主视觉：温度 / 现象 / 高低温 / 天气图形 ----------
        LinearLayout hero = new LinearLayout(c);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        heroLp.topMargin = Ui.px(small ? 2 : 4);
        root.addView(hero, heroLp);

        LinearLayout tempRow = new LinearLayout(c);
        tempRow.setOrientation(LinearLayout.HORIZONTAL);
        tempRow.setGravity(Gravity.BOTTOM);

        temp = new TextView(c);
        Design.number(temp, small ? 54f : 88f, Theme.ink());
        temp.setFontFeatureSettings("tnum");
        tempRow.addView(temp);

        unit = new TextView(c);
        unit.setText("°");
        Design.number(unit, small ? 20f : 30f, Theme.inkSecondary());
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        ulp.bottomMargin = Ui.px(small ? 5 : 28);
        ulp.leftMargin = Ui.px(1);
        tempRow.addView(unit, ulp);

        icon = new WeatherIconView(c);

        if (small) {
            LinearLayout readout = new LinearLayout(c);
            readout.setOrientation(LinearLayout.VERTICAL);
            readout.setGravity(Gravity.CENTER_VERTICAL);
            hero.addView(readout, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            readout.addView(tempRow);

            cond = new TextView(c);
            Design.body(cond, 13f, Theme.inkSecondary());
            cond.setMaxLines(1);
            cond.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams condLp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            condLp.topMargin = Ui.px(1);
            readout.addView(cond, condLp);

            range = new TextView(c);
            Design.body(range, 11f, Theme.inkTertiary());
            range.setMaxLines(1);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.px(3);
            readout.addView(range, rlp);

            hero.addView(icon, new LinearLayout.LayoutParams(Ui.px(62), Ui.px(62)));
        } else {
            // 大卡：温度独占左侧主视觉，现象/高低温/风力在中列形成信息带，右侧大图形
            LinearLayout tempCol = new LinearLayout(c);
            tempCol.setOrientation(LinearLayout.VERTICAL);
            tempCol.setGravity(Gravity.CENTER_VERTICAL);
            tempCol.addView(tempRow);
            hero.addView(tempCol, new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

            LinearLayout info = new LinearLayout(c);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setGravity(Gravity.CENTER_VERTICAL);
            info.setPadding(Ui.px(20), 0, Ui.px(6), 0);

            cond = new TextView(c);
            Design.body(cond, 19f, Theme.inkSecondary());
            cond.setMaxLines(1);
            cond.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(cond);

            range = new TextView(c);
            Design.body(range, 14f, Theme.inkTertiary());
            range.setMaxLines(1);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.px(5);
            info.addView(range, rlp);

            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            wlp.topMargin = Ui.px(4);
            info.addView(windText, wlp);

            hero.addView(info, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            hero.addView(icon, new LinearLayout.LayoutParams(Ui.px(132), Ui.px(132)));
        }

        if (!small) {
            // ---------- 逐小时 ----------
            hourlyDivider = new View(c);
            hourlyDivider.setBackgroundColor(Theme.surfaceBorder());
            LinearLayout.LayoutParams hdlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
            hdlp.topMargin = Ui.px(2);
            root.addView(hourlyDivider, hdlp);

            hourly = new WeatherHourlyView(c);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Ui.px(82));
            hlp.topMargin = Ui.px(2);
            root.addView(hourly, hlp);

            // ---------- 三日 ----------
            dailyDivider = new View(c);
            dailyDivider.setBackgroundColor(Design.alpha(Theme.surfaceBorder(), 0x99));
            LinearLayout.LayoutParams ddlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
            ddlp.topMargin = Ui.px(2);
            root.addView(dailyDivider, ddlp);

            dailyBox = new LinearLayout(c);
            dailyBox.setOrientation(LinearLayout.HORIZONTAL);
            dailyBox.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Ui.px(40));
            dlp.topMargin = Ui.px(2);
            root.addView(dailyBox, dlp);
            for (int i = 0; i < 3; i++) {
                dayColumns[i] = new DayColumn(c);
                dailyBox.addView(dayColumns[i].root,
                        new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
                if (i < 2) {
                    View v = new View(c);
                    v.setBackgroundColor(Design.alpha(Theme.surfaceBorder(), 0x99));
                    LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                            Math.max(1, Ui.px(1)), Ui.px(20));
                    vlp.leftMargin = Ui.px(8);
                    vlp.rightMargin = Ui.px(8);
                    dailyBox.addView(v, vlp);
                    dayDividers.add(v);
                }
            }
        } else {
            hourly = null;
            dailyBox = null;
            hourlyDivider = null;
            dailyDivider = null;
        }

        content.setOnClickListener(v -> WeatherDetailPanel.show(getContext(), DataHub.get().weather));
        showState(ST_LOADING);
        render();
    }

    /** 小胶囊：可选的圆点 + 文本，用于 AQI / 预警。 */
    private LinearLayout chip(Context c, float textSize, int textColor, int bgColor) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Ui.px(7), Ui.px(3), Ui.px(8), Ui.px(3));
        box.setBackground(Design.roundRect(bgColor, Ui.px(10)));
        View dot = new View(c);
        dot.setBackground(Design.roundRect(textColor, Ui.px(2.5f)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.px(5), Ui.px(5));
        dlp.rightMargin = Ui.px(5);
        box.addView(dot, dlp);
        TextView t = new TextView(c);
        Design.label(t, textSize, textColor);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(t);
        return box;
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.WEATHER_INFO, EventConstant.WEATHER_HOUR,
                EventConstant.WEATHER_RECENT};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override protected String emptyIcon() { return Icons.WIND; }

    @Override protected String emptyText() { return "天气数据未连接"; }

    @Override protected String emptyActionText() { return "刷新"; }

    @Override protected void onEmptyAction() { DataHub.get().weather().refresh(); }

    private void render() {
        WeatherState w = DataHub.get().weather;
        if (!w.hasData) { showState(ST_EMPTY); return; }
        showContent();

        boolean night = WeatherVisuals.isNight(w.sunrise, w.sunset);
        int kind = WeatherVisuals.kind(w.weatherTxt, w.weather);
        backdrop.set(kind, night);
        icon.set(w.weatherTxt, w.weather, night);

        city.setText(w.cityName == null || w.cityName.isEmpty() ? "当前位置" : w.cityName);
        temp.setText(String.valueOf(w.currentTmp));
        cond.setText(effectiveCondition(w));

        boolean hasRange = w.maxTmp != 0 || w.minTmp != 0;
        range.setVisibility(hasRange ? VISIBLE : GONE);
        String feel = w.feelTmp > -100 ? "体感 " + w.feelTmp + "°" : "";
        range.setText(small
                ? "↑" + w.maxTmp + "°  ↓" + w.minTmp + "°" + (feel.isEmpty() ? "" : "   " + feel)
                : "最高 " + w.maxTmp + "°   最低 " + w.minTmp + "°");

        bindAqi(w);
        bindWarnings(w);
        bindWind(w);

        if (hourly != null) {
            hourly.setData(w.hours, night, kind, w.sunrise, w.sunset);
            boolean hasHourly = hourly.count() > 0;
            hourly.setVisibility(hasHourly ? VISIBLE : GONE);
            hourlyDivider.setVisibility(hasHourly ? VISIBLE : GONE);
        }
        if (dailyBox != null) bindDays(w);

        setDemoBadge(demoActive());
        bindDescription(w);
    }

    private String effectiveCondition(WeatherState w) {
        if (w.weatherTxt != null && !w.weatherTxt.isEmpty()) return w.weatherTxt;
        String label = WeatherVisuals.codeLabel(w.weather);
        return label.isEmpty() ? "天气" : label;
    }

    private void bindAqi(WeatherState w) {
        boolean has = w.air != null && !w.air.isEmpty();
        aqiChip.setVisibility(has ? VISIBLE : GONE);
        if (!has) return;
        int color = WeatherVisuals.aqiColor(w.air, w.airQuality);
        String quality = WeatherVisuals.aqiLabel(w.air, w.airQuality);
        aqiText.setText(quality.isEmpty() ? "AQI " + w.air : "AQI " + w.air + " " + quality);
        aqiText.setTextColor(color);
        aqiDot.setBackground(Design.roundRect(color, Ui.px(2.5f)));
        aqiChip.setBackground(Design.roundRect(Design.alpha(color, 0x1F), Ui.px(10)));
    }

    private void bindWarnings(WeatherState w) {
        List<String> warnings = w.warnings;
        boolean has = warnings != null && !warnings.isEmpty();
        warnChip.setVisibility(has && !small ? VISIBLE : GONE);
        if (has && !small) {
            String text = warnings.get(0);
            if (warnings.size() > 1) text += " +" + (warnings.size() - 1);
            warnText.setText(text);
            warnText.setMaxWidth(Ui.px(190));
            warnChip.setContentDescription("天气预警 " + text);
        }
        // 2×1 没有放预警文案的空间，用城市旁一个琥珀点提示「详情里还有信息」
        warnDot.setVisibility(has && small ? VISIBLE : GONE);
    }

    private void bindWind(WeatherState w) {
        String feel = w.feelTmp > -100 ? "体感 " + w.feelTmp + "°" : "";
        String wind = w.wind == null ? "" : w.wind;
        String extra = feel;
        if (!wind.isEmpty()) extra = extra.isEmpty() ? wind : extra + " · " + wind;
        // 预警优先占位；有预警时收起体感/风力，避免顶栏在 4×2 里挤成两行
        boolean show = !extra.isEmpty() && !small
                && (w.warnings == null || w.warnings.isEmpty());
        windText.setVisibility(show ? VISIBLE : GONE);
        if (show) windText.setText(extra);
    }

    private void bindDays(WeatherState w) {
        if (w.days == null || w.days.isEmpty()) {
            dailyBox.setVisibility(GONE);
            dailyDivider.setVisibility(GONE);
            return;
        }
        boolean any = false;
        for (int i = 0; i < dayColumns.length; i++) {
            DayColumn col = dayColumns[i];
            boolean show = i < w.days.size();
            col.root.setVisibility(show ? VISIBLE : GONE);
            if (!show) continue;
            any = true;
            WeatherState.Day d = w.days.get(i);
            col.day.setText(d.day == null || d.day.isEmpty() ? (i == 0 ? "今天" : i == 1 ? "明天" : "")
                    : d.day);
            col.icon.set("", d.weather, false);
            col.range.setText("↑" + d.maxTmp + "°  ↓" + d.minTmp + "°");
        }
        dailyBox.setVisibility(any ? VISIBLE : GONE);
        dailyDivider.setVisibility(any ? VISIBLE : GONE);
    }

    private void bindDescription(WeatherState w) {
        StringBuilder s = new StringBuilder("天气 ");
        if (w.cityName != null && !w.cityName.isEmpty()) s.append(w.cityName).append(" ");
        s.append(effectiveCondition(w)).append(" ").append(w.currentTmp).append("度");
        if (w.maxTmp != 0 || w.minTmp != 0) {
            s.append("，最高").append(w.maxTmp).append("度，最低").append(w.minTmp).append("度");
        }
        if (w.feelTmp > -100) s.append("，体感").append(w.feelTmp).append("度");
        if (w.air != null && !w.air.isEmpty()) {
            String q = WeatherVisuals.aqiLabel(w.air, w.airQuality);
            s.append("，空气质量").append(q.isEmpty() ? w.air : q);
        }
        setContentDescription(s.toString());
    }

    @Override public void onThemeChanged() {
        city.setTextColor(Theme.inkSecondary());
        temp.setTextColor(Theme.ink());
        unit.setTextColor(Theme.inkSecondary());
        cond.setTextColor(Theme.inkSecondary());
        range.setTextColor(Theme.inkTertiary());
        windText.setTextColor(Theme.inkTertiary());
        warnText.setTextColor(Theme.warn());
        if (hourlyDivider != null) hourlyDivider.setBackgroundColor(Theme.surfaceBorder());
        if (dailyDivider != null) dailyDivider.setBackgroundColor(Design.alpha(Theme.surfaceBorder(), 0x99));
        for (View v : dayDividers) v.setBackgroundColor(Design.alpha(Theme.surfaceBorder(), 0x99));
        if (dailyBox != null) {
            for (DayColumn col : dayColumns) {
                if (col == null) continue;
                col.day.setTextColor(Theme.inkTertiary());
                col.range.setTextColor(Theme.inkSecondary());
            }
        }
        render();
    }

    @Override protected void onRetry() { DataHub.get().weather().refresh(); }

    /** 天空底铺满整卡，底板描边会被盖住：交给 foreground 收边。 */
    @Override protected boolean bleedsSurface() { return true; }

    /** 三日预报的一列：日期 / 图形 / 温度区间。 */
    private static final class DayColumn {
        final LinearLayout root;
        final TextView day, range;
        final WeatherIconView icon;

        DayColumn(Context c) {
            root = new LinearLayout(c);
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setGravity(Gravity.CENTER_VERTICAL);

            day = new TextView(c);
            Design.body(day, 12f, Theme.inkTertiary());
            day.setMaxLines(1);
            day.setMaxWidth(Ui.px(46));
            day.setEllipsize(TextUtils.TruncateAt.END);
            root.addView(day);

            icon = new WeatherIconView(c);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.px(24), Ui.px(24));
            ilp.leftMargin = Ui.px(8);
            root.addView(icon, ilp);

            range = new TextView(c);
            Design.type(range, 12f, Theme.inkSecondary(), Design.regular(), 0f);
            range.setMaxLines(1);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = Ui.px(8);
            root.addView(range, rlp);
        }
    }
}

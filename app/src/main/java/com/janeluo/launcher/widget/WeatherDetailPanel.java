package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 天气详情（2026-11-11 重构）：从「几行文字」升级成一张可读的天气仪表。
 *
 * 顶部是同一套天空底的主视觉（城市 / 大温度 / 现象 / 高低温 / AQI），
 * 下面依次是空气质量·风力·今日温差、预警、逐小时温度曲线、未来三日。
 * 数据缺失的模块整块隐藏，不留空壳。
 */
public final class WeatherDetailPanel {
    public static void show(Context c, WeatherState w) {
        if (w == null || !w.hasData) {
            GlassDialog.info(c, "暂无天气", "天气服务尚未返回数据。联网后会自动重试，也可以点击天气卡上的「刷新」。");
            return;
        }

        boolean night = WeatherVisuals.isNight(w.sunrise, w.sunset);
        int kind = WeatherVisuals.kind(w.weatherTxt, w.weather);
        String condition = w.weatherTxt == null || w.weatherTxt.isEmpty()
                ? nz(WeatherVisuals.codeLabel(w.weather), "天气") : w.weatherTxt;

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.px(34);
        root.setPadding(pad, Ui.px(18), pad, Ui.px(10));
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        // ---------- 主视觉 ----------
        FrameLayout hero = new FrameLayout(c);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.surfaceTop(Theme.LEVEL_CARD), Theme.surfaceBottom(Theme.LEVEL_CARD)});
        heroBg.setCornerRadius(Ui.px(22));
        hero.setBackground(heroBg);
        hero.setClipToOutline(true);

        WeatherBackdropView bg = new WeatherBackdropView(c);
        bg.setDecor(false);
        bg.set(kind, night);
        hero.addView(bg, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout heroContent = new LinearLayout(c);
        heroContent.setOrientation(LinearLayout.VERTICAL);
        heroContent.setPadding(Ui.px(26), Ui.px(18), Ui.px(24), Ui.px(16));
        hero.addView(heroContent, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Ui.px(160)));

        LinearLayout topRow = new LinearLayout(c);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        heroContent.addView(topRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout place = new LinearLayout(c);
        place.setOrientation(LinearLayout.HORIZONTAL);
        place.setGravity(Gravity.CENTER_VERTICAL);
        topRow.addView(place, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        IconView pin = new IconView(c);
        pin.icon(Icons.LOCATE).stroke(1.7f).color(Theme.inkTertiary()).iconScale(0.5f);
        place.addView(pin, new LinearLayout.LayoutParams(Ui.px(16), Ui.px(16)));
        TextView city = new TextView(c);
        Design.type(city, 18f, Theme.ink(), Design.medium(), 0.01f);
        city.setText(nz(w.cityName, "当前位置"));
        city.setMaxLines(1);
        city.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.px(6);
        place.addView(city, clp);

        if (w.air != null && !w.air.isEmpty()) {
            int aqiColor = WeatherVisuals.aqiColor(w.air, w.airQuality);
            LinearLayout aqi = pill(c, Design.alpha(aqiColor, 0x1F));
            View dot = new View(c);
            dot.setBackground(Design.roundRect(aqiColor, Ui.px(3)));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(6), Ui.px(6));
            dlp.rightMargin = Ui.px(6);
            aqi.addView(dot, dlp);
            TextView aqiText = new TextView(c);
            String q = WeatherVisuals.aqiLabel(w.air, w.airQuality);
            aqiText.setText("AQI " + w.air + (q.isEmpty() ? "" : " " + q));
            Design.label(aqiText, 16f, aqiColor);
            aqi.addView(aqiText);
            // 字体从 12 抬到 16 后徽标变宽，必须让开 GlassDialog 右上角 52px 关闭键
            LinearLayout.LayoutParams ailp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ailp.rightMargin = Ui.px(58);
            topRow.addView(aqi, ailp);
        }

        LinearLayout main = new LinearLayout(c);
        main.setOrientation(LinearLayout.HORIZONTAL);
        main.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mainLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        mainLp.topMargin = Ui.px(2);
        heroContent.addView(main, mainLp);

        LinearLayout tempCol = new LinearLayout(c);
        tempCol.setOrientation(LinearLayout.VERTICAL);
        tempCol.setGravity(Gravity.CENTER_VERTICAL);
        main.addView(tempCol, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout tempRow = new LinearLayout(c);
        tempRow.setOrientation(LinearLayout.HORIZONTAL);
        tempRow.setGravity(Gravity.BOTTOM);
        tempCol.addView(tempRow);
        TextView temp = new TextView(c);
        temp.setText(String.valueOf(w.currentTmp));
        Design.number(temp, 68f, Theme.ink());
        temp.setFontFeatureSettings("tnum");
        tempRow.addView(temp);
        TextView unit = new TextView(c);
        unit.setText("°");
        Design.number(unit, 24f, Theme.inkSecondary());
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ulp.bottomMargin = Ui.px(20);
        tempRow.addView(unit, ulp);

        LinearLayout info = new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(Ui.px(22), 0, Ui.px(6), 0);
        main.addView(info, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView cond = new TextView(c);
        cond.setText(condition);
        Design.body(cond, 18f, Theme.inkSecondary());
        info.addView(cond);

        TextView range = new TextView(c);
        range.setText("最高 " + w.maxTmp + "°   最低 " + w.minTmp + "°");
        Design.body(range, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.px(5);
        info.addView(range, rlp);

        WeatherIconView icon = new WeatherIconView(c);
        icon.set(w.weatherTxt, w.weather, night);
        main.addView(icon, new LinearLayout.LayoutParams(Ui.px(96), Ui.px(96)));

        root.addView(hero, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(160)));

        // ---------- 空气质量 / 风力 / 今日温差 ----------
        LinearLayout metrics = new LinearLayout(c);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        // 16px 标签 + 18px 读数需要 72 高（旧 58 装在 11px 标签上）
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(72));
        mlp.topMargin = Ui.px(14);
        root.addView(metrics, mlp);

        metrics.addView(metric(c, "空气质量",
                w.air == null || w.air.isEmpty() ? "—"
                        : w.air + "  " + nz(WeatherVisuals.aqiLabel(w.air, w.airQuality), ""),
                WeatherVisuals.aqiColor(w.air, w.airQuality)),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        metrics.addView(metric(c, "风力", nz(w.wind, "—"), Theme.ink()),
                weighted(1f));
        metrics.addView(metric(c, "高低温",
                w.maxTmp + "° / " + w.minTmp + "°", Theme.ink()), weighted(1f));

        // ---------- 体感 / 湿度 / 能见度 ----------
        boolean hasFeel = w.feelTmp > -100;
        boolean hasHum = w.humidity >= 0;
        boolean hasVis = w.visibility >= 0;
        if (hasFeel || hasHum || hasVis) {
            LinearLayout row2 = new LinearLayout(c);
            row2.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(68));
            r2lp.topMargin = Ui.px(8);
            root.addView(row2, r2lp);
            int n = 0;
            if (hasFeel) {
                row2.addView(metric(c, "体感", w.feelTmp + "°", Theme.ink()), firstOrWeighted(n++));
            }
            if (hasHum) {
                row2.addView(metric(c, "湿度", w.humidity + "%", Theme.ink()), firstOrWeighted(n++));
            }
            if (hasVis) {
                row2.addView(metric(c, "能见度", w.visibility + " km", Theme.ink()), firstOrWeighted(n));
            }
        }

        // ---------- 日出日落 / 气压 / 降水概率 ----------
        StringBuilder meta = new StringBuilder();
        if (w.sunrise != null && !w.sunrise.isEmpty()) meta.append("日出 ").append(w.sunrise);
        if (w.sunset != null && !w.sunset.isEmpty()) {
            if (meta.length() > 0) meta.append("    ");
            meta.append("日落 ").append(w.sunset);
        }
        if (w.pressure >= 0) {
            if (meta.length() > 0) meta.append("    ");
            meta.append("气压 ").append(w.pressure).append(" hPa");
        }
        if (w.pop >= 0) {
            if (meta.length() > 0) meta.append("    ");
            meta.append("降水概率 ").append(w.pop).append("%");
        }
        if (meta.length() > 0) {
            TextView metaText = new TextView(c);
            metaText.setText(meta.toString());
            Design.body(metaText, 16f, Theme.inkTertiary());
            metaText.setMaxLines(2);
            LinearLayout.LayoutParams mtlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mtlp.topMargin = Ui.px(8);
            root.addView(metaText, mtlp);
        }

        // ---------- 预警 ----------
        if (w.warnings != null && !w.warnings.isEmpty()) {
            LinearLayout warnBox = new LinearLayout(c);
            warnBox.setOrientation(LinearLayout.VERTICAL);
            warnBox.setPadding(Ui.px(16), Ui.px(12), Ui.px(16), Ui.px(12));
            warnBox.setBackground(Design.roundRect(Design.alpha(Theme.warn(), 0x1F), Ui.px(16)));
            LinearLayout.LayoutParams wblp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wblp.topMargin = Ui.px(14);
            root.addView(warnBox, wblp);
            for (int i = 0; i < Math.min(3, w.warnings.size()); i++) {
                TextView t = new TextView(c);
                t.setText("⚠ " + nz(w.warnings.get(i), "天气预警"));
                Design.body(t, 16f, Theme.warn());
                t.setMaxLines(2);
                if (i > 0) t.setPadding(0, Ui.px(4), 0, 0);
                warnBox.addView(t);
            }
        }

        // ---------- 逐小时 ----------
        WeatherHourlyView hourly = new WeatherHourlyView(c);
        hourly.setData(w.hours, night, kind, w.sunrise, w.sunset);
        if (hourly.count() > 0) {
            sectionTitle(c, root, "逐小时", Ui.px(12));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(80));
            hlp.topMargin = Ui.px(6);
            root.addView(hourly, hlp);
        }

        // ---------- 未来三日 ----------
        if (w.days != null && !w.days.isEmpty()) {
            sectionTitle(c, root, "未来三天", Ui.px(10));
            LinearLayout days = new LinearLayout(c);
            days.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(112));
            dlp.topMargin = Ui.px(6);
            root.addView(days, dlp);
            int n = Math.min(3, w.days.size());
            for (int i = 0; i < n; i++) {
                WeatherState.Day d = w.days.get(i);
                LinearLayout card = new LinearLayout(c);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(Gravity.CENTER);
                card.setPadding(Ui.px(12), Ui.px(7), Ui.px(12), Ui.px(5));
                card.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(16)));
                LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (i > 0) clp2.leftMargin = Ui.px(10);
                days.addView(card, clp2);

                TextView day = new TextView(c);
                day.setText(nz(d.day, i == 0 ? "今天" : i == 1 ? "明天" : "—"));
                Design.type(day, 16f, Theme.inkSecondary(), Design.medium(), 0f);
                day.setGravity(Gravity.CENTER);
                card.addView(day, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                WeatherIconView di = new WeatherIconView(c);
                di.set("", d.weather, false);
                LinearLayout.LayoutParams dilp = new LinearLayout.LayoutParams(Ui.px(30), Ui.px(30));
                dilp.topMargin = Ui.px(4);
                dilp.gravity = Gravity.CENTER_HORIZONTAL;
                card.addView(di, dilp);

                String label = d.condTxt == null || d.condTxt.isEmpty()
                        ? WeatherVisuals.codeLabel(d.weather) : d.condTxt;
                if (d.pop >= 0) label = label.isEmpty() ? "降水 " + d.pop + "%"
                        : label + " · 降水 " + d.pop + "%";
                String rangeText = "↑" + d.maxTmp + "°  ↓" + d.minTmp + "°";

                TextView detail = new TextView(c);
                android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
                if (!label.isEmpty()) {
                    int a = sb.length();
                    sb.append(label);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(Theme.inkTertiary()),
                            a, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    // 16px 下「现象 · 降水」与高低温挤不进同一行：拆成上下两行，各自完整
                    sb.append("\n");
                }
                int b = sb.length();
                sb.append(rangeText);
                sb.setSpan(new android.text.style.ForegroundColorSpan(Theme.ink()),
                        b, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                detail.setText(sb);
                detail.setTextSize(16f * Ui.scale);
                detail.setTypeface(Design.regular());
                detail.setIncludeFontPadding(false);
                detail.setGravity(Gravity.CENTER);
                detail.setMaxLines(2);
                detail.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(detail, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }

        GlassDialog.content(c, scroll, 1120, 650);
    }

    private static void sectionTitle(Context c, LinearLayout root, String text, int topMargin) {
        TextView title = new TextView(c);
        title.setText(text);
        Design.type(title, 16f, Theme.inkTertiary(), Design.medium(), 0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        root.addView(title, lp);
    }

    private static LinearLayout metric(Context c, String label, String value, int valueColor) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Ui.px(16), Ui.px(10), Ui.px(14), Ui.px(10));
        box.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(16)));

        TextView l = new TextView(c);
        l.setText(label);
        Design.label(l, 16f, Theme.inkTertiary());
        box.addView(l);

        TextView v = new TextView(c);
        v.setText(value);
        Design.type(v, 18f, valueColor, Design.medium(), 0f);
        v.setMaxLines(1);
        v.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.px(2);
        box.addView(v, lp);
        return box;
    }

    private static LinearLayout.LayoutParams weighted(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
        lp.leftMargin = Ui.px(10);
        return lp;
    }

    private static LinearLayout.LayoutParams firstOrWeighted(int index) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        if (index > 0) lp.leftMargin = Ui.px(10);
        return lp;
    }

    private static LinearLayout pill(Context c, int bg) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Ui.px(8), Ui.px(4), Ui.px(10), Ui.px(4));
        box.setBackground(Design.roundRect(bg, Ui.px(11)));
        return box;
    }

    private static String nz(String s, String def) {
        return s == null || s.isEmpty() ? def : s;
    }

    private WeatherDetailPanel() {}
}

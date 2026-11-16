package com.janeluo.launcher.widget;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.ConnectivityState;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 顶部状态栏（2026-11-10 v4，48px 高、1820 宽）常驻 chrome。
 *
 * v3（64px）在 1920×720 短屏上仍显厚重，且「电量 / 总里程」属于低频信息，
 * 却占了仪表带最贵的两格。v4 的判断：
 *   - 状态栏只回答「现在几点、还能跑多远、什么档、什么天气、连没连网」；
 *   - 电量与总里程交给能耗卡 / 车况卡，顶栏不再重复；
 *   - Wi-Fi / 蓝牙 / 蜂窝信号是「这台车机能不能联网」的一眼信息，必须常驻。
 *
 * 三区布局（左右等权、中区固定宽 → 车辆读数永远在屏幕正中，不随两侧内容漂移）：
 *   左：32 Light 时间 + AM/PM + 发丝 + 日期
 *   中：续航 / 档位（内联标签 + 24 Light 数值）
 *   右：天气 / 演示标识 / 连接胶囊（信号格+制式、Wi-Fi、蓝牙）/ 账户
 * 无卡片底、无整条按压缩放；连接胶囊整体是一个热区（→ 控制中心），不做 24px 小图标点按。
 */
public class StatusRailWidget extends WidgetCard {
    private TextView time, period, date;
    private TextView rangeVal, rangeUnit, gearVal;
    private TextView weatherTemp, weatherTxt, weatherCity;
    private TextView demoText, signalType;
    private IconView btIcon, profileIcon;
    private WifiBars wifiIcon;
    private WeatherIconView weatherIcon;
    private SignalBars signalBars;
    private LinearLayout metrics, signalBox, connectivity, weatherBox, demoChipView;
    private View profile, pullBar, chromeScrim;
    private final List<TextView> labelViews = new ArrayList<>();
    private final List<View> hairlines = new ArrayList<>();

    public StatusRailWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        // 整条状态栏就是下拉把手（v5）：空白区也要吃下 DOWN，才能在空处起手的下滑也生效
        setClickable(true);

        // 顶部 scrim：只覆盖状态轨自身，保证任意壁纸上的时间/读数对比；不拦截触摸。
        chromeScrim = new View(c);
        content.addView(chromeScrim, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(Ui.px(4), 0, Ui.px(2), 0);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---------- 左区（等权）：时间 + 日期 ----------
        LinearLayout leftZone = new LinearLayout(c);
        leftZone.setOrientation(LinearLayout.HORIZONTAL);
        leftZone.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        root.addView(leftZone, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        LinearLayout anchor = new LinearLayout(c);
        anchor.setOrientation(LinearLayout.HORIZONTAL);
        anchor.setGravity(Gravity.BOTTOM);
        leftZone.addView(anchor, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        time = new TextView(c);
        Design.number(time, Design.T_RAIL, Theme.wallpaperInk());
        time.setLetterSpacing(-0.035f);
        time.setFontFeatureSettings("tnum");   // 等宽数字：分钟跳动不抖位
        anchor.addView(time);

        period = new TextView(c);
        Design.label(period, Design.T_MICRO, Theme.wallpaperInkTertiary());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Ui.px(4);
        plp.bottomMargin = Ui.px(5);
        anchor.addView(period, plp);

        View anchorHair = divider(c);
        LinearLayout.LayoutParams ahlp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.px(1)), Ui.px(16));
        ahlp.leftMargin = Ui.px(14);
        ahlp.rightMargin = Ui.px(14);
        ahlp.bottomMargin = Ui.px(8);
        anchor.addView(anchorHair, ahlp);

        date = new TextView(c);
        Design.body(date, Design.T_MICRO, Theme.wallpaperInkSecondary());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dlp.bottomMargin = Ui.px(5);
        anchor.addView(date, dlp);
        anchor.setMinimumHeight(Ui.dp(48));
        anchor.setOnClickListener(v -> DataHub.get().sys().openTimeSettings((Activity) getContext()));
        Design.press(anchor, 0.97f);

        // ---------- 天气：与时间/日期同组（参考原车 ClockWeatherWidget 的「时间旁读天气」） ----------
        View weatherHair = divider(c);
        LinearLayout.LayoutParams whlp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.px(1)), Ui.px(16));
        whlp.leftMargin = Ui.px(16);
        whlp.rightMargin = Ui.px(13);
        leftZone.addView(weatherHair, whlp);

        weatherBox = new LinearLayout(c);
        weatherBox.setOrientation(LinearLayout.HORIZONTAL);
        weatherBox.setGravity(Gravity.CENTER_VERTICAL);
        weatherBox.setPadding(0, Ui.px(8), Ui.px(4), Ui.px(8));
        leftZone.addView(weatherBox, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        weatherIcon = new WeatherIconView(c);
        weatherBox.addView(weatherIcon, new LinearLayout.LayoutParams(Ui.px(24), Ui.px(24)));

        weatherTemp = new TextView(c);
        Design.number(weatherTemp, Design.T_BODY, Theme.wallpaperInk());
        weatherTemp.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams wtlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        wtlp.leftMargin = Ui.px(6);
        weatherBox.addView(weatherTemp, wtlp);

        weatherTxt = new TextView(c);
        Design.body(weatherTxt, Design.T_MICRO, Theme.wallpaperInkSecondary());
        LinearLayout.LayoutParams wtxtlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        wtxtlp.leftMargin = Ui.px(6);
        weatherBox.addView(weatherTxt, wtxtlp);

        weatherCity = new TextView(c);
        Design.body(weatherCity, Design.T_MICRO, Theme.wallpaperInkTertiary());
        LinearLayout.LayoutParams wclp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        wclp.leftMargin = Ui.px(6);
        weatherBox.addView(weatherCity, wclp);
        weatherBox.setMinimumHeight(Ui.dp(48));
        weatherBox.setOnClickListener(v -> WeatherDetailPanel.show(getContext(), DataHub.get().weather));
        Design.press(weatherBox, 0.96f);

        // ---------- 中区（固定宽）：续航 / 档位 ----------
        metrics = new LinearLayout(c);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        metrics.setGravity(Gravity.CENTER_VERTICAL);
        metrics.setMinimumHeight(Ui.dp(48));
        root.addView(metrics, new LinearLayout.LayoutParams(
                Ui.px(420), LayoutParams.MATCH_PARENT));

        LinearLayout mRange = metric(c, "续航");
        LinearLayout rangeRow = new LinearLayout(c);
        rangeRow.setOrientation(LinearLayout.HORIZONTAL);
        rangeRow.setGravity(Gravity.CENTER_VERTICAL);
        mRange.addView(rangeRow);
        rangeVal = value(rangeRow);
        rangeUnit = unit(rangeRow, "km");
        metrics.addView(mRange, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        metrics.addView(divider(c), dividerLp());

        LinearLayout mGear = metric(c, "档位");
        LinearLayout gearRow = new LinearLayout(c);
        gearRow.setOrientation(LinearLayout.HORIZONTAL);
        gearRow.setGravity(Gravity.CENTER_VERTICAL);
        mGear.addView(gearRow);
        gearVal = value(gearRow);
        metrics.addView(mGear, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        metrics.setOnClickListener(v -> openVehicle());
        Design.press(metrics, 0.985f);

        // ---------- 右区（等权，右对齐）：演示 / 连接 / 账户 ----------
        LinearLayout rightZone = new LinearLayout(c);
        rightZone.setOrientation(LinearLayout.HORIZONTAL);
        rightZone.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        root.addView(rightZone, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        demoChip(c, rightZone);

        connectivity = new LinearLayout(c);
        connectivity.setOrientation(LinearLayout.HORIZONTAL);
        connectivity.setGravity(Gravity.CENTER_VERTICAL);
        connectivity.setPadding(Ui.px(10), 0, Ui.px(10), 0);
        connectivity.setBackground(Design.ripple(
                Design.roundRect(Theme.wallpaperChipBg(), Ui.px(18)), Ui.px(18), 0x1FFFFFFF));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(48));
        clp.leftMargin = Ui.px(0);
        rightZone.addView(connectivity, clp);
        connectivity.setOnClickListener(v -> {
            if (getContext() instanceof HomeActivity) ((HomeActivity) getContext()).showControlCenter();
        });
        Design.press(connectivity, 0.94f);

        // 信号格 + 制式（无蜂窝能力时整块隐藏）
        signalBox = new LinearLayout(c);
        signalBox.setOrientation(LinearLayout.HORIZONTAL);
        signalBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
        sblp.rightMargin = Ui.px(8);
        connectivity.addView(signalBox, sblp);

        signalBars = new SignalBars(c);
        signalBox.addView(signalBars, new LinearLayout.LayoutParams(Ui.px(20), Ui.px(18)));

        signalType = new TextView(c);
        Design.label(signalType, Design.T_MICRO, Theme.wallpaperInkTertiary());
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = Ui.px(3);
        signalBox.addView(signalType, stlp);

        // Wi-Fi
        FrameLayout wifiWrap = new FrameLayout(c);
        wifiWrap.setPadding(Ui.px(3), 0, Ui.px(3), 0);
        connectivity.addView(wifiWrap, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        wifiIcon = new WifiBars(c);
        wifiWrap.addView(wifiIcon, new FrameLayout.LayoutParams(
                Ui.px(20), Ui.px(20), Gravity.CENTER));

        // 蓝牙
        FrameLayout btnWrap = new FrameLayout(c);
        btnWrap.setPadding(Ui.px(3), 0, Ui.px(1), 0);
        connectivity.addView(btnWrap, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        btIcon = new IconView(c);
        btIcon.icon(Icons.BT).stroke(1.7f).color(Theme.wallpaperInkTertiary());
        btnWrap.addView(btIcon, new FrameLayout.LayoutParams(
                Ui.px(20), Ui.px(20), Gravity.CENTER));

        profile = new FrameLayout(c);
        profile.setBackground(Design.ripple(
                Design.roundRect(Theme.wallpaperChipBgStrong(), Ui.px(24)), Ui.px(24), 0x22FFFFFF));
        profileIcon = new IconView(c);
        profileIcon.icon(Icons.PROFILE).stroke(1.6f).color(Theme.wallpaperInkSecondary());
        ((FrameLayout) profile).addView(profileIcon, new FrameLayout.LayoutParams(
                Ui.px(20), Ui.px(20), Gravity.CENTER));
        LinearLayout.LayoutParams pfLp = new LinearLayout.LayoutParams(Ui.px(48), Ui.px(48));
        pfLp.leftMargin = Ui.px(12);
        rightZone.addView(profile, pfLp);
        profile.setContentDescription("设置");
        profile.setOnClickListener(v -> {
            if (getContext() instanceof HomeActivity) ((HomeActivity) getContext()).showSettingsMenu();
        });
        Design.press(profile, 0.92f);

        // ---------- 原车同款下拉小横条（SystemUI pull_icon：70×4，屏幕正中） ----------
        // 原车把手位置在 80px 状态栏的 y39..43；我们的状态栏贴顶到 y10..58，
        // 对位到栏内顶部 y13..17；热区 240×14（y10..24）刚好在续航/档位字形上沿之上，
        // 不会抢走车辆读数的点击。
        FrameLayout handle = new FrameLayout(c);
        // 纯视觉把手：点击由整条状态栏接管，避免 24px 高的“小热区”不达 48dp。
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        pullBar = new View(c);
        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                Ui.px(56), Ui.px(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        barLp.topMargin = Ui.px(3);
        handle.addView(pullBar, barLp);
        content.addView(handle, new FrameLayout.LayoutParams(
                Ui.px(240), Ui.px(24), Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // 状态栏空白区点击也可拉面板（原车是整条 80px 状态栏做手势区）
        setOnClickListener(v -> openTopPanel());

        showContent();
        applyChrome();
        render();
    }

    /** 下拉面板入口（系统通知栏 / 控制中心，跟随设置）。 */
    private void openTopPanel() {
        if (getContext() instanceof HomeActivity) ((HomeActivity) getContext()).openTopPanel();
    }

    /** 演示标识：收在连接胶囊左侧，小到不抢戏，但一眼能看出数据是模拟的。 */
    private void demoChip(Context c, LinearLayout parent) {
        LinearLayout chip = new LinearLayout(c);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(Ui.px(7), Ui.px(3), Ui.px(7), Ui.px(3));
        chip.setBackground(Design.roundRect(0x33FFC46B, Ui.px(9)));
        View dot = new View(c);
        dot.setBackground(Design.roundRect(Theme.warn(), Ui.px(2f)));
        LinearLayout.LayoutParams ddlp = new LinearLayout.LayoutParams(Ui.px(4), Ui.px(4));
        ddlp.rightMargin = Ui.px(4);
        chip.addView(dot, ddlp);
        demoText = new TextView(c);
        demoText.setText("演示");
        Design.label(demoText, Design.T_MICRO, Theme.warn());
        chip.addView(demoText);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.px(10);
        chip.setVisibility(GONE);
        parent.addView(chip, lp);
        demoChipView = chip;
    }

    private View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.wallpaperBorder());
        hairlines.add(v);
        return v;
    }

    private LinearLayout.LayoutParams dividerLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.px(1)), Ui.px(16));
        lp.leftMargin = Ui.px(12);
        lp.rightMargin = Ui.px(12);
        return lp;
    }

    /** 内联标签（11 Medium，三等分灰）+ 右侧数值容器。 */
    private LinearLayout metric(Context c, String label) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);
        TextView l = new TextView(c);
        l.setText(label);
        Design.label(l, Design.T_MICRO, Theme.wallpaperInkTertiary());
        labelViews.add(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.px(7);
        box.addView(l, lp);
        return box;
    }

    private TextView value(LinearLayout row) {
        TextView v = new TextView(getContext());
        Design.number(v, 26f, Theme.wallpaperInk());
        v.setFontFeatureSettings("tnum");
        row.addView(v);
        return v;
    }

    private TextView unit(LinearLayout row, String u) {
        TextView v = new TextView(getContext());
        v.setText(u);
        Design.label(v, Design.T_MICRO, Theme.wallpaperInkSecondary());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(3);
        lp.bottomMargin = Ui.px(2);
        row.addView(v, lp);
        return v;
    }

    /**
     * 整条状态栏下滑 = 下拉面板（系统通知栏 / 控制中心，跟随设置）。
     * 手机式交互：不必瞄准一个 6px 的小胶囊；起手在任意空白处都有效。
     * 向下超过 20px 且以纵向为主才触发，避免误伤横向滑动与图标点击。
     */
    private float downX, downY;
    private boolean pulling;

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (getContext() instanceof HomeActivity) {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    pulling = false;
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (pulling) return true;
                    float dy = ev.getY() - downY;
                    if (dy > Ui.px(20) && Math.abs(ev.getX() - downX) < dy) {
                        pulling = true;
                        // 先给子 View 发 CANCEL，清掉按压态/涟漪，再拉面板
                        android.view.MotionEvent cancel = android.view.MotionEvent.obtain(ev);
                        cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        openTopPanel();
                        return true;
                    }
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (pulling) {
                        pulling = false;
                        return true;
                    }
                    break;
                default:
                    break;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.VEHICLE_CAR_STATE, EventConstant.VEHICLE_POWER_STATE,
                EventConstant.WEATHER_INFO, EventConstant.WEATHER_HOUR,
                EventConstant.SETTING_BT_STATE, EventConstant.SETTING_WLAN_STATE};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override public void onThemeChanged() {
        applyChrome();
        render();
    }

    @Override protected boolean drawsSurface() { return false; }

    /** 状态栏是常驻 chrome，不做整条缩放反馈。 */
    @Override protected boolean pressFeedback() { return false; }

    @Override protected String emptyText() { return ""; }

    /** 演示标识收进状态栏内部，避免默认角标盖住右侧连接区。 */
    @Override public void setDemoBadge(boolean on) {
        if (demoChipView != null) demoChipView.setVisibility(on ? VISIBLE : GONE);
    }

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
        anchorDesc();

        VehicleState v = DataHub.get().vehicle;
        boolean data = DataHub.get().carAvailable() || demoActive();
        rangeVal.setAlpha(data ? 1f : 0.55f);
        rangeUnit.setAlpha(data ? 1f : 0.55f);
        gearVal.setAlpha(data ? 1f : 0.55f);

        if (v.remainValid && v.remain_odometer > 0) {
            rangeVal.setText(String.valueOf(v.remain_odometer));
            rangeUnit.setVisibility(VISIBLE);
        } else if (v.evRangeValid || v.fuelRangeValid) {
            int total = (v.evRangeValid ? v.electric_mode_remain_odometer : 0)
                    + (v.fuelRangeValid ? v.fuel_mode_remain_odometer : 0);
            rangeVal.setText(String.valueOf(total));
            rangeUnit.setVisibility(VISIBLE);
        } else {
            rangeVal.setText("—");
            rangeUnit.setVisibility(VISIBLE);
        }

        gearVal.setText(v.gearValid && v.gear_status != null && !v.gear_status.isEmpty()
                ? v.gear_status : "—");
        metrics.setContentDescription("续航 " + rangeVal.getText() + " 公里，档位 " + gearVal.getText());

        WeatherState w = DataHub.get().weather;
        String cond = w.weatherTxt;
        if (cond == null || cond.isEmpty()) cond = WeatherVisuals.codeLabel(w.weather);
        if (w.hasData) {
            weatherIcon.set(cond, w.weather, WeatherVisuals.isNight(w.sunrise, w.sunset));
            weatherTemp.setText(w.currentTmp + "°");
            weatherTxt.setText(cond);
            weatherCity.setText(w.cityName);
            weatherBox.setAlpha(1f);
        } else {
            weatherIcon.set("", -1);
            weatherTemp.setText("—");
            weatherTxt.setText("天气");
            weatherCity.setText("");
            weatherBox.setAlpha(0.55f);
        }
        weatherBox.setContentDescription(w.hasData
                ? "天气 " + w.currentTmp + "度 " + cond + " " + w.cityName
                : "天气暂无数据");

        renderConnectivity(v);

        setDemoBadge(demoActive());

        // 主题热切换
        time.setTextColor(Theme.wallpaperInk());
        period.setTextColor(Theme.wallpaperInkTertiary());
        date.setTextColor(Theme.wallpaperInkSecondary());
        rangeVal.setTextColor(Theme.wallpaperInk());
        rangeUnit.setTextColor(Theme.wallpaperInkSecondary());
        gearVal.setTextColor(Theme.wallpaperInk());
        weatherTemp.setTextColor(Theme.wallpaperInk());
        weatherTxt.setTextColor(Theme.wallpaperInkSecondary());
        weatherCity.setTextColor(Theme.wallpaperInkTertiary());
        signalType.setTextColor(Theme.wallpaperInkTertiary());
        for (TextView l : labelViews) l.setTextColor(Theme.wallpaperInkTertiary());
        for (View h : hairlines) h.setBackgroundColor(Theme.wallpaperBorder());
        profileIcon.color(Theme.wallpaperInkSecondary());
        demoText.setTextColor(Theme.warn());
        signalBars.invalidate();
    }

    /** 只在主题切换时重建的水波纹底：避免每分钟时间 tick 都新分配 Drawable。 */
    private void applyChrome() {
        if (chromeScrim != null) {
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{Theme.scrimTop(), Design.alpha(Theme.scrimTop(), 0x08)});
            chromeScrim.setBackground(g);
        }
        profile.setBackground(Design.ripple(
                Design.roundRect(Theme.wallpaperChipBgStrong(), Ui.px(20)), Ui.px(20), 0x22FFFFFF));
        connectivity.setBackground(Design.ripple(
                Design.roundRect(Theme.wallpaperChipBg(), Ui.px(18)), Ui.px(18), 0x1FFFFFFF));
        if (pullBar != null) {
            pullBar.setBackground(Design.roundRect(Design.alpha(Theme.wallpaperInk(), 0x59), Ui.px(2)));
        }
    }

    /** 连接胶囊：信号格 / 制式、Wi-Fi、蓝牙三态（连接 / 开 / 关）。 */
    private void renderConnectivity(VehicleState v) {
        ConnectivityState cn = DataHub.get().connectivity;

        boolean useMobile = cn.mobileAvailable;
        signalBox.setVisibility(useMobile ? VISIBLE : GONE);
        if (useMobile) {
            boolean known = cn.mobileLevel >= 0;
            signalBars.setVisibility(known ? VISIBLE : GONE);
            if (known) signalBars.setLevel(cn.mobileLevel);
            String type = cn.mobileType == null ? "" : cn.mobileType;
            signalType.setText(type);
            signalType.setVisibility(type.isEmpty() ? GONE : VISIBLE);
        }

        int on = Theme.wallpaperInkSecondary();
        int off = Design.alpha(Theme.wallpaperInkTertiary(), 0x66);
        wifiIcon.set(cn.wifiLevel, cn.wifiConnected, cn.wifiEnabled);
        // 蓝牙高亮只代表「手机电话链路」；仅 A2DP 音箱连接时保持普通开启色。
        boolean btOn = cn.btPhoneConnected || v.bt_connected;
        btIcon.color(btOn ? Theme.accent() : cn.btEnabled ? on : off);

        StringBuilder d = new StringBuilder("连接状态：");
        boolean first = true;
        if (useMobile) {
            d.append(cn.mobileType.isEmpty() ? "移动网络" : cn.mobileType);
            if (cn.mobileLevel >= 0) d.append("信号").append(cn.mobileLevel).append("格");
            first = false;
        }
        d.append(first ? "" : "，")
                .append("Wi-Fi ").append(cn.wifiConnected ? "已连接" : cn.wifiEnabled ? "已开启" : "已关闭");
        d.append("，蓝牙 ").append(btOn ? "已连接" : cn.btEnabled ? "已开启" : "已关闭");
        connectivity.setContentDescription(d.toString());
    }

    private void anchorDesc() {
        View anchor = time.getParent() instanceof View ? (View) time.getParent() : time;
        anchor.setContentDescription(time.getText() + " " + date.getText());
    }

    private void openVehicle() {
        try {
            android.content.Intent it = android.content.Intent.parseUri("gwm://vehicle", 0);
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(it);
        } catch (Throwable ignored) {
            android.widget.Toast.makeText(getContext(), "车辆设置未响应",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Wi-Fi 三弧 + 圆点：连接时按 RSSI 点亮 1..3 条弧，未连接时整只图标降为暗色。
     * 比「一个不变的白 wifi」多一层信息：信号弱时弧数少，一眼能判断该不该换热点。
     */
    static final class WifiBars extends View {
        private int level;
        private boolean connected, enabled;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();

        WifiBars(Context c) { super(c); }

        void set(int level, boolean connected, boolean enabled) {
            this.level = Math.max(0, Math.min(4, level));
            this.connected = connected;
            this.enabled = enabled;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight()) / 24f;
            int strong = Theme.wallpaperInk();
            int idle = Theme.wallpaperInkSecondary();
            int color = connected ? strong : enabled ? idle
                    : Design.alpha(Theme.wallpaperInkTertiary(), 0x66);
            int dim = Design.alpha(color, 0x3D);
            int active = connected ? Math.max(1, Math.min(3, level)) : 0;

            canvas.save();
            canvas.translate((getWidth() - 24 * s) / 2f, (getHeight() - 24 * s) / 2f);
            canvas.scale(s, s);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            paint.setColor(active >= 3 ? color : dim);
            path.reset();
            path.moveTo(3f, 9.2f);
            path.cubicTo(8f, 4.4f, 16f, 4.4f, 21f, 9.2f);
            canvas.drawPath(path, paint);

            paint.setColor(active >= 2 ? color : dim);
            path.reset();
            path.moveTo(6f, 12.8f);
            path.cubicTo(9.6f, 9.4f, 14.4f, 9.4f, 18f, 12.8f);
            canvas.drawPath(path, paint);

            paint.setColor(active >= 1 ? color : dim);
            path.reset();
            path.moveTo(9.2f, 16.2f);
            path.cubicTo(10.9f, 14.6f, 13.1f, 14.6f, 14.8f, 16.2f);
            canvas.drawPath(path, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(connected || enabled ? color : dim);
            canvas.drawCircle(12f, 19.4f, 1.35f, paint);
            canvas.restore();
        }
    }

    /** 4 格信号：圆角柱状，活动格主字色、静默格 22% —— 0 格也读得懂「没服务」。 */
    static final class SignalBars extends View {
        private static final float[] H = {5f, 8f, 11f, 14f};
        private int level;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        SignalBars(Context c) { super(c); }

        void setLevel(int l) {
            level = Math.max(0, Math.min(4, l));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float barW = Math.max(2f, Ui.px(3.2f));
            float gap = Math.max(1.5f, Ui.px(2.2f));
            float total = 4 * barW + 3 * gap;
            float x = (getWidth() - total) / 2f;
            float bottom = getHeight() - (getHeight() - Ui.px(14)) / 2f;
            int active = Theme.wallpaperInk();
            int idle = Design.alpha(active, 0x38);
            for (int i = 0; i < 4; i++) {
                float h = Ui.px(H[i]);
                paint.setColor(i < level ? active : idle);
                r.set(x, bottom - h, x + barW, bottom);
                canvas.drawRoundRect(r, barW / 2f, barW / 2f, paint);
                x += barW + gap;
            }
        }
    }
}

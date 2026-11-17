package com.janeluo.launcher.ui.control;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.ConnectivityState;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.OffroadState;
import com.janeluo.launcher.data.VehicleSettingState;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.data.adapter.CarVolumeClient;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.OverlayAnim;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WeatherIconView;
import com.janeluo.launcher.widget.WeatherVisuals;

/**
 * 顶部下拉控制中心（2026-11-17 v6.1 重构）。
 *
 * 布局：全屏 scrim + 1820 宽玻璃面板（左右 50 轴线），三列：
 *  左：蓝牙/Wi-Fi/静音/主题 + 壁纸/编辑/设置/应用；
 *  中：亮度/音量滑杆；
 *  右：原车车辆设置——驾驶模式 / 方向盘力度 / 座椅记忆（保存+切换）。
 *
 * 车控全部走 AptivCarSettingFunction（57/58/155/156），以轮询回读为准；
 * 不用写入值伪造成功。主题切换时就地重建面板，不重建 Activity。
 */
public class ControlCenterView extends FrameLayout
        implements EventCenter.EventInterface, OverlayAnim.Transition {

    private final HomeActivity home;
    private final CarVolumeClient volumeClient;
    private final Handler main = new Handler(Looper.getMainLooper());

    private View scrim;
    private LinearLayout panel;
    private boolean entered;
    private boolean attached;
    private boolean brightnessFallback;
    private int brightnessFallbackPct = -1;
    private int lastVolumePct = -1;
    /** 用户刚改过音量：1.5s 内不回读，避免车机音量服务延迟把滑杆拉回 */
    private long volumeHoldUntil;
    private int volumeHoldPct = -1;

    // 头部
    private TextView time, period, date, demoText;
    private WeatherIconView weatherIcon;
    private TextView weatherTemp, weatherTxt, weatherCity;
    private LinearLayout vehicleMetrics;
    private TextView vehicleNote;
    private TextView rangeVal, rangeUnit, gearVal;

    // 快捷开关 / 入口
    private CcTile btTile, wifiTile, muteTile, themeTile;
    private CcTile wallpaperTile, editTile, settingsTile, appsTile;

    // 声音与显示
    private CcSlider brightness, volume;
    private TextView brightnessVal, volumeVal, brightnessNote;

    // 车辆控制
    private CcSegments driveSegments, epsSegments;
    private TextView driveCurrent, epsCurrent;
    private LinearLayout seatRow, seatNote;
    private TextView seatNoteText;
    private final SeatSlot[] seatSlots = new SeatSlot[3];

    private static final class SeatSlot {
        LinearLayout card;
        LinearLayout recall;
        TextView title;
        TextView state;
        TextView save;
    }

    private final Runnable syncTick = new Runnable() {
        @Override public void run() {
            if (!attached) return;
            if (brightness != null && !brightness.isDragging()) {
                int p = readBrightnessPct();
                brightness.setProgress(p);
                brightnessVal.setText(p + "%");
            }
            if (volume != null && !volume.isDragging()) {
                int p = readVolumePct();
                volume.setProgress(p);
                volumeVal.setText(p == 0 ? home.getString(R.string.cc_state_muted) : p + "%");
            }
            renderMute();
            main.postDelayed(this, 1000);
        }
    };

    public ControlCenterView(HomeActivity home) {
        super(home);
        this.home = home;
        this.volumeClient = new CarVolumeClient(home);

        scrim = new View(home);
        scrim.setBackgroundColor(0x99000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> home.closeOverlay());
        scrim.setAlpha(0f);
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        createPanel();
        addView(panel, panelParams());
        renderAll();
    }

    // ---------------- 面板骨架 ----------------

    private FrameLayout.LayoutParams panelParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        lp.leftMargin = Ui.px(50);
        lp.rightMargin = Ui.px(50);
        lp.topMargin = Ui.px(22);
        return lp;
    }

    private void createPanel() {
        panel = new LinearLayout(home);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.px(32), Ui.px(24), Ui.px(32), Ui.px(24));
        panel.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(Design.R_HERO)));
        panel.setElevation(Ui.px(24));
        panel.setClickable(true);
        panel.setAlpha(0f);
        panel.setTranslationY(-Ui.px(24));

        panel.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(64)));
        panel.addView(buildMeta(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(44)));
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = Ui.px(16);
        panel.addView(buildBody(), bodyLp);
    }

    private void rebuildPanel() {
        if (panel == null || panel.getParent() != this) return;
        int index = indexOfChild(panel);
        removeView(panel);
        createPanel();
        addView(panel, index, panelParams());
        panel.setAlpha(1f);
        panel.setTranslationY(0f);
        renderAll();
    }

    private View buildHeader() {
        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(home);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        TextView title = new TextView(home);
        title.setText(R.string.cc_title);
        Design.type(title, Design.T_RAIL, Theme.ink(), Design.medium(), -0.02f);
        titleBox.addView(title);

        TextView sub = new TextView(home);
        sub.setText(R.string.cc_subtitle);
        Design.body(sub, Design.T_MICRO, Theme.inkTertiary());
        titleBox.addView(sub);

        demoText = new TextView(home);
        demoText.setText(R.string.cc_demo);
        Design.label(demoText, Design.T_MICRO, Theme.warn());
        demoText.setGravity(Gravity.CENTER);
        demoText.setPadding(Ui.px(10), Ui.px(4), Ui.px(10), Ui.px(4));
        demoText.setBackground(Design.roundRect(Design.alpha(Theme.warn(), 0x2A), Ui.px(14)));
        demoText.setVisibility(View.GONE);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.rightMargin = Ui.px(14);
        head.addView(demoText, dlp);

        head.addView(iconButton(Icons.SETTINGS, R.string.cc_cd_settings,
                v -> home.showSettingsMenu()), buttonLp(0));
        head.addView(iconButton(Icons.CLOSE, R.string.cc_cd_close,
                v -> home.closeOverlay()), buttonLp(Ui.px(8)));
        return head;
    }

    private LinearLayout.LayoutParams buttonLp(int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.touch(56, 48), Ui.touch(56, 48));
        lp.leftMargin = leftMargin;
        return lp;
    }

    private View iconButton(String icon, int cd, OnClickListener click) {
        FrameLayout btn = new FrameLayout(home);
        int radius = Ui.px(28);
        btn.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), radius), radius,
                Theme.isDark() ? 0x22FFFFFF : 0x14000000));
        IconView iv = new IconView(home);
        iv.icon(icon).stroke(2f).color(Theme.inkSecondary()).iconScale(0.42f);
        btn.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        btn.setOnClickListener(click);
        btn.setContentDescription(home.getString(cd));
        Design.press(btn, 0.94f);
        return btn;
    }

    private View buildMeta() {
        LinearLayout row = new LinearLayout(home);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.px(8), 0, 0);

        LinearLayout clock = new LinearLayout(home);
        clock.setOrientation(LinearLayout.HORIZONTAL);
        clock.setGravity(Gravity.BOTTOM);
        row.addView(clock, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        time = new TextView(home);
        Design.number(time, Design.T_BODY, Theme.ink());
        clock.addView(time);

        period = new TextView(home);
        Design.label(period, Design.T_MICRO, Theme.inkTertiary());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Ui.px(4);
        plp.bottomMargin = Ui.px(3);
        clock.addView(period, plp);

        clock.addView(vDivider(Ui.px(14), Ui.px(14)), dividerLp(12, 12));

        date = new TextView(home);
        Design.body(date, Design.T_MICRO, Theme.inkSecondary());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.bottomMargin = Ui.px(3);
        clock.addView(date, dlp);

        row.addView(vDivider(Ui.px(16), Ui.px(16)), dividerLp(18, 18));

        LinearLayout weatherBox = new LinearLayout(home);
        weatherBox.setOrientation(LinearLayout.HORIZONTAL);
        weatherBox.setGravity(Gravity.CENTER_VERTICAL);
        weatherIcon = new WeatherIconView(home);
        weatherBox.addView(weatherIcon, new LinearLayout.LayoutParams(Ui.px(26), Ui.px(26)));
        weatherTemp = new TextView(home);
        Design.number(weatherTemp, Design.T_BODY, Theme.ink());
        LinearLayout.LayoutParams wtlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wtlp.leftMargin = Ui.px(7);
        weatherBox.addView(weatherTemp, wtlp);
        weatherTxt = new TextView(home);
        Design.body(weatherTxt, Design.T_MICRO, Theme.inkSecondary());
        LinearLayout.LayoutParams wxlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wxlp.leftMargin = Ui.px(7);
        weatherBox.addView(weatherTxt, wxlp);
        weatherCity = new TextView(home);
        Design.body(weatherCity, Design.T_MICRO, Theme.inkTertiary());
        LinearLayout.LayoutParams wclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wclp.leftMargin = Ui.px(7);
        weatherBox.addView(weatherCity, wclp);
        row.addView(weatherBox);

        row.addView(vDivider(Ui.px(16), Ui.px(16)), dividerLp(18, 18));

        vehicleMetrics = new LinearLayout(home);
        vehicleMetrics.setOrientation(LinearLayout.HORIZONTAL);
        vehicleMetrics.setGravity(Gravity.CENTER_VERTICAL);
        rangeVal = metricValue(vehicleMetrics, R.string.cc_range, true);
        vehicleMetrics.addView(vDivider(Ui.px(14), Ui.px(14)), dividerLp(12, 12));
        gearVal = metricValue(vehicleMetrics, R.string.cc_gear, false);

        vehicleNote = new TextView(home);
        vehicleNote.setText(R.string.cc_vehicle_unavailable);
        Design.body(vehicleNote, Design.T_MICRO, Theme.inkTertiary());
        vehicleNote.setVisibility(View.GONE);

        row.addView(vehicleMetrics);
        row.addView(vehicleNote);
        return row;
    }

    private TextView metricValue(LinearLayout parent, int labelRes, boolean withUnit) {
        TextView label = new TextView(home);
        label.setText(labelRes);
        Design.body(label, Design.T_MICRO, Theme.inkTertiary());
        parent.addView(label);

        TextView value = new TextView(home);
        Design.label(value, Design.T_LABEL, Theme.ink());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(6);
        parent.addView(value, lp);

        if (withUnit) {
            rangeUnit = new TextView(home);
            rangeUnit.setText("km");
            Design.body(rangeUnit, Design.T_MICRO, Theme.inkTertiary());
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ulp.leftMargin = Ui.px(3);
            parent.addView(rangeUnit, ulp);
        }
        return value;
    }

    private View buildBody() {
        LinearLayout body = new LinearLayout(home);
        body.setOrientation(LinearLayout.HORIZONTAL);

        body.addView(buildLeftColumn(), new LinearLayout.LayoutParams(
                Ui.px(440), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout middle = buildMiddleColumn();
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                Ui.px(640), ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.px(24);
        body.addView(middle, mlp);

        LinearLayout right = buildRightColumn();
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                Ui.px(628), ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = Ui.px(24);
        body.addView(right, rlp);
        return body;
    }

    private LinearLayout buildLeftColumn() {
        LinearLayout col = new LinearLayout(home);
        col.setOrientation(LinearLayout.VERTICAL);

        col.addView(sectionLabel(R.string.cc_section_quick));

        LinearLayout grid = new LinearLayout(home);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = Ui.px(8);
        col.addView(grid, glp);

        LinearLayout row1 = new LinearLayout(home);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        grid.addView(row1);

        btTile = new CcTile(home, CcTile.Style.TILE);
        btTile.configure(Icons.BT, home.getString(R.string.cc_bt), home.getString(R.string.cc_state_off));
        btTile.setOnClickListener(v -> toggleBluetooth());
        addWeighted(row1, btTile, 0, 0, Ui.touch(92, 48));

        wifiTile = new CcTile(home, CcTile.Style.TILE);
        wifiTile.configure(Icons.WIFI, home.getString(R.string.cc_wifi), home.getString(R.string.cc_state_off));
        wifiTile.setOnClickListener(v -> toggleWifi());
        addWeighted(row1, wifiTile, Ui.px(12), 0, Ui.touch(92, 48));

        LinearLayout row2 = new LinearLayout(home);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = Ui.px(12);
        grid.addView(row2, r2lp);

        muteTile = new CcTile(home, CcTile.Style.TILE);
        muteTile.configure(Icons.VOLUME, home.getString(R.string.cc_mute), home.getString(R.string.cc_state_off));
        muteTile.setOnClickListener(v -> toggleMute());
        addWeighted(row2, muteTile, 0, 0, Ui.touch(92, 48));

        themeTile = new CcTile(home, CcTile.Style.TILE);
        themeTile.configure(Icons.SUN, home.getString(R.string.cc_theme), home.getString(R.string.cc_theme_auto));
        themeTile.setOnClickListener(v -> cycleTheme());
        addWeighted(row2, themeTile, Ui.px(12), 0, Ui.touch(92, 48));

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(20);
        col.addView(sectionLabel(R.string.cc_section_entries), slp);

        LinearLayout actions = new LinearLayout(home);
        actions.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.px(8);
        col.addView(actions, alp);

        LinearLayout ar1 = new LinearLayout(home);
        ar1.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(ar1);
        wallpaperTile = actionTile(Icons.IMAGE, R.string.cc_wallpaper, null, v -> {
            home.closeOverlayNow();
            home.openWallpaperPicker();
        });
        addWeighted(ar1, wallpaperTile, 0, 0, Ui.touch(52, 48));
        editTile = actionTile(Icons.EDIT, R.string.cc_edit, null, v -> {
            home.closeOverlayNow();
            home.tryEnterEdit();
        });
        addWeighted(ar1, editTile, Ui.px(12), 0, Ui.touch(52, 48));

        LinearLayout ar2 = new LinearLayout(home);
        ar2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams ar2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ar2lp.topMargin = Ui.px(10);
        actions.addView(ar2, ar2lp);
        settingsTile = actionTile(Icons.SETTINGS, R.string.cc_settings, null,
                v -> home.showSettingsMenu());
        addWeighted(ar2, settingsTile, 0, 0, Ui.touch(52, 48));
        appsTile = actionTile(Icons.APPS, R.string.cc_apps, null,
                v -> home.showAllApps());
        addWeighted(ar2, appsTile, Ui.px(12), 0, Ui.touch(52, 48));
        return col;
    }

    private LinearLayout buildMiddleColumn() {
        LinearLayout col = new LinearLayout(home);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(sectionLabel(R.string.cc_section_display));

        LinearLayout card = new LinearLayout(home);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.px(20), Ui.px(18), Ui.px(20), Ui.px(18));
        card.setBackground(new SurfaceDrawable(Theme.LEVEL_SUBTLE, Ui.px(Design.R_CARD)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.px(8);
        col.addView(card, clp);

        brightness = new CcSlider(home);
        brightnessVal = new TextView(home);
        card.addView(sliderRow(Icons.SUN, R.string.cc_brightness, brightness, brightnessVal),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(76)));

        brightnessNote = new TextView(home);
        brightnessNote.setText(R.string.cc_brightness_fallback);
        Design.body(brightnessNote, Design.T_MICRO, Theme.warn());
        brightnessNote.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams bnlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(20));
        bnlp.leftMargin = Ui.px(56);
        card.addView(brightnessNote, bnlp);

        card.addView(hDivider(), dividerHp());

        volume = new CcSlider(home);
        volumeVal = new TextView(home);
        card.addView(sliderRow(Icons.VOLUME, R.string.cc_volume, volume, volumeVal),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(76)));

        brightness.setListener((pct, user) -> {
            if (!user) return;
            brightnessVal.setText(pct + "%");
            applyBrightness(pct);
        });
        volume.setListener((pct, user) -> {
            if (!user) return;
            volumeVal.setText(pct == 0 ? home.getString(R.string.cc_state_muted) : pct + "%");
            applyVolume(pct);
            renderMute();
        });

        return col;
    }

    private LinearLayout buildRightColumn() {
        LinearLayout col = new LinearLayout(home);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(sectionLabel(R.string.cc_section_vehicle));

        driveCurrent = new TextView(home);
        driveSegments = new CcSegments(home);
        driveSegments.setOptions(
                new String[]{home.getString(R.string.cc_driving_standard),
                        home.getString(R.string.cc_driving_sport),
                        home.getString(R.string.cc_driving_economic)},
                new int[]{0, 1, 6});
        driveSegments.setOnSelect(value -> {
            LocalStats.bump(getContext(), "cc_driving_mode");
            DataHub.get().vehicleSetting().setDrivingMode(value);
        });
        LinearLayout.LayoutParams drlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drlp.topMargin = Ui.px(8);
        col.addView(segRow(R.string.cc_driving_mode, driveCurrent, driveSegments), drlp);

        epsCurrent = new TextView(home);
        epsSegments = new CcSegments(home);
        epsSegments.setOptions(
                new String[]{home.getString(R.string.cc_eps_light),
                        home.getString(R.string.cc_eps_comfort),
                        home.getString(R.string.cc_eps_sport)},
                new int[]{2, 0, 1});
        epsSegments.setOnSelect(value -> {
            LocalStats.bump(getContext(), "cc_eps_steering");
            DataHub.get().vehicleSetting().setEpsMode(value);
        });
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Ui.px(12);
        col.addView(segRow(R.string.cc_eps, epsCurrent, epsSegments), elp);

        LinearLayout seatHeader = new LinearLayout(home);
        seatHeader.setOrientation(LinearLayout.HORIZONTAL);
        seatHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(22));
        shlp.topMargin = Ui.px(20);
        col.addView(seatHeader, shlp);
        TextView seatTitle = new TextView(home);
        seatTitle.setText(R.string.cc_seat_memory);
        Design.label(seatTitle, Design.T_LABEL, Theme.inkSecondary());
        seatHeader.addView(seatTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView seatHint = new TextView(home);
        seatHint.setText(R.string.cc_seat_memory_driver);
        Design.body(seatHint, Design.T_MICRO, Theme.inkTertiary());
        seatHeader.addView(seatHint);

        seatRow = new LinearLayout(home);
        seatRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = Ui.px(8);
        col.addView(seatRow, srlp);
        for (int i = 0; i < 3; i++) {
            SeatSlot slot = buildSeatSlot(i + 1);
            seatSlots[i] = slot;
            addWeighted(seatRow, slot.card, i == 0 ? 0 : Ui.px(12), 0, Ui.touch(92, 48));
        }

        seatNote = new LinearLayout(home);
        seatNote.setOrientation(LinearLayout.HORIZONTAL);
        seatNote.setGravity(Gravity.CENTER_VERTICAL);
        seatNote.setPadding(Ui.px(16), 0, Ui.px(16), 0);
        seatNote.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(20)));
        seatNoteText = new TextView(home);
        seatNoteText.setText(R.string.cc_seat_memory_unavailable);
        Design.body(seatNoteText, Design.T_MICRO, Theme.inkTertiary());
        seatNote.addView(seatNoteText);
        seatNote.setVisibility(View.GONE);
        LinearLayout.LayoutParams snlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.touch(56, 48));
        snlp.topMargin = Ui.px(8);
        col.addView(seatNote, snlp);
        return col;
    }

    private LinearLayout segRow(int titleRes, TextView current, CcSegments segments) {
        LinearLayout box = new LinearLayout(home);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout labelRow = new LinearLayout(home);
        labelRow.setOrientation(LinearLayout.HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(labelRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(22)));

        TextView title = new TextView(home);
        title.setText(titleRes);
        Design.label(title, Design.T_LABEL, Theme.inkSecondary());
        labelRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Design.body(current, Design.T_MICRO, Theme.inkTertiary());
        current.setGravity(Gravity.END);
        labelRow.addView(current);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.touch(56, 48));
        slp.topMargin = Ui.px(6);
        box.addView(segments, slp);
        return box;
    }

    private SeatSlot buildSeatSlot(int slot) {
        SeatSlot ref = new SeatSlot();

        LinearLayout card = new LinearLayout(home);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(Ui.px(12), 0, Ui.px(10), 0);
        ref.card = card;

        LinearLayout recall = new LinearLayout(home);
        recall.setOrientation(LinearLayout.VERTICAL);
        recall.setGravity(Gravity.CENTER_VERTICAL);
        recall.setClickable(true);
        int ripple = Theme.isDark() ? 0x22FFFFFF : 0x14000000;
        recall.setBackground(Design.ripple(Design.roundRect(0x00000000, Ui.px(16)),
                Ui.px(16), ripple));
        ref.recall = recall;
        card.addView(recall, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        TextView title = new TextView(home);
        title.setText(home.getString(R.string.cc_seat_memory_slot, slot));
        Design.label(title, Design.T_LABEL, Theme.ink());
        ref.title = title;
        recall.addView(title);

        TextView state = new TextView(home);
        state.setText(R.string.cc_seat_memory_recall);
        Design.body(state, Design.T_MICRO, Theme.inkSecondary());
        ref.state = state;
        recall.addView(state);

        TextView save = new TextView(home);
        save.setText(R.string.cc_seat_memory_save);
        Design.label(save, Design.T_LABEL, Theme.accent());
        save.setGravity(Gravity.CENTER);
        save.setBackground(Design.ripple(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(16)),
                Ui.px(16), ripple));
        ref.save = save;
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Ui.px(64), Ui.touch(48, 48));
        slp.leftMargin = Ui.px(8);
        card.addView(save, slp);

        recall.setOnClickListener(v -> {
            LocalStats.bump(getContext(), "cc_seat_memory");
            DataHub.get().vehicleSetting().recallChairMemory(slot);
        });
        save.setOnClickListener(v -> confirmSeatSave(slot));
        Design.press(card, 0.985f);
        return ref;
    }

    private void confirmSeatSave(int slot) {
        GlassDialog.confirm(home,
                home.getString(R.string.cc_seat_save_title),
                home.getString(R.string.cc_seat_save_msg, slot),
                home.getString(R.string.cc_seat_save_ok),
                () -> {
                    LocalStats.bump(getContext(), "cc_seat_memory");
                    DataHub.get().vehicleSetting().saveChairMemory(slot);
                });
    }

    private CcTile actionTile(String icon, int titleRes, String state, OnClickListener click) {
        CcTile tile = new CcTile(home, CcTile.Style.ACTION);
        tile.configure(icon, home.getString(titleRes), state);
        tile.setOnClickListener(click);
        return tile;
    }

    private void addWeighted(LinearLayout parent, View child, int leftMargin,
                             int rightMargin, int height) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, height, 1f);
        lp.leftMargin = leftMargin;
        lp.rightMargin = rightMargin;
        parent.addView(child, lp);
    }

    private TextView sectionLabel(int res) {
        TextView t = new TextView(home);
        t.setText(res);
        Design.label(t, Design.T_LABEL, Theme.ink());
        t.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(22)));
        return t;
    }

    private View sliderRow(String icon, int labelRes, CcSlider slider, TextView value) {
        LinearLayout row = new LinearLayout(home);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout chip = new FrameLayout(home);
        chip.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(22)));
        IconView iv = new IconView(home);
        iv.icon(icon).stroke(1.8f).color(Theme.inkSecondary()).iconScale(0.52f);
        chip.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        row.addView(chip, new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44)));

        TextView label = new TextView(home);
        label.setText(labelRes);
        Design.label(label, Design.T_LABEL, Theme.inkSecondary());
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                Ui.px(76), ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = Ui.px(12);
        row.addView(label, llp);

        row.addView(slider, new LinearLayout.LayoutParams(
                0, Ui.touch(56, 48), 1f));

        Design.number(value, Design.T_BODY, Theme.ink());
        value.setGravity(Gravity.END);
        row.addView(value, new LinearLayout.LayoutParams(
                Ui.px(80), ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private View vDivider(int width, int height) {
        View v = new View(home);
        v.setBackgroundColor(Theme.surfaceBorder());
        v.setLayoutParams(new LinearLayout.LayoutParams(width, height));
        return v;
    }

    private LinearLayout.LayoutParams dividerLp(int left, int right) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.px(1)), Ui.px(16));
        lp.leftMargin = left;
        lp.rightMargin = right;
        return lp;
    }

    private View hDivider() {
        View v = new View(home);
        v.setBackgroundColor(Theme.surfaceBorder());
        return v;
    }

    private LinearLayout.LayoutParams dividerHp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
        lp.leftMargin = Ui.px(56);
        lp.topMargin = Ui.px(6);
        lp.bottomMargin = Ui.px(6);
        return lp;
    }

    // ---------------- 渲染 ----------------

    private void renderAll() {
        renderClock();
        renderStatus();
        renderQuick();
        renderDisplay();
        renderVehicle();
        renderDemo();
    }

    private void renderClock() {
        String now = DataHub.get().sys().nowText();
        int sp = now.lastIndexOf(' ');
        if (sp > 0) {
            time.setText(now.substring(0, sp));
            period.setText(now.substring(sp + 1));
            period.setVisibility(View.VISIBLE);
        } else {
            time.setText(now);
            period.setVisibility(View.GONE);
        }
        date.setText(DataHub.get().sys().dateText());
    }

    private void renderStatus() {
        WeatherState w = DataHub.get().weather;
        if (w.hasData) {
            String cond = w.weatherTxt;
            if (TextUtils.isEmpty(cond)) cond = WeatherVisuals.codeLabel(w.weather);
            weatherIcon.set(cond, w.weather, WeatherVisuals.isNight(w.sunrise, w.sunset));
            weatherTemp.setText(w.currentTmp + "°");
            weatherTxt.setText(cond);
            weatherCity.setText(w.cityName);
        } else {
            weatherIcon.set("", -1);
            weatherTemp.setText("—");
            weatherTxt.setText(R.string.cc_weather);
            weatherCity.setText("");
        }

        VehicleState v = DataHub.get().vehicle;
        boolean hasVehicle = v.hasData || DataHub.get().demoActive();
        vehicleMetrics.setVisibility(hasVehicle ? View.VISIBLE : View.GONE);
        vehicleNote.setVisibility(hasVehicle ? View.GONE : View.VISIBLE);
        if (!hasVehicle) return;

        int range = -1;
        if (v.remainValid && v.remain_odometer > 0) {
            range = v.remain_odometer;
        } else {
            int ev = v.evRangeValid ? v.electric_mode_remain_odometer : 0;
            int fuel = v.fuelRangeValid ? v.fuel_mode_remain_odometer : 0;
            if (ev + fuel > 0) range = ev + fuel;
        }
        rangeVal.setText(range > 0 ? String.valueOf(range) : "—");
        rangeUnit.setVisibility(range > 0 ? View.VISIBLE : View.GONE);

        String gear = v.gearValid && !TextUtils.isEmpty(v.gear_status)
                ? v.gear_status : "—";
        gearVal.setText(gear);
    }

    private void renderQuick() {
        ConnectivityState cn = DataHub.get().connectivity;

        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        if (ba == null) {
            btTile.setActive(false);
            btTile.setStateText(home.getString(R.string.cc_unavailable));
        } else {
            btTile.setEnabledState(true);
            boolean on = cn.btEnabled || ba.isEnabled();
            btTile.setActive(on);
            String state;
            if (cn.btPhoneConnected) {
                state = TextUtils.isEmpty(cn.btDeviceName)
                        ? home.getString(R.string.cc_state_connected) : cn.btDeviceName;
            } else {
                state = home.getString(on ? R.string.cc_state_on : R.string.cc_state_off);
            }
            btTile.setStateText(state);
        }

        WifiManager wm = (WifiManager) home.getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            wifiTile.setActive(false);
            wifiTile.setStateText(home.getString(R.string.cc_unavailable));
        } else {
            wifiTile.setEnabledState(true);
            boolean enabled = cn.wifiEnabled || wm.isWifiEnabled();
            wifiTile.setActive(enabled);
            String state = home.getString(cn.wifiConnected ? R.string.cc_state_connected
                    : enabled ? R.string.cc_state_on : R.string.cc_state_off);
            wifiTile.setStateText(state);
        }

        float dim = DataHub.get().drivingLocked() ? 0.38f : 1f;
        editTile.setDim(dim);

        int theme = Theme.override();
        themeTile.setActive(theme != Theme.MODE_AUTO);
        String themeState;
        if (theme == Theme.MODE_LIGHT) {
            themeState = home.getString(R.string.cc_theme_light);
        } else if (theme == Theme.MODE_DARK) {
            themeState = home.getString(R.string.cc_theme_dark);
        } else {
            themeState = home.getString(R.string.cc_theme_auto) + " · "
                    + home.getString(Theme.isDark() ? R.string.cc_theme_dark : R.string.cc_theme_light);
        }
        themeTile.setStateText(themeState);

        renderMute();
    }

    private void renderMute() {
        if (muteTile == null) return;
        int pct = readVolumePct();
        boolean muted = pct == 0;
        muteTile.setActive(muted);
        muteTile.setStateText(muted
                ? home.getString(R.string.cc_state_muted)
                : home.getString(R.string.cc_volume) + " " + pct + "%");
    }

    private void renderDisplay() {
        int bp = readBrightnessPct();
        brightness.setProgress(bp);
        brightnessVal.setText(bp + "%");
        int vp = readVolumePct();
        volume.setProgress(vp);
        volumeVal.setText(vp == 0 ? home.getString(R.string.cc_state_muted) : vp + "%");
        brightnessNote.setVisibility(brightnessFallback ? View.VISIBLE : View.INVISIBLE);
        renderMute();
    }

    private void renderVehicle() {
        VehicleSettingState vs = DataHub.get().vehicleSetting;
        OffroadState off = DataHub.get().offroad;
        boolean demo = DataHub.get().demoActive();
        boolean ready = vs.available || demo;

        int mode = off.drivingMode;
        String modeText = off.drivingModeValid
                ? VehicleSettingState.driveModeLabel(mode) : "—";
        driveCurrent.setText(home.getString(R.string.cc_driving_mode_current, modeText));
        driveSegments.setSelected(mode);
        boolean drivePending = vs.isPending("driving");
        boolean driveReady = ready && off.drivingModeValid;
        driveSegments.setDim(drivePending ? 0.6f : driveReady ? 1f : 0.3f);
        driveSegments.setEnabledState(driveReady && !drivePending);

        String epsText = vs.epsValid ? VehicleSettingState.epsLabel(vs.epsMode) : "—";
        epsCurrent.setText(vs.epsValid
                ? home.getString(R.string.cc_eps_current, epsText)
                : home.getString(R.string.cc_eps_unavailable));
        epsSegments.setSelected(vs.epsMode);
        boolean epsPending = vs.isPending("eps");
        boolean epsReady = ready && vs.epsValid;
        epsSegments.setDim(epsPending ? 0.6f : epsReady ? 1f : 0.3f);
        epsSegments.setEnabledState(epsReady && !epsPending);

        boolean chairReady = ready && vs.chairSupported;
        seatRow.setVisibility(chairReady ? View.VISIBLE : View.GONE);
        seatNote.setVisibility(chairReady ? View.GONE : View.VISIBLE);
        if (!chairReady) {
            if (seatNoteText != null) {
                seatNoteText.setText(ready
                        ? R.string.cc_seat_memory_unavailable
                        : R.string.cc_vehicle_setting_unavailable);
            }
            return;
        }

        for (int i = 0; i < 3; i++) {
            SeatSlot slot = seatSlots[i];
            if (slot == null) continue;
            int no = i + 1;
            boolean active = vs.chairActiveSlot == no;
            boolean pending = vs.isPending("chair")
                    && (vs.pendingTarget == no || vs.pendingTarget == no + 3);
            int bg = active ? Theme.accentSoft(0x2E) : Theme.chipBg();
            slot.card.setBackground(Design.ripple(
                    Design.roundRect(bg, Ui.px(20)), Ui.px(20),
                    Theme.isDark() ? 0x22FFFFFF : 0x14000000));
            slot.card.setAlpha(pending ? 0.6f : 1f);
            slot.title.setTextColor(active ? Theme.accent() : Theme.ink());
            slot.state.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
            slot.state.setText(pending ? home.getString(R.string.cc_writing)
                    : active ? home.getString(R.string.cc_seat_memory_current)
                    : home.getString(R.string.cc_seat_memory_recall));
            slot.save.setEnabled(!pending);
            slot.save.setAlpha(pending ? 0.5f : 1f);
            slot.recall.setEnabled(!pending);
        }
    }

    private void renderDemo() {
        demoText.setVisibility(DataHub.get().demoActive() ? View.VISIBLE : View.GONE);
    }

    // ---------------- 交互 ----------------

    private void cycleTheme() {
        LocalStats.bump(getContext(), "cc_quick");
        int cur = Theme.override();
        int next = cur == Theme.MODE_AUTO ? Theme.MODE_LIGHT
                : cur == Theme.MODE_LIGHT ? Theme.MODE_DARK : Theme.MODE_AUTO;
        home.setThemeMode(next);
    }

    private void toggleBluetooth() {
        LocalStats.bump(getContext(), "cc_quick");
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        if (ba == null) {
            openSettings(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }
        try {
            if (ba.isEnabled()) ba.disable(); else ba.enable();
            postDelayed(this::renderQuick, 500);
        } catch (Throwable t) {
            openSettings(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        }
    }

    private void toggleWifi() {
        LocalStats.bump(getContext(), "cc_quick");
        try {
            WifiManager wm = (WifiManager) home.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) throw new IllegalStateException("no wifi");
            wm.setWifiEnabled(!wm.isWifiEnabled());
            postDelayed(this::renderQuick, 500);
        } catch (Throwable t) {
            openSettings(new Intent(Settings.ACTION_WIFI_SETTINGS));
        }
    }

    private void toggleMute() {
        LocalStats.bump(getContext(), "cc_quick");
        int cur = readVolumePct();
        if (cur > 0) {
            lastVolumePct = cur;
            applyVolume(0);
        } else {
            applyVolume(lastVolumePct > 0 ? lastVolumePct : 50);
        }
        Design.tick(this);
        renderDisplay();
    }

    private void openSettings(Intent it) {
        try {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            home.closeOverlayNow();
            home.startActivity(it);
        } catch (Throwable t) {
            home.toast(home.getString(R.string.toast_open_failed));
        }
    }

    private void applyBrightness(int pct) {
        brightnessFallbackPct = pct;
        int v = Math.max(1, Math.round(pct * 255f / 100f));
        try {
            Settings.System.putInt(home.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(home.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, v);
            brightnessFallback = false;
            brightnessNote.setVisibility(View.INVISIBLE);
        } catch (Throwable t) {
            brightnessFallback = true;
            brightnessNote.setVisibility(View.VISIBLE);
            try {
                android.view.WindowManager.LayoutParams lp = home.getWindow().getAttributes();
                lp.screenBrightness = Math.max(0.05f, pct / 100f);
                home.getWindow().setAttributes(lp);
            } catch (Throwable ignored) {}
        }
    }

    private void applyVolume(int pct) {
        volumeHoldPct = Math.max(0, Math.min(100, pct));
        volumeHoldUntil = SystemClock.uptimeMillis() + 1500;
        volumeClient.writePct(volumeHoldPct);
    }

    private int readBrightnessPct() {
        // 系统亮度写失败时走窗口亮度兜底，此时不能再读系统值，否则滑杆每秒被拉回
        if (brightnessFallback && brightnessFallbackPct > 0) return brightnessFallbackPct;
        try {
            int b = Settings.System.getInt(home.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 128);
            return Math.max(1, Math.min(100, Math.round(b * 100f / 255f)));
        } catch (Throwable t) {
            return 50;
        }
    }

    private int readVolumePct() {
        // 刚写完的 1.5s 内用本地值：CarAudioService 应用音量是异步的，
        // 立刻回读会拿到旧值，滑杆/静音磁贴会跳回去。
        if (volumeHoldPct >= 0 && SystemClock.uptimeMillis() < volumeHoldUntil) {
            return volumeHoldPct;
        }
        return volumeClient.readPct();
    }

    // ---------------- 生命周期 / 事件 ----------------

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        EventCenter.register(this);
        DataHub.get().connectivity().refresh();
        main.removeCallbacks(syncTick);
        main.postDelayed(syncTick, 1000);
        if (!entered) {
            entered = true;
            post(this::playEnter);
        }
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        EventCenter.unregister(this);
        main.removeCallbacks(syncTick);
        super.onDetachedFromWindow();
    }

    private void playEnter() {
        if (!isAttachedToWindow()) return;
        panel.setAlpha(0f);
        panel.setTranslationY(-Ui.px(24));
        panel.animate().alpha(1f).translationY(0f)
                .setDuration(Design.DUR_SLOW)
                .setInterpolator(Design.easeOut())
                .start();
        scrim.animate().alpha(1f)
                .setDuration(Design.DUR_BASE)
                .start();
    }

    @Override public void animateOut(Runnable end) {
        if (panel != null) {
            panel.animate().alpha(0f).translationY(-Ui.px(18))
                    .setDuration(Design.DUR_BASE)
                    .setInterpolator(Design.easeOut())
                    .withEndAction(end)
                    .start();
        } else if (end != null) {
            end.run();
        }
        if (scrim != null) {
            scrim.animate().alpha(0f).setDuration(120).start();
        }
    }

    @Override public int[] getAcceptIds() {
        return new int[]{
                EventConstant.EVENT_THEME_CHANGE,
                EventConstant.SETTING_BT_STATE,
                EventConstant.SETTING_WLAN_STATE,
                EventConstant.SETTING_CHANGE_STATE,
                EventConstant.VEHICLE_CAR_STATE,
                EventConstant.VEHICLE_POWER_STATE,
                EventConstant.WEATHER_INFO,
                EventConstant.WEATHER_HOUR,
                EventConstant.EVENT_VEHICLE_SETTING,
                EventConstant.EVENT_OFFROAD_STATE,
        };
    }

    @Override public void onReceive(EventCenter.Event e) {
        if (e.id == EventConstant.EVENT_THEME_CHANGE) {
            rebuildPanel();
            return;
        }
        if (e.id == EventConstant.SETTING_CHANGE_STATE) {
            if (e.data instanceof String) {
                String s = (String) e.data;
                if ("time_tick".equals(s) || "time_set".equals(s)
                        || "time_format".equals(s)) {
                    renderClock();
                    return;
                }
            }
            renderQuick();
            renderStatus();
            return;
        }
        if (e.id == EventConstant.SETTING_BT_STATE
                || e.id == EventConstant.SETTING_WLAN_STATE) {
            renderQuick();
            return;
        }
        if (e.id == EventConstant.VEHICLE_CAR_STATE
                || e.id == EventConstant.VEHICLE_POWER_STATE
                || e.id == EventConstant.WEATHER_INFO
                || e.id == EventConstant.WEATHER_HOUR) {
            renderStatus();
            return;
        }
        if (e.id == EventConstant.EVENT_VEHICLE_SETTING
                || e.id == EventConstant.EVENT_OFFROAD_STATE) {
            renderVehicle();
        }
    }
}

package com.janeluo.launcher.ui;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 顶部下拉控制中心（2026-11-09）：亮度 / 音量 / 蓝牙 / Wi-Fi / 静音 + 桌面快捷。
 *
 * 主流座舱（问界/理想/小米）把高频系统控制放在顶部下拉；这里用
 * 「顶部下拉把手 + 全屏玻璃面板」实现，避免与系统状态栏 0-40 手势冲突。
 */
public class ControlCenterView extends FrameLayout {
    private final HomeActivity home;
    private final AudioManager am;
    private final Slider brightness, volume;
    private final TextView brightnessVal, volumeVal, brightnessNote;
    private final Tile btTile, wifiTile, muteTile, settingsTile;
    private boolean brightnessFallback;
    private int lastVolume = -1;

    public ControlCenterView(HomeActivity home) {
        super(home);
        this.home = home;
        this.am = (AudioManager) home.getSystemService(Context.AUDIO_SERVICE);

        View scrim = new View(home);
        scrim.setBackgroundColor(0x99000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> home.closeOverlay());
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout panel = new LinearLayout(home);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.px(26), Ui.px(18), Ui.px(26), Ui.px(18));
        panel.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(28)));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP);
        plp.leftMargin = Ui.px(24);
        plp.rightMargin = Ui.px(24);
        plp.topMargin = Ui.px(8);
        addView(panel, plp);

        // 头部
        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(head, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(64)));
        LinearLayout titleBox = new LinearLayout(home);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(titleBox, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        TextView title = new TextView(home);
        title.setText("控制中心");
        Design.type(title, 26f, Theme.ink(), Design.medium(), 0f);
        titleBox.addView(title);
        TextView sub = new TextView(home);
        sub.setText("声音 · 亮度 · 连接");
        Design.body(sub, 13f, Theme.inkTertiary());
        titleBox.addView(sub);

        FrameLayout close = new FrameLayout(home);
        close.setBackground(Design.ripple(Design.roundRect(0x1AFFFFFF, Ui.px(24)),
                Ui.px(24), 0x22FFFFFF));
        IconView x = new IconView(home);
        x.icon(Icons.CLOSE).stroke(2f).color(Theme.inkSecondary()).iconScale(0.4f);
        close.addView(x, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        close.setOnClickListener(v -> home.closeOverlay());
        Design.press(close, 0.9f);
        head.addView(close, new LinearLayout.LayoutParams(Ui.px(56), Ui.px(56)));

        // 亮度
        brightnessVal = new TextView(home);
        brightness = new Slider(home);
        panel.addView(sliderRow(Icons.SUN, "亮度", brightness, brightnessVal),
                new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(64)));
        brightnessNote = new TextView(home);
        brightnessNote.setText("系统限制：亮度仅本桌面生效");
        Design.body(brightnessNote, 11f, Theme.warn());
        brightnessNote.setVisibility(INVISIBLE);
        LinearLayout.LayoutParams bnlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        bnlp.leftMargin = Ui.px(58);
        panel.addView(brightnessNote, bnlp);

        // 音量
        volumeVal = new TextView(home);
        volume = new Slider(home);
        panel.addView(sliderRow(Icons.VOLUME, "音量", volume, volumeVal),
                new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(64)));

        // 快捷磁贴
        LinearLayout tiles = new LinearLayout(home);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(80));
        tlp.topMargin = Ui.px(8);
        panel.addView(tiles, tlp);
        btTile = tile(home, Icons.BT, "蓝牙", v -> toggleBluetooth());
        wifiTile = tile(home, Icons.WIFI, "Wi-Fi", v -> toggleWifi());
        muteTile = tile(home, Icons.VOLUME, "静音", v -> toggleMute());
        settingsTile = tile(home, Icons.SETTINGS, "设置", v -> {
            home.closeOverlayNow();
            home.showSettingsMenu();
        });
        addTile(tiles, btTile);
        addTile(tiles, wifiTile);
        addTile(tiles, muteTile);
        addTile(tiles, settingsTile);

        // 底部快捷
        LinearLayout quick = new LinearLayout(home);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(60));
        qlp.topMargin = Ui.px(12);
        panel.addView(quick, qlp);
        quick.addView(pill(home, Icons.IMAGE, "更换壁纸", v -> {
            home.closeOverlayNow();
            home.openWallpaperPicker();
        }), new LinearLayout.LayoutParams(0, Ui.px(56), 1f));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, Ui.px(56), 1f);
        elp.leftMargin = Ui.px(12);
        quick.addView(pill(home, Icons.EDIT, "编辑桌面", v -> {
            home.closeOverlayNow();
            home.tryEnterEdit();
        }), elp);

        brightness.setOnProgress(p -> {
            brightnessVal.setText(p + "%");
            applyBrightness(p);
        });
        volume.setOnProgress(p -> {
            volumeVal.setText(p + "%");
            applyVolume(p);
        });

        refresh();
    }

    private View sliderRow(String icon, String label, Slider slider, TextView value) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(4), 0, Ui.px(4), 0);

        FrameLayout chip = new FrameLayout(getContext());
        chip.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(18)));
        IconView iv = new IconView(getContext());
        iv.icon(icon).stroke(1.8f).color(Theme.inkSecondary()).iconScale(0.52f);
        chip.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        row.addView(chip, new LinearLayout.LayoutParams(Ui.px(38), Ui.px(38)));

        TextView t = new TextView(getContext());
        t.setText(label);
        Design.label(t, 14f, Theme.inkTertiary());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                Ui.px(52), LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.px(12);
        row.addView(t, tlp);

        row.addView(slider, new LinearLayout.LayoutParams(0, Ui.px(48), 1f));

        value.setText("--");
        Design.label(value, 14f, Theme.inkSecondary());
        value.setGravity(Gravity.END);
        row.addView(value, new LinearLayout.LayoutParams(
                Ui.px(56), LayoutParams.WRAP_CONTENT));
        return row;
    }

    private Tile tile(Context c, String icon, String label, OnClickListener click) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.px(8), 0, Ui.px(8), 0);
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(1.8f).color(Theme.inkSecondary()).iconScale(0.46f);
        b.addView(iv, new LinearLayout.LayoutParams(Ui.px(22), Ui.px(22)));
        TextView t = new TextView(c);
        t.setText(label);
        Design.label(t, 14f, Theme.inkSecondary());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.px(8);
        b.addView(t, tlp);
        b.setOnClickListener(click);
        Design.press(b, 0.95f);
        return new Tile(b, iv, t);
    }

    private void addTile(LinearLayout parent, Tile tile) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = Ui.px(4);
        lp.rightMargin = Ui.px(4);
        parent.addView(tile.view, lp);
    }

    private View pill(Context c, String icon, String label, OnClickListener click) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(20)),
                Ui.px(20), 0x22FFFFFF));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(1.8f).color(Theme.inkSecondary()).iconScale(0.44f);
        b.addView(iv, new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20)));
        TextView t = new TextView(c);
        t.setText(label);
        Design.label(t, 14f, Theme.ink());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.px(8);
        b.addView(t, tlp);
        b.setOnClickListener(click);
        Design.press(b, 0.96f);
        return b;
    }

    // ---------------- 系统控制 ----------------

    private void applyBrightness(int pct) {
        int v = Math.max(1, Math.round(pct * 255f / 100f));
        try {
            Settings.System.putInt(home.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(home.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, v);
            brightnessFallback = false;
            brightnessNote.setVisibility(INVISIBLE);
        } catch (Throwable t) {
            brightnessFallback = true;
            brightnessNote.setVisibility(VISIBLE);
            try {
                android.view.WindowManager.LayoutParams lp = home.getWindow().getAttributes();
                lp.screenBrightness = Math.max(0.05f, pct / 100f);
                home.getWindow().setAttributes(lp);
            } catch (Throwable ignored) {}
        }
    }

    private void applyVolume(int pct) {
        if (am == null) return;
        try {
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int v = Math.round(pct * max / 100f);
            am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
            if (v > 0) lastVolume = v;
        } catch (Throwable ignored) {}
    }

    private void toggleBluetooth() {
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        if (ba == null) {
            openSettings(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }
        try {
            if (ba.isEnabled()) ba.disable(); else ba.enable();
            postDelayed(this::refresh, 500);
        } catch (Throwable t) {
            openSettings(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        }
    }

    private void toggleWifi() {
        try {
            WifiManager wm = (WifiManager) home.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) throw new IllegalStateException("no wifi");
            wm.setWifiEnabled(!wm.isWifiEnabled());
            postDelayed(this::refresh, 500);
        } catch (Throwable t) {
            openSettings(new Intent(Settings.ACTION_WIFI_SETTINGS));
        }
    }

    private void toggleMute() {
        if (am == null) return;
        try {
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (cur > 0) {
                lastVolume = cur;
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
            } else {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                am.setStreamVolume(AudioManager.STREAM_MUSIC,
                        lastVolume > 0 ? lastVolume : Math.max(1, max / 2), 0);
            }
            refresh();
        } catch (Throwable ignored) {}
    }

    private void openSettings(Intent it) {
        try {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            home.startActivity(it);
            home.closeOverlayNow();
        } catch (Throwable t) {
            home.toast("系统设置不可用");
        }
    }

    private void refresh() {
        // 亮度
        int bPct = 50;
        try {
            int b = Settings.System.getInt(home.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 128);
            bPct = Math.max(1, Math.round(b * 100f / 255f));
        } catch (Throwable ignored) {}
        brightness.setProgress(bPct);
        brightnessVal.setText(bPct + "%");

        // 音量
        int vPct = 0;
        if (am != null) {
            try {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                vPct = max > 0 ? Math.round(cur * 100f / max) : 0;
            } catch (Throwable ignored) {}
        }
        volume.setProgress(vPct);
        volumeVal.setText(vPct + "%");

        boolean bt = false;
        try {
            BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
            bt = ba != null && ba.isEnabled();
        } catch (Throwable ignored) {}
        btTile.setActive(bt);

        boolean wifi = false;
        try {
            WifiManager wm = (WifiManager) home.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            wifi = wm != null && wm.isWifiEnabled();
        } catch (Throwable ignored) {}
        wifiTile.setActive(wifi);

        muteTile.setActive(vPct == 0);
        settingsTile.setActive(false);
    }

    private static final class Tile {
        final View view;
        final IconView icon;
        final TextView label;
        Tile(View view, IconView icon, TextView label) {
            this.view = view; this.icon = icon; this.label = label;
        }
        void setActive(boolean on) {
            view.setBackground(Design.ripple(Design.roundRect(
                    on ? Theme.accentSoft(0x2E) : Theme.chipBg(), Ui.px(18)),
                    Ui.px(18), 0x22FFFFFF));
            icon.color(on ? Theme.accent() : Theme.inkSecondary());
            label.setTextColor(on ? Theme.accent() : Theme.inkSecondary());
        }
    }

    /** 车规滑杆：48 高触摸区，6px 轨道 + 14px 拖点。 */
    static final class Slider extends View {
        interface OnProgress { void onProgress(int pct); }
        private int progress = 50;
        private OnProgress listener;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Slider(Context c) { super(c); }

        void setOnProgress(OnProgress l) { listener = l; }

        void setProgress(int p) {
            progress = Math.max(0, Math.min(100, p));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), cy = getHeight() / 2f;
            float h = Ui.px(6);
            track.setColor(Theme.chipBgStrong());
            r.set(0, cy - h / 2f, w, cy + h / 2f);
            canvas.drawRoundRect(r, h / 2f, h / 2f, track);
            fill.setColor(Theme.accent());
            r.set(0, cy - h / 2f, Math.max(h, w * progress / 100f), cy + h / 2f);
            canvas.drawRoundRect(r, h / 2f, h / 2f, fill);
            thumb.setColor(0xFFFFFFFF);
            canvas.drawCircle(Math.max(h, w * progress / 100f), cy, Ui.px(8), thumb);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    update(e.getX());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    update(e.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    update(e.getX());
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }

        private void update(float x) {
            int p = Math.max(0, Math.min(100, Math.round(x * 100f / Math.max(1, getWidth()))));
            if (p == progress) return;
            progress = p;
            invalidate();
            if (listener != null) listener.onProgress(p);
        }
    }
}

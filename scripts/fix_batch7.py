# -*- coding: utf-8 -*-
"""修复批次 7（第 4 轮反馈，clean）。"""
import io

BASE = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/java/com/janeluo/launcher/'
MANIFEST = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/AndroidManifest.xml'

def patch_abs(p, subs, label=None):
    t = io.open(p, encoding='utf-8').read()
    o = t
    for a, b in subs:
        if a not in t:
            print('MISS:', label or p, '|', a[:64].replace('\n', '\\n'))
        t = t.replace(a, b, 1)
    if t != o:
        io.open(p, 'w', encoding='utf-8').write(t)
        print('patched:', label or p)

def patch(rel, subs):
    patch_abs(BASE + rel, subs, rel)

# ---------- A6：P6 全屏 scrim ----------
patch('ui/HomeActivity.java', [(
    '''        currentOverlay = scrim;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dockTop(), Gravity.TOP);
        lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        dragLayer.addView(scrim, lp);
    }''',
    '''        currentOverlay = scrim;
        dragLayer.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }'''
)])
patch('ui/SettingsMenu.java', [(
    '''        setOrientation(VERTICAL);
        int pad = Ui.px(28);
        setPadding(pad, pad, pad, pad);''',
    '''        setOrientation(VERTICAL);
        int pad = Ui.px(16);
        setPadding(pad, pad, pad, pad);'''
), (
    '''        Switch demoSwitch = new Switch(getContext());
        demoSwitch.setChecked(DataHub.get().demoMode());''',
    '''        Switch demoSwitch = new Switch(getContext());
        demoSwitch.setMinWidth(Ui.px(72));
        demoSwitch.setMinHeight(Ui.px(72));
        demoSwitch.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.px(72)));
        demoSwitch.setChecked(DataHub.get().demoMode());'''
)])

# ---------- 壁纸页导出 ----------
patch_abs(MANIFEST, [(
    '''            android:name=".wallpaper.WallpaperPickerActivity"
            android:exported="false"''',
    '''            android:name=".wallpaper.WallpaperPickerActivity"
            android:exported="true"'''
)])

# ---------- A8：HVAC ✕ 72 ----------
patch('ui/hvac/HvacPanelView.java', [(
    '''        close.setTextSize(Theme.T_MAIN * Ui.scale);
        close.setPadding(Ui.px(24), Ui.px(12), Ui.px(12), Ui.px(12));''',
    '''        close.setTextSize(Theme.T_MAIN * Ui.scale);
        close.setGravity(Gravity.CENTER);
        close.setMinWidth(Ui.px(72));
        close.setMinHeight(Ui.px(72));
        close.setPadding(0, 0, 0, 0);'''
)])

# ---------- A8：键标注颜色随模式 ----------
patch('ui/hvac/HvacQuickBar.java', [(
    '''        keys.setTextColor(Theme.onDarkSecondary());''',
    '''        keys.setTextColor(Theme.textSecondary());'''
)])

# ---------- A8：骨架 attach 前也 defer ----------
patch('widget/WidgetCard.java', [(
    '''    private long attachTimeMs;''',
    '''    private long attachTimeMs = -1; // 未 attach 前也参与 800ms 骨架窗口'''
), (
    '''        // 骨架最少 800ms：期间的 empty/failed 先显示 loading，避免骨架不可观察
        if ((st == ST_EMPTY || st == ST_FAILED)
                && System.currentTimeMillis() - attachTimeMs < 800) {
            int deferred = st;
            showState(ST_LOADING);
            postDelayed(() -> { if (state == ST_LOADING) showState(deferred); }, 800);
            return;
        }''',
    '''        // 骨架最少 800ms（含 attach 前的构造期 render）
        if ((st == ST_EMPTY || st == ST_FAILED)
                && (attachTimeMs < 0 || System.currentTimeMillis() - attachTimeMs < 800)) {
            final int deferred = st;
            long wait = attachTimeMs < 0 ? 800 : Math.max(0, 800 - (System.currentTimeMillis() - attachTimeMs));
            if (state != ST_LOADING) {
                showState(ST_LOADING);
                postDelayed(() -> { if (state == ST_LOADING) showState(deferred); }, wait);
            }
            return;
        }'''
)])

# ---------- A8：Toast 置顶（编辑条之下问题） ----------
patch('ui/HomeActivity.java', [(
    '''    public void toast(String text) {
        toastView.show(text);
    }''',
    '''    public void toast(String text) {
        toastView.bringToFront();
        toastView.show(text);
    }'''
)])

# ---------- A8：导航三键视觉 52 / 热区 72 ----------
patch('widget/NaviWidget.java', [(
    '''        b.setBackground(new WidgetCard.CardDrawable(Theme.accent(), Theme.accent(), Ui.px(12)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(52), 1f);
        lp.setMargins(Ui.px(6), Ui.px(8), Ui.px(6), 0);''',
    '''        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.accent());
        g.setCornerRadius(Ui.px(12));
        // 视觉 52 高、点击热区 72 高（InsetDrawable 上下内缩 10）
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, 0, Ui.px(10), 0, Ui.px(10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(72), 1f);
        lp.setMargins(Ui.px(6), 0, Ui.px(6), 0);'''
)])

# ---------- A8：网格起点 40（消除第 4 行被 Dock 压 8px） ----------
patch('ui/GridGeometry.java', [(
    '''    /** 网格顶缘 y（实际 px；紧贴状态栏安全区下） */
    public static int gridTop() { return Ui.px(STATUS_SAFE + 8); }''',
    '''    /** 网格顶缘 y（实际 px；状态栏安全区下沿起，4 行恰好收于 Dock 上缘） */
    public static int gridTop() { return Ui.px(STATUS_SAFE); }'''
)])
print('batch7 done')

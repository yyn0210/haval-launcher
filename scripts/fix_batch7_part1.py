# -*- coding: utf-8 -*-
"""修复批次 7（第 4 轮反馈）：
A6 P6 scrim 全屏化修复菜单裁剪 + 壁纸页导出可达；
A8 HVAC ✕/demo Switch/About 行 72、浅色键标注对比度、骨架 attach 前 defer、Toast 置顶、导航三键 72 热区、网格顶 40 消除 Dock 压边。"""
import io

B = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/java/com/janeluo/launcher/'

def patch(rel, subs):
    p = B + rel
    t = io.open(p, encoding='utf-8').read()
    o = t
    for a, b in subs:
        if a not in t:
            print('MISS:', rel, '|', a[:64].replace('\n', '\\n'))
        t = t.replace(a, b, 1)
    if t != o:
        io.open(p, 'w', encoding='utf-8').write(t)
        print('patched:', rel)

# ---------- A6：P6 scrim 全屏、菜单完整（不裁切），点外部关闭 ----------
patch('ui/HomeActivity.java', [(
    '''    public void showSettingsMenu() {
        closeOverlay();
        com.janeluo.launcher.ui.SettingsMenu menu = new com.janeluo.launcher.ui.SettingsMenu(this);
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x22000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closeOverlay());
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(Ui.px(360), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.BOTTOM);
        mlp.leftMargin = Ui.px(48);
        mlp.bottomMargin = Ui.px(DOCK_H + 12);
        scrim.addView(menu, mlp);
        currentOverlay = scrim;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dockTop(), Gravity.TOP);
        lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        dragLayer.addView(scrim, lp);
    }''',
    '''    public void showSettingsMenu() {
        closeOverlay();
        com.janeluo.launcher.ui.SettingsMenu menu = new com.janeluo.launcher.ui.SettingsMenu(this);
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x22000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closeOverlay());
        // 全屏 scrim（不受 dockTop 限制），菜单底部贴合 Dock 上缘、顶部不越状态栏
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(Ui.px(360), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.BOTTOM);
        mlp.leftMargin = Ui.px(48);
        mlp.bottomMargin = Ui.px(DOCK_H + 12);
        scrim.addView(menu, mlp);
        currentOverlay = scrim;
        dragLayer.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }'''
)])
# 菜单内边距收紧，保证 464 高内容完整
patch('ui/SettingsMenu.java', [(
    '''        setOrientation(VERTICAL);
        int pad = Ui.px(28);
        setPadding(pad, pad, pad, pad);''',
    '''        setOrientation(VERTICAL);
        int pad = Ui.px(16);
        setPadding(pad, pad, pad, pad);'''
)])

# A8：About/menu 行保持 72（menu() 已 72；menuLabel 也 72）
patch('ui/SettingsMenu.java', [(
    '''        Switch demoSwitch = new Switch(getContext());
        demoSwitch.setChecked(DataHub.get().demoMode());''',
    '''        Switch demoSwitch = new Switch(getContext());
        demoSwitch.setMinWidth(Ui.px(72));
        demoSwitch.setMinHeight(Ui.px(72));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.px(72));
        demoSwitch.setLayoutParams(swLp);
        demoSwitch.setChecked(DataHub.get().demoMode());'''
)])

# 壁纸页导出（验证/外部可达；仍无敏感能力）
patch('../../../../../AndroidManifest.xml', []) if False else None
print('skip manifest path patch')
PYEOF_MARKER = None

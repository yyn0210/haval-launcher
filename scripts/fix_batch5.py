# -*- coding: utf-8 -*-
"""修复批次 5：P7 面板行压缩（除霜+循环并排、设置入口可见）、固定深色 chip 底、温度数值颜色。"""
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

# Theme：固定深色 chip
patch('util/Theme.java', [(
    '''    public static int panelBg()       { return isDark() ? D_PANEL_BG : L_PANEL_BG; }''',
    '''    public static int panelBg()       { return isDark() ? D_PANEL_BG : L_PANEL_BG; }
    /** 深色玻璃面板内的固定深 chip 底（不随深浅色翻转） */
    public static int panelChip()     { return Color.argb(205, 30, 42, 62); }'''
)])

patch('ui/hvac/HvacPanelView.java', [(
    '''        panel.addView(temps, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(126)));
        temps.getLayoutParams().height = Ui.px(112);''',
    '''        panel.addView(temps, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(96)));'''
), (
    '''        // 除霜 + 座椅 + 循环
        LinearLayout actions = new LinearLayout(home);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        panel.addView(actions, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        frontDefrost = pill(home, "前除霜");
        frontDefrost.setOnClickListener(v -> DataHub.get().hvac().toggleFrontDefrost());
        rearDefrost = pill(home, "后除霜");
        rearDefrost.setOnClickListener(v -> DataHub.get().hvac().toggleRearDefrost());
        actions.addView(frontDefrost);
        actions.addView(rearDefrost);''',
    '''        // 除霜 + 循环 同排（压缩行数，保证设置入口可见）
        LinearLayout actions = new LinearLayout(home);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        panel.addView(actions, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));
        frontDefrost = pill(home, "前除霜");
        frontDefrost.setOnClickListener(v -> DataHub.get().hvac().toggleFrontDefrost());
        rearDefrost = pill(home, "后除霜");
        rearDefrost.setOnClickListener(v -> DataHub.get().hvac().toggleRearDefrost());
        cycleInner = pill(home, "内循环");
        cycleInner.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "0", null));
        cycleOuter = pill(home, "外循环");
        cycleOuter.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "1", null));
        cycleAuto = pill(home, "自动 AQS");
        cycleAuto.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "2", null));
        actions.addView(frontDefrost);
        actions.addView(rearDefrost);
        actions.addView(cycleInner); actions.addView(cycleOuter); actions.addView(cycleAuto);'''
), (
    '''        LinearLayout cycleRow = new LinearLayout(home);
        cycleRow.setOrientation(LinearLayout.HORIZONTAL);
        cycleRow.setGravity(Gravity.CENTER);
        panel.addView(cycleRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        cycleInner = pill(home, "内循环");
        cycleInner.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "0", null));
        cycleOuter = pill(home, "外循环");
        cycleOuter.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "1", null));
        cycleAuto = pill(home, "自动 AQS");
        cycleAuto.setOnClickListener(v -> DataHub.get().hvac().request(HvacBridge.K_CYCLE, "2", null));
        cycleRow.addView(cycleInner); cycleRow.addView(cycleOuter); cycleRow.addView(cycleAuto);

''', ''
), (
    '''        panel.addView(seats, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));''',
    '''        panel.addView(seats, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));'''
), (
    '''        settings.setPadding(0, Ui.px(16), 0, 0);
        settings.setGravity(Gravity.CENTER);
        settings.setOnClickListener(v -> openHvacSettings());
        settings.setMinHeight(Ui.px(56));
        settings.setGravity(Gravity.CENTER);
        panel.addView(settings, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        // 压缩上部各区高度预算，确保 500 高面板内完整显示（含设置入口）
        head.getLayoutParams().height = Ui.px(44);''',
    '''        settings.setPadding(0, 0, 0, 0);
        settings.setGravity(Gravity.CENTER);
        settings.setOnClickListener(v -> openHvacSettings());
        settings.setMinHeight(Ui.px(72));
        panel.addView(settings, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));
        // 压缩头部高度预算，确保 496 高面板内完整显示（含设置入口）
        head.getLayoutParams().height = Ui.px(40);'''
), (
    '''        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(24));
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, Ui.px(12), Ui.px(12), Ui.px(12), Ui.px(12)));''',
    '''        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.panelChip());
        g.setCornerRadius(Ui.px(24));
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, Ui.px(12), Ui.px(12), Ui.px(12), Ui.px(12)));'''
), (
    '''        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(12));
        // 视觉 56 高（上下内缩），热区 72 高
        t.setBackground(new android.graphics.drawable.InsetDrawable(g, 0, Ui.px(8), 0, Ui.px(8)));''',
    '''        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.panelChip());
        g.setCornerRadius(Ui.px(12));
        // 视觉 56 高（上下内缩），热区 72 高
        t.setBackground(new android.graphics.drawable.InsetDrawable(g, 0, Ui.px(8), 0, Ui.px(8)));'''
), (
    '''            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(i < s.fanSpeed ? Theme.accent() : Theme.cardBgGlass());
            g.setCornerRadius(Ui.px(6));
            b.setBackground(g);''',
    '''            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(i < s.fanSpeed ? Theme.accent() : Theme.panelChip());
            g.setCornerRadius(Ui.px(6));
            b.setBackground(g);'''
), (
    '''        driverTemp.setText(fmt(s.driverTemp) + "°");
        passTemp.setText(fmt(s.passTemp) + "°");''',
    '''        driverTemp.setTextColor(Theme.onDarkPrimary());
        passTemp.setTextColor(Theme.onDarkPrimary());
        driverTemp.setText(fmt(s.driverTemp) + "°");
        passTemp.setText(fmt(s.passTemp) + "°");'''
), (
    '''        close.setTextColor(Theme.textPrimary());''',
    '''        close.setTextColor(Theme.onDarkPrimary());'''
), (
    '''        b.setTextColor(Theme.textPrimary());
        b.setGravity(Gravity.CENTER);
        int s = Ui.px(72); // 热区 ≥72，视觉圆钮 48（内缩）''',
    '''        b.setTextColor(Theme.onDarkPrimary());
        b.setGravity(Gravity.CENTER);
        int s = Ui.px(72); // 热区 ≥72，视觉圆钮 48（内缩）'''
)])
print('batch5 done')

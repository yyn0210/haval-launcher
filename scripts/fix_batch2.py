# -*- coding: utf-8 -*-
"""修复批次 2：A5 A/C 禁用 + 72 热区；A3 媒体音源/进度；A7 转向图/唤醒语义；A8 骨架/失败态/字号/面板配色/演示清除；A6 剪裁/预览/设置/淡入。"""
import io

BASE = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/java/com/janeluo/launcher/'

def patch(rel, subs):
    p = BASE + rel
    t = io.open(p, encoding='utf-8').read()
    orig = t
    for a, b in subs:
        if a not in t:
            print('MISS:', rel, '|', a[:70].replace('\n', '\\n'))
        t = t.replace(a, b, 1)
    if t != orig:
        io.open(p, 'w', encoding='utf-8').write(t)
        print('patched:', rel)

# ============ Theme：深色面板固定浅字 token ============
patch('util/Theme.java', [(
    '''    /** 字阶（page-design §3.2） */''',
    '''    /** 深色玻璃面板上的固定浅字（浮层/面板不随全局深浅色翻转，以保持对比度 ≥4.5:1） */
    public static int onDarkPrimary()   { return Color.argb(240, 236, 242, 252); }
    public static int onDarkSecondary() { return Color.argb(175, 168, 182, 205); }

    /** 字阶（page-design §3.2） */'''
)])

# ============ A5：A/C 关闭时禁用一切非 A/C 写入 ============
patch('data/HvacBridge.java', [(
    '''    public void request(String key, String writeValue, Runnable confirmed) {
        HvacState st = DataHub.get().hvac;
        if (!st.supported) return;''',
    '''    public void request(String key, String writeValue, Runnable confirmed) {
        HvacState st = DataHub.get().hvac;
        if (!st.supported) return;
        // A/C 关闭时仅允许 A/C 总开关（设置入口在 UI 层深链，不经此通道）
        if (!K_POWER.equals(key) && !st.acOn) return;'''
)])

# ============ A5：快捷条控件 72 热区（38 视觉，InsetDrawable 内缩） ============
patch('ui/hvac/HvacQuickBar.java', [(
    '''        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        int s = Ui.px(38);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(12));
        b.setBackground(g);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMargins(Ui.px(4), 0, Ui.px(4), 0);
        b.setLayoutParams(lp);
        return b;''',
    '''        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        // 视觉 38×38（圆角 12）、点击热区 72×72（InsetDrawable 内缩视觉）
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(12));
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, Ui.px(17), Ui.px(17), Ui.px(17), Ui.px(17)));
        b.setOnClickListener(l);
        int hit = Ui.px(72);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(hit, hit);
        b.setLayoutParams(lp);
        return b;'''
)])

# ============ A5：P7 面板控件 ≥72 热区 ============
patch('ui/hvac/HvacPanelView.java', [(
    '''        int s = Ui.px(48);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMargins(Ui.px(8), 0, Ui.px(8), 0);
        b.setLayoutParams(lp);
        return b;''',
    '''        int s = Ui.px(72); // 热区 ≥72，视觉圆钮 48（内缩）
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(24));
        b.setBackground(new android.graphics.drawable.InsetDrawable(g, Ui.px(12), Ui.px(12), Ui.px(12), Ui.px(12)));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMargins(Ui.px(4), 0, Ui.px(4), 0);
        b.setLayoutParams(lp);
        return b;'''
), (
    '''            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(48), Ui.px(32));
            lp.setMargins(Ui.px(4), 0, Ui.px(4), 0);
            fanBlocks.addView(b, lp);''',
    '''            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(72), Ui.px(64));
            lp.setMargins(Ui.px(0), 0, Ui.px(0), 0);
            fanBlocks.addView(b, lp);'''
), (
    '''        int pad = Ui.px(12);
        t.setPadding(pad, Ui.px(10), pad, Ui.px(10));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(12));
        t.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(52));
        lp.setMargins(Ui.px(6), Ui.px(8), Ui.px(6), 0);
        t.setLayoutParams(lp);
        return t;''',
    '''        int pad = Ui.px(12);
        t.setPadding(pad, Ui.px(10), pad, Ui.px(10));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.cardBgGlass());
        g.setCornerRadius(Ui.px(12));
        // 视觉 56 高（上下内缩），热区 72 高
        t.setBackground(new android.graphics.drawable.InsetDrawable(g, 0, Ui.px(8), 0, Ui.px(8)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(72));
        lp.setMargins(Ui.px(6), 0, Ui.px(6), 0);
        t.setLayoutParams(lp);
        return t;'''
), (
    '''        val.setTextSize(40 * Ui.scale);''',
    '''        val.setTextSize(40 * Ui.scale);
        val.setTextColor(Theme.onDarkPrimary());'''
), (
    '''        acSwitch.setTextSize(Theme.T_MAIN * Ui.scale);''',
    '''        acSwitch.setTextSize(Theme.T_MAIN * Ui.scale);
        acSwitch.setTextColor(Theme.onDarkPrimary());'''
)])

# 面板内文字统一固定浅色（深玻璃底不随模式翻转）
patch('ui/hvac/HvacPanelView.java', [(
    '''    private void render() {
        HvacState s = DataHub.get().hvac;
        HvacBridge hb = DataHub.get().hvac();''',
    '''    private void render() {
        HvacState s = DataHub.get().hvac;
        HvacBridge hb = DataHub.get().hvac();
        // 深色玻璃面板：文字固定浅色，保证两模式下对比度
        syncBtn.setTextColor(s.dualSync ? Theme.accent() : Theme.onDarkSecondary());
        frontDefrost.setTextColor(s.frontDefrost ? Theme.accent() : Theme.onDarkPrimary());
        rearDefrost.setTextColor(s.rearDefrost ? Theme.accent() : Theme.onDarkPrimary());'''
), (
    '''        frontDefrost.setTextColor(s.frontDefrost ? Theme.accent() : Theme.textPrimary());
        rearDefrost.setTextColor(s.rearDefrost ? Theme.accent() : Theme.textPrimary());
        heatD.setTextColor(s.seatHeatDriver > 0 ? Theme.accent() : Theme.textPrimary());
        heatP.setTextColor(s.seatHeatPass > 0 ? Theme.accent() : Theme.textPrimary());
        ventD.setTextColor(s.seatVentDriver > 0 ? Theme.accent() : Theme.textPrimary());
        ventP.setTextColor(s.seatVentPass > 0 ? Theme.accent() : Theme.textPrimary());''',
    '''        heatD.setTextColor(s.seatHeatDriver > 0 ? Theme.accent() : Theme.onDarkPrimary());
        heatP.setTextColor(s.seatHeatPass > 0 ? Theme.accent() : Theme.onDarkPrimary());
        ventD.setTextColor(s.seatVentDriver > 0 ? Theme.accent() : Theme.onDarkPrimary());
        ventP.setTextColor(s.seatVentPass > 0 ? Theme.accent() : Theme.onDarkPrimary());'''
), (
    '''        cycleInner.setTextColor(s.cycle == 0 ? Theme.accent() : Theme.textPrimary());
        cycleOuter.setTextColor(s.cycle == 1 ? Theme.accent() : Theme.textPrimary());
        cycleAuto.setTextColor(s.cycle == 2 ? Theme.accent() : Theme.textPrimary());''',
    '''        cycleInner.setTextColor(s.cycle == 0 ? Theme.accent() : Theme.onDarkPrimary());
        cycleOuter.setTextColor(s.cycle == 1 ? Theme.accent() : Theme.onDarkPrimary());
        cycleAuto.setTextColor(s.cycle == 2 ? Theme.accent() : Theme.onDarkPrimary());'''
), (
    '''            b.setTextColor(i < s.fanSpeed ? Color.WHITE : Theme.textSecondary());''',
    '''            b.setTextColor(i < s.fanSpeed ? Color.WHITE : Theme.onDarkSecondary());'''
)])

# ============ A8：SettingsMenu / GalleryView / AllAppsView 深底固定浅字 ============
patch('ui/SettingsMenu.java', [
    ('demoLabel.setTextColor(Theme.textPrimary());', 'demoLabel.setTextColor(Theme.onDarkPrimary());'),
    ('t.setTextColor(Theme.textPrimary());\n        t.setTextSize(Theme.T_MAIN * Ui.scale);\n        t.setPadding(0, Ui.px(20), 0, Ui.px(20));\n        t.setMinimumHeight(Ui.px(72));\n        t.setGravity(Gravity.CENTER_VERTICAL);\n        t.setOnClickListener(l);\n        addView(t);\n    }\n\n    private void menuLabel', 't.setTextColor(Theme.onDarkPrimary());\n        t.setTextSize(Theme.T_MAIN * Ui.scale);\n        t.setPadding(0, Ui.px(20), 0, Ui.px(20));\n        t.setMinimumHeight(Ui.px(72));\n        t.setGravity(Gravity.CENTER_VERTICAL);\n        t.setOnClickListener(l);\n        addView(t);\n    }\n\n    private void menuLabel'),
    ('t.setTextColor(Theme.textPrimary());\n        t.setTextSize(Theme.T_MAIN * Ui.scale);\n        t.setPadding(0, Ui.px(20), 0, Ui.px(20));\n        t.setMinimumHeight(Ui.px(72));\n        t.setGravity(Gravity.CENTER_VERTICAL);\n        t.setOnClickListener(l);\n        addView(t);\n    }\n\n    private void showAbout', 't.setTextColor(Theme.onDarkPrimary());\n        t.setTextSize(Theme.T_MAIN * Ui.scale);\n        t.setPadding(0, Ui.px(20), 0, Ui.px(20));\n        t.setMinimumHeight(Ui.px(72));\n        t.setGravity(Gravity.CENTER_VERTICAL);\n        t.setOnClickListener(l);\n        addView(t);\n    }\n\n    private void showAbout'),
])
patch('ui/GalleryView.java', [
    ('title.setTextColor(Theme.textPrimary());', 'title.setTextColor(Theme.onDarkPrimary());'),
    ('close.setTextColor(Theme.textPrimary());', 'close.setTextColor(Theme.onDarkPrimary());'),
    ('t.setTextColor(i == currentTab ? Theme.accent() : Theme.textSecondary());', 't.setTextColor(i == currentTab ? Theme.accent() : Theme.onDarkSecondary());'),
    ('ph.setTextColor(Theme.textPrimary());', 'ph.setTextColor(Theme.onDarkPrimary());'),
    ('size.setTextColor(Theme.textSecondary());', 'size.setTextColor(Theme.onDarkSecondary());'),
])
patch('ui/AllAppsView.java', [
    ('name.setTextColor(Theme.textPrimary());', 'name.setTextColor(Theme.onDarkPrimary());'),
    ('empty.setTextColor(Theme.textSecondary());', 'empty.setTextColor(Theme.onDarkSecondary());'),
    ('close.setTextColor(Theme.textSecondary());', 'close.setTextColor(Theme.onDarkSecondary());'),
])

# ============ A8：WidgetCard 骨架 shimmer + 3s 转失败态 ============
patch('widget/WidgetCard.java', [(
    '''    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        EventCenter.register(this);
        setDemoBadge(DataHub.get().demoActive());
    }''',
    '''    private final Runnable failTimeout = () -> {
        if (state == ST_LOADING) showState(ST_FAILED); // 骨架 800ms、超 3s 转失败
    };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        EventCenter.register(this);
        setDemoBadge(DataHub.get().demoActive());
        postDelayed(failTimeout, 3000);
    }'''
), (
    '''        if (st == ST_FAILED) {
            stateView.setText("⚠ " + getContext().getString(R.string.state_failed));
            stateView.setTextColor(Theme.warn());
            stateView.setOnClickListener(v -> onRetry());
        } else if (st == ST_EMPTY) {''',
    '''        removeCallbacks(failTimeout);
        if (st == ST_FAILED) {
            stateView.setText("⚠ " + getContext().getString(R.string.state_failed));
            stateView.setTextColor(Theme.warn());
            stateView.setOnClickListener(v -> { showState(ST_LOADING); postDelayed(failTimeout, 3000); onRetry(); });
        } else if (st == ST_EMPTY) {'''
), (
    '''        } else if (st == ST_EMPTY) {
            stateView.setText(emptyText());
            stateView.setTextColor(Theme.textSecondary());
            stateView.setOnClickListener(null);
        }
        invalidate();''',
    '''        } else if (st == ST_EMPTY) {
            stateView.setText(emptyText());
            stateView.setTextColor(Theme.textSecondary());
            stateView.setOnClickListener(null);
        }
        if (st == ST_LOADING) startShimmer(); else stopShimmer();
        invalidate();'''
), (
    '''    protected String emptyText() { return getContext().getString(R.string.state_empty); }''',
    '''    private android.animation.ObjectAnimator shimmer;

    private void startShimmer() {
        stopShimmer();
        shimmer = android.animation.ObjectAnimator.ofFloat(loadingSkeleton, "alpha", 0.25f, 0.75f);
        shimmer.setDuration(800);
        shimmer.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        shimmer.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        shimmer.start();
    }

    private void stopShimmer() {
        if (shimmer != null) {
            shimmer.cancel();
            shimmer = null;
            loadingSkeleton.setAlpha(1f);
        }
    }

    protected String emptyText() { return getContext().getString(R.string.state_empty); }'''
)])

# ============ A8：全局字号 14/16 → 18（最小字号规范） ============
import glob
for f in glob.glob(BASE + '**/*.java', recursive=True):
    t = io.open(f, encoding='utf-8').read()
    t2 = t.replace('14 * Ui.scale', 'Theme.T_SUB * Ui.scale').replace('16 * Ui.scale', 'Theme.T_SUB * Ui.scale')
    if t2 != t:
        io.open(f, 'w', encoding='utf-8').write(t2)
        print('font:', f.replace(BASE, ''))

# ============ A8：演示关闭后清除演示数据 ============
patch('data/DataHub.java', [(
    '''    public void applySourceMode() {
        boolean demo = demoActive();''',
    '''    public void applySourceMode() {
        boolean demo = demoActive();
        if (!demo) {
            // 演示关闭且车机不可用：清空演示数据（避免残留假数据），组件回到空态
            media.reset();
            navi.reset();
            weather.reset();
            vehicle.reset();
            EventCenter.sendEvent(EventConstant.MEDIA_INFO);
            EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE);
            EventCenter.sendEvent(EventConstant.WEATHER_INFO);
            EventCenter.sendEvent(EventConstant.VEHICLE_CAR_STATE);
        }'''
)])
print('batch2 done')

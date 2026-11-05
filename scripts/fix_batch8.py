# -*- coding: utf-8 -*-
"""修复批次 8（第 5 轮反馈）：P4 运行时存储权限、Dock 主题热切换、组件标签冷启动取色、
P4/P5 热区 72、演示角标对比度、HvacQuickBar 标注随主题。"""
import io

BASE = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/java/com/janeluo/launcher/'
RES = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/res/'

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

# ---------- A6：P4 运行时存储权限（fresh install 可写盘） ----------
patch('wallpaper/WallpaperPickerActivity.java', [(
    '''    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);''',
    '''    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // API 28 运行时存储权限（fresh install 首次进入壁纸页申请）
        try {
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1001);
            }
        } catch (Throwable ignored) {}
        FrameLayout root = new FrameLayout(this);'''
)])

# ---------- A6：Dock 主题热切换 ----------
patch('ui/Dock.java', [(
    '''public class Dock extends FrameLayout {
    private final HvacQuickBar hvacBar;
    private final LinearLayout row;''',
    '''public class Dock extends FrameLayout implements com.janeluo.launcher.data.EventCenter.EventInterface {
    private final HvacQuickBar hvacBar;
    private final LinearLayout row;
    private final java.util.List<TextView> icons = new java.util.ArrayList<>();
    private final java.util.List<TextView> labels = new java.util.ArrayList<>();'''
), (
    '''        TextView more = iconText(c, "⋯", "设置");
        more.setOnClickListener(v -> home.showSettingsMenu());
        row.addView(more);
    }''',
    '''        TextView more = iconText(c, "⋯", "设置");
        more.setOnClickListener(v -> home.showSettingsMenu());
        row.addView(more);
        com.janeluo.launcher.data.EventCenter.register(this);
    }

    @Override public int[] getAcceptIds() {
        return new int[]{com.janeluo.launcher.data.EventConstant.EVENT_THEME_CHANGE};
    }

    @Override public void onReceive(com.janeluo.launcher.data.EventCenter.Event event) {
        applyDockBg();
        for (TextView i : icons) i.setTextColor(Theme.textPrimary());
        for (TextView l : labels) l.setTextColor(Theme.textSecondary());
    }

    @Override protected void onDetachedFromWindow() {
        com.janeluo.launcher.data.EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }'''
), (
    '''        TextView i = new TextView(c);
        i.setText(icon);
        i.setTextSize(24 * Ui.scale);
        i.setTextColor(Theme.textPrimary());
        i.setGravity(Gravity.CENTER);
        i.setTypeface(Typeface.DEFAULT_BOLD);
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(Theme.T_SUB * Ui.scale);
        t.setTextColor(Theme.textSecondary());''',
    '''        TextView i = new TextView(c);
        i.setText(icon);
        i.setTextSize(24 * Ui.scale);
        i.setTextColor(Theme.textPrimary());
        i.setGravity(Gravity.CENTER);
        i.setTypeface(Typeface.DEFAULT_BOLD);
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(Theme.T_SUB * Ui.scale);
        t.setTextColor(Theme.textSecondary());
        if (c instanceof Dock) { ((Dock) c).icons.add(i); ((Dock) c).labels.add(t); }'''
)])

# ---------- A8：胎压/时钟 render 内取色（冷启动防白字） ----------
patch('widget/TireWidget.java', [(
    '''    private void render() {
        VehicleState s = DataHub.get().vehicle;''',
    '''    private void render() {
        for (TextView l : labelRefs) l.setTextColor(Theme.textSecondary());
        VehicleState s = DataHub.get().vehicle;'''
)])
patch('widget/ClockWidget.java', [(
    '''    private void render() {
        com.janeluo.launcher.data.SysBridge sys = DataHub.get().sys();
        time.setText(sys.nowText());
        date.setText(sys.dateText());
    }''',
    '''    private void render() {
        time.setTextColor(Theme.textPrimary());
        date.setTextColor(Theme.textSecondary());
        com.janeluo.launcher.data.SysBridge sys = DataHub.get().sys();
        time.setText(sys.nowText());
        date.setText(sys.dateText());
    }'''
)])
# HvacQuickBar 标注/标题颜色 render 内刷新
patch('ui/hvac/HvacQuickBar.java', [(
    '''    private void render() {
        HvacState s = DataHub.get().hvac;''',
    '''    private void render() {
        HvacState s = DataHub.get().hvac;
        if (keysLabel != null) keysLabel.setTextColor(Theme.textSecondary());'''
), (
    '''        TextView keys = new TextView(c);''',
    '''        TextView keys = new TextView(c);
        keysLabel = keys;'''
), (
    '''    private TextView driverMinus, driverTemp, driverPlus;''',
    '''    private TextView keysLabel;
    private TextView driverMinus, driverTemp, driverPlus;'''
)])

# ---------- A8：P4 热区 72（裁剪条按钮 / ⚙） ----------
patch('wallpaper/WallpaperPickerActivity.java', [(
    '''    private TextView btn(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Theme.accent());
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        int pad = Ui.px(24);
        t.setPadding(pad, pad / 2, pad, pad / 2);''',
    '''    private TextView btn(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Theme.accent());
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(Ui.px(72));
        int pad = Ui.px(24);
        t.setPadding(pad, 0, pad, 0);'''
), (
    '''        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextColor(Theme.onDarkSecondary());
        gear.setTextSize(Theme.T_MAIN * Ui.scale);
        int gp = Ui.px(24);
        gear.setPadding(gp, gp / 2, gp, gp / 2);''',
    '''        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextColor(Theme.onDarkSecondary());
        gear.setTextSize(Theme.T_MAIN * Ui.scale);
        gear.setGravity(Gravity.CENTER);
        gear.setMinWidth(Ui.px(72));
        gear.setMinHeight(Ui.px(72));'''
)])

# ---------- A8：P5 关闭行 72 ----------
patch('ui/AllAppsView.java', [(
    '''        close.setTextColor(Theme.onDarkSecondary());
        close.setTextSize(Theme.T_SUB * Ui.scale);
        close.setPadding(0, Ui.px(16), 0, Ui.px(8));
        close.setGravity(Gravity.END);''',
    '''        close.setTextColor(Theme.onDarkSecondary());
        close.setTextSize(Theme.T_SUB * Ui.scale);
        close.setMinHeight(Ui.px(72));
        close.setPadding(0, 0, 0, 0);
        close.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);'''
)])

# ---------- A8：演示角标对比度（深字浅橙底） ----------
patch_abs(RES + 'drawable/bg_demo_badge.xml', [(
    '''    <solid android:color="#CCd98a1f" />''',
    '''    <solid android:color="#FFd99a2b" />'''
)])
patch('widget/WidgetCard.java', [(
    '''        demoBadge.setTextColor(Color.WHITE);''',
    '''        demoBadge.setTextColor(Color.parseColor("#2B1B00")); // 深字橙底，对比 ≥4.5:1'''
)])
print('batch8 done')

package com.janeluo.launcher.ui.settings;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.ui.probe.ProbePanel;
import com.janeluo.launcher.ui.voice.VoiceSettingsPanel;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 全屏设置页（2026-11-21 重构，参考鸿蒙座舱设置）。
 *
 * 桌面浮层铺满状态栏以下内容区（含 Dock）：左上「设置」+ 右上关闭，左侧 6 项一级分类导航，
 * 右侧分类内容（分组卡 + 内联开关/分段）。语音助手与数据探针作为页内二级内容，
 * 离开即从窗口移除——探针的 HTTP 服务依赖 detach 回调停止，不能留后台悬空视图。
 *
 * 只承载页面骨架与分类切换；行内容由 {@link SettingsCategories} 装配，
 * 行视觉由 {@link SettingsRows} 统一，避免设置项一多就回到「窄弹窗里滚动 + 层层弹菜单」。
 */
public class SettingsPage extends LinearLayout implements EventCenter.EventInterface {
    public static final int DEST_DESKTOP = 0, DEST_APPEAR = 1, DEST_LAYOUT = 2,
            DEST_VOICE = 3, DEST_DIAG = 4, DEST_ABOUT = 5;

    private static final String[] NAV_LABELS = {"桌面", "外观", "布局", "语音", "诊断", "关于"};
    private static final String[] NAV_ICONS = {
            Icons.HOME, Icons.SUN, Icons.APPS, Icons.MIC, Icons.PROBE, Icons.INFO};
    /** 分类标题块高度：固定值，滚动区 topMargin 与之一致，避免标题与首行错位。 */
    private static final int TITLE_H = 68;

    private static final String[] NAV_SUBS = {
            "默认桌面、编辑与下拉面板", "主题与壁纸", "重置桌面布局",
            "唤醒、识别与播报", "演示数据、统计与调试工具", "应用信息"};

    private final HomeActivity home;
    private final List<NavItem> navItems = new ArrayList<>();
    private LinearLayout navBar;
    private FrameLayout host;
    private TextView titleView;
    private FrameLayout closeBtn;
    private IconView closeIcon;
    private TextView catTitle;
    private TextView catSub;

    private int dest;
    private boolean probeOpen;
    private SettingsCategories cats;
    private VoiceSettingsPanel voicePanel;

    private static class NavItem {
        LinearLayout view;
        IconView icon;
        TextView label;
        int dest;
    }

    public SettingsPage(HomeActivity home) {
        this(home, DEST_DESKTOP);
    }

    public SettingsPage(HomeActivity home, int initialDest) {
        super(home);
        this.home = home;
        this.dest = initialDest;
        setOrientation(VERTICAL);
        setClickable(true);
        setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, 0));
        setPadding(Ui.px(48), Ui.px(28), Ui.px(48), Ui.px(28));

        addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(68)));

        LinearLayout body = new LinearLayout(home);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = Ui.px(16);
        addView(body, bodyLp);

        navBar = new LinearLayout(home);
        navBar.setOrientation(LinearLayout.VERTICAL);
        body.addView(navBar, new LinearLayout.LayoutParams(
                Ui.px(320), ViewGroup.LayoutParams.MATCH_PARENT));
        buildNav();

        host = new FrameLayout(home);
        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        hostLp.leftMargin = Ui.px(40);
        body.addView(host, hostLp);

        showDest(dest);
    }

    // ---------------- 骨架 ----------------

    private View buildHeader() {
        LinearLayout header = new LinearLayout(home);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        titleView = new TextView(home);
        titleView.setText("设置");
        Design.type(titleView, Design.T_RAIL, Theme.ink(), Design.light(), -0.01f);
        header.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout close = new FrameLayout(home);
        IconView x = new IconView(home);
        x.icon(Icons.CLOSE).stroke(2f).iconScale(0.48f);
        close.addView(x, new FrameLayout.LayoutParams(Ui.px(24), Ui.px(24), Gravity.CENTER));
        close.setOnClickListener(v -> home.closeOverlay());
        Design.press(close, 0.92f);
        header.addView(close, new LinearLayout.LayoutParams(
                Ui.touch(56, 48), Ui.touch(56, 48)));
        closeBtn = close;
        closeIcon = x;
        paintClose();
        return header;
    }

    private void buildNav() {
        navBar.removeAllViews();
        navItems.clear();
        for (int i = 0; i < NAV_LABELS.length; i++) {
            final int target = i;
            LinearLayout item = new LinearLayout(home);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(Ui.px(18), 0, Ui.px(18), 0);
            item.setMinimumHeight(Ui.touch(72, 48));

            IconView icon = new IconView(home);
            icon.icon(NAV_ICONS[i]).stroke(1.7f).color(Theme.inkTertiary()).iconScale(0.56f);
            item.addView(icon, new LinearLayout.LayoutParams(Ui.px(26), Ui.px(26)));

            TextView label = new TextView(home);
            label.setText(NAV_LABELS[i]);
            Design.type(label, 20f, Theme.inkSecondary(), Design.regular(), 0f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Ui.px(16);
            item.addView(label, lp);

            item.setOnClickListener(v -> {
                if (probeOpen || dest != target) showDest(target);
            });
            Design.press(item, 0.985f);

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.touch(72, 48));
            if (i > 0) itemLp.topMargin = Ui.px(10);
            navBar.addView(item, itemLp);

            NavItem ni = new NavItem();
            ni.view = item;
            ni.icon = icon;
            ni.label = label;
            ni.dest = target;
            navItems.add(ni);
        }
        paintNav();
    }

    // ---------------- 内容 ----------------

    /** 切换一级分类：先卸载旧视图（探针的 detach 会停服务），再装配新内容。 */
    public void showDest(int target) {
        dest = target;
        probeOpen = false;
        cats = null;
        host.removeAllViews();

        if (target == DEST_VOICE) {
            buildTitleBlock("语音", NAV_SUBS[DEST_VOICE]);
            voicePanel = new VoiceSettingsPanel(home);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.topMargin = Ui.px(TITLE_H);
            host.addView(voicePanel, lp);
            paintNav();
            return;
        }

        buildTitleBlock(NAV_LABELS[target], NAV_SUBS[target]);

        ScrollView scroll = new ScrollView(home);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout column = new LinearLayout(home);
        column.setOrientation(LinearLayout.VERTICAL);
        // 右侧留 16：滚动条贴边时压在留白上，不压文字
        column.setPadding(0, 0, Ui.px(16), Ui.px(8));
        scroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.topMargin = Ui.px(TITLE_H);
        host.addView(scroll, lp);

        cats = new SettingsCategories(home, this);
        cats.build(column, target);
        paintNav();
    }

    /** 分类标题块：28 标题 + 16 副标题，固定在内容区顶部（不随卡片滚动）。 */
    private void buildTitleBlock(String title, String sub) {
        LinearLayout block = new LinearLayout(home);
        block.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(home);
        t.setText(title);
        Design.type(t, Design.T_H2, Theme.ink(), Design.medium(), -0.01f);
        block.addView(t);
        catTitle = t;

        catSub = null;
        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(home);
            s.setText(sub);
            Design.body(s, Design.T_MICRO, Theme.inkTertiary());
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.px(6);
            block.addView(s, slp);
            catSub = s;
        }
        host.addView(block, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(TITLE_H)));
    }

    /** 数据探针：页内子页，返回条回「诊断」；离开窗口即 detach → 探针服务停止。 */
    public void openProbe() {
        probeOpen = true;
        cats = null;
        host.removeAllViews();

        LinearLayout wrap = new LinearLayout(home);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(home);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout back = new LinearLayout(home);
        back.setOrientation(LinearLayout.HORIZONTAL);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setPadding(Ui.px(10), 0, Ui.px(16), 0);
        back.setMinimumHeight(Ui.touch(48, 48));
        back.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(16)),
                Ui.px(16), 0x1FFFFFFF));
        IconView backIcon = new IconView(home);
        backIcon.icon(Icons.CHEVRON).stroke(2f).color(Theme.accent()).iconScale(0.5f);
        backIcon.setRotation(180f);
        back.addView(backIcon, new LinearLayout.LayoutParams(Ui.px(18), Ui.px(18)));
        TextView backLabel = new TextView(home);
        backLabel.setText("返回");
        Design.label(backLabel, Design.T_LABEL, Theme.accent());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.px(6);
        back.addView(backLabel, blp);
        back.setOnClickListener(v -> showDest(DEST_DIAG));
        Design.press(back, 0.96f);
        bar.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.touch(48, 48)));

        TextView barTitle = new TextView(home);
        barTitle.setText("数据探针");
        Design.type(barTitle, Design.T_H3, Theme.ink(), Design.medium(), -0.01f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.px(24);
        bar.addView(barTitle, tlp);
        wrap.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(56)));

        ProbePanel panel = new ProbePanel(home, true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        plp.topMargin = Ui.px(12);
        wrap.addView(panel, plp);

        host.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        paintNav();
    }

    // ---------------- 主题 / 行驶锁 ----------------

    private void paintNav() {
        for (NavItem ni : navItems) {
            boolean active = ni.dest == dest;
            ni.view.setBackground(Design.ripple(Design.roundRect(
                    active ? Theme.accentSoft(0x26) : 0x00000000, Ui.px(20)),
                    Ui.px(20), 0x14FFFFFF));
            ni.icon.color(active ? Theme.accent() : Theme.inkTertiary());
            ni.label.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
            ni.label.setTypeface(active ? Design.medium() : Design.regular());
        }
    }

    private void paintClose() {
        if (closeBtn == null) return;
        closeBtn.setBackground(Design.ripple(Design.roundRect(Theme.chipBgStrong(), Ui.px(28)),
                Ui.px(28), 0x22FFFFFF));
        if (closeIcon != null) closeIcon.color(Theme.inkSecondary());
    }

    /** 分类标题块固定在宿主顶部、不随内容重建，主题变化时必须单独换色。 */
    private void paintTitleBlock() {
        if (catTitle != null) catTitle.setTextColor(Theme.ink());
        if (catSub != null) catSub.setTextColor(Theme.inkTertiary());
    }

    /** 主题变化：骨架先换色；内置分类整块重建；语音页就地重建行（保留滚动位置）。 */
    private void onThemeChanged() {
        setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, 0));
        Design.type(titleView, Design.T_RAIL, Theme.ink(), Design.light(), -0.01f);
        paintClose();
        paintTitleBlock();
        paintNav();
        if (probeOpen) return;                 // 探针本身是深色工具页，不跟随主题
        if (dest == DEST_VOICE) {
            if (voicePanel != null) voicePanel.rebuildForTheme();
            return;
        }
        showDest(dest);
    }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.EVENT_THEME_CHANGE, EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(EventCenter.Event event) {
        if (event.id == EventConstant.EVENT_THEME_CHANGE) {
            onThemeChanged();
        } else if (event.id == EventConstant.VEHICLE_CAR_SPEED) {
            if (cats != null && !probeOpen) cats.refreshLocks();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        EventCenter.register(this);
        if (cats != null) cats.refreshLocks();
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }
}

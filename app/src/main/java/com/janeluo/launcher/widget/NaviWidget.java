package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.View.MeasureSpec;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.NaviState;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.data.adapter.AmapMapClient;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.ui.GridGeometry;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 导航卡（2026-11-12 二次改版，纵向铺满工作区）：
 * 纯地图 4×3(596×542) / 纯地图 6×3(902×542) / 全幅驾驶台 12×3(1820×542)。7×2 中卡已删除。
 *
 * 地图窗格（mapPane）：4×3 / 6×3 档卡片=整幅地图；12×3 档窗格恒为 596px 宽（4 列），
 * 右侧交给驾驶台。信息栏实车反馈删除（2026-11-12 二次改版）。
 *
 * 视觉结构：
 * - 地图窗格：真实高德纹理满铺（降级自绘夜景兜底）→ 左上状态 chip → 左下导航信息胶囊
 *   → 右下悬浮球（展开：地图/搜索/公司/回家）。
 * - 驾驶台（12×3）：转向主视觉（大图标+大距离）｜ETA/剩余/车速｜2×2 功能块。
 */
public class NaviWidget extends WidgetCard {
    private static final int MAP_SURFACE_TYPE = AmapMapClient.TYPE_3X2_DYNAMIC;
    /** 12×3 驾驶台档的地图窗格固定 4 列宽（596），右侧留给驾驶台 */
    private static final int MAP_PANE_SPAN_X = 4;
    /**
     * 地图画布恒 6 列×3 行（902×542）：实车实测该缓冲下高德 100% 铺满且车标居中。
     * 596×542 的小缓冲会触发高德按更大的内部布局锚左上角绘制，车标偏出中心。
     */
    private static final int MAP_CANVAS_SPAN_X = 6, MAP_CANVAS_SPAN_Y = 3;

    /** 地图画布 LayoutParams：固定 902×542、在窗格内居中（窗格窄时被卡片裁成车标居中窗口）。 */
    private LayoutParams mapCanvasLp() {
        return new LayoutParams(GridGeometry.spanW(MAP_CANVAS_SPAN_X),
                GridGeometry.spanH(MAP_CANVAS_SPAN_Y), Gravity.CENTER);
    }

    private final int sizeMode;
    /** 4×3 纯地图：卡片=地图窗格，无右侧面板 */
    private final boolean pureMap;
    /** 12×3 全幅驾驶台（4×3 / 6×3 均为整幅地图，无右侧面板） */
    private final boolean cockpit;
    private NaviMapView mapView;
    private View mapTint;
    private TextureView mapTexture;
    private Surface mapSurface;
    /** 上一次下发给高德画布的纹理尺寸（仅日志核对，不据此重挂） */
    private int mapBoundW, mapBoundH;
    /** 上一帧的 SurfaceTexture 时间戳：用来区分「真新帧」和「窗口重绘」 */
    private long lastFrameTs = Long.MIN_VALUE;

    /** 地图窗格：纹理/降级图/悬浮层都收在这里，右侧面板独立于它 */
    private final FrameLayout mapPane;

    /** 悬浮球直径 / 展开胶囊高度 / 导航信息条高度（设计像素，经 Ui.px 缩放）。
     *  2026-11-22 E2E：球 56→72、胶囊 48→72，满足 72px 主触控目标；信息条同高对齐。 */
    private static final float BALL_D = 72f, ACTION_H = 72f, GUIDE_H = 72f;
    /** 与卡片边缘、球与胶囊之间的呼吸 */
    private static final float EDGE = 14f, GAP = 12f;
    /** 悬浮球/胶囊底色：半透明玻璃，底下的地图仍然透得出来 */
    private static final int BALL_BG = 0xB3101622, ACTION_BG = 0xC7111824;

    private final FrameLayout overlay;
    private final FrameLayout guideBar;
    private final TurnIcon turnIcon;
    private final TextView turnDist, turnRoad, arrive, remain, speedChip;

    // ---- 悬浮球：所有功能按钮都收在这里，地图上不留常驻按钮 ----
    private final View fabScrim;
    private final FrameLayout ball;
    private final IconView ballIcon;
    private final LinearLayout fabRail;
    private final TextView hint;
    private final List<FrameLayout> actionPills = new ArrayList<>();
    private final List<IconView> actionIcons = new ArrayList<>();
    private final List<TextView> actionTexts = new ArrayList<>();
    private boolean fabOpen;

    // ---- 12×3 驾驶台面板字段（其余档位为 null，读数方法按 null 跳过）----
    private TurnIcon panelTurn;
    private TextView panelDist, panelRoad, panelArrive, panelRemain, panelSpeed, panelSpeedUnit;
    private TextView panelEtaLabel, panelIdleTitle, panelIdleSub;
    private final List<View> panelActionRows = new ArrayList<>();
    private final List<IconView> panelActionIcons = new ArrayList<>();
    private final List<TextView> panelActionTexts = new ArrayList<>();
    private final List<View> panelSurfaces = new ArrayList<>();

    public NaviWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        int m = fav.sizeMode;
        int[] supported = WidgetSpec.supportedSizes(WidgetSpec.TYPE_NAVI);
        boolean ok = false;
        for (int s : supported) if (s == m) ok = true;
        sizeMode = ok ? m : WidgetSpec.SIZE_LARGE_TALL;
        // 2026-11-12 二次改版：4×3 与 6×3 都是纯地图（卡片=地图，无右侧面板），
        // 只有 12×3 保留驾驶台。6×3 的信息栏实车反馈删除。
        pureMap = sizeMode == WidgetSpec.SIZE_LARGE_TALL || sizeMode == WidgetSpec.SIZE_LARGE;
        cockpit = sizeMode == WidgetSpec.SIZE_WIDE;

        // 所有档位都带真实地图纹理：卡片入场淡入/位移时首帧地图可能闪到错误位置
        // （实车表现为「刚进桌面就看到地图自己弹出来」）。全部直接以最终状态出现。
        suppressEntrance();

        // 地图窗格：4×3 / 6×3 满铺整卡；12×3 档固定 4 列宽，右侧留给驾驶台
        mapPane = new FrameLayout(c);
        if (pureMap) {
            content.addView(mapPane, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        } else {
            LayoutParams lp = new LayoutParams(GridGeometry.spanW(MAP_PANE_SPAN_X),
                    LayoutParams.MATCH_PARENT);
            content.addView(mapPane, lp);
        }
        // 地图画布恒 902×542（6×3 整卡尺寸）：实车实测该缓冲下高德 100% 铺满且车标居中；
        // 596×542 的小缓冲会让高德按自己更大的内部布局（≈856×674）锚左上角绘制，
        // 车标偏到 72%/62%（2026-11-12 实车实测）。窗格比画布窄时（4×3 / 12×3）
        // TextureView 以 gravity CENTER 居中放置、超出被卡片圆角裁掉——
        // 露出的正好是以车标为中心的窗口，等价于「放大居中的地图」。
        mapTexture = new TextureView(c);
        mapTexture.setSurfaceTextureListener(surfaceListener);
        mapPane.addView(mapTexture, mapCanvasLp());
        mapView = new NaviMapView(c);
        mapPane.addView(mapView, mapCanvasLp());

        // 夜间地图压暗层：高德 Surface 无日夜切换 API，深色主题下统一压暗 15%，
        // 保留日间真实地图的同时避免夜里一块白屏。
        mapTint = new View(c);
        mapTint.setBackgroundColor(0x00000000);
        mapPane.addView(mapTint, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        overlay = new FrameLayout(c);
        mapPane.addView(overlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 左上：导航信息胶囊（只放信息；点击打开地图）。
        // PRODUCT-23 #1：原「导航 / 导航中」状态 chip 已移除——空闲时它就是用户反馈的
        // 「没导航也显示左上角胶囊」。地图窗格本身可点（onMapTap），不丢操作入口。
        // 转向信息贴近驾驶者视线，且空调面板从底部弹起时不会遮挡。
        guideBar = new FrameLayout(c);
        guideBar.setBackground(new SurfaceDrawable(Theme.LEVEL_DOCK, Ui.px(20)));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(GUIDE_H));
        blp.leftMargin = Ui.px(EDGE);
        blp.topMargin = Ui.px(EDGE);
        blp.gravity = Gravity.TOP | Gravity.START;
        overlay.addView(guideBar, blp);
        guideBar.setOnClickListener(v -> onMapTap());
        Design.press(guideBar, 0.98f);

        GuideRow guide = new GuideRow(c);
        guide.setOrientation(LinearLayout.HORIZONTAL);
        guide.setGravity(Gravity.CENTER_VERTICAL);
        guide.setPadding(Ui.px(11), 0, Ui.px(18), 0);
        guideBar.addView(guide, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        turnIcon = new TurnIcon(c);
        guide.addView(turnIcon, new LinearLayout.LayoutParams(Ui.px(48), Ui.px(48)));
        LinearLayout gtext = new LinearLayout(c);
        gtext.setOrientation(LinearLayout.VERTICAL);
        gtext.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        glp.leftMargin = Ui.px(10);
        guide.addView(gtext, glp);
        turnDist = new TextView(c);
        Design.type(turnDist, Design.T_TITLE, Theme.ink(), Design.medium(), -0.01f);
        // PRODUCT-30：距离宽度由 GuideRow 按自然宽度精确分配，这里不再用 maxWidth/ellipsize
        // 截断；高德 ETA 文本再长也只压缩 ETA/路名，不压距离。
        turnDist.setMaxLines(1);
        gtext.addView(turnDist);
        turnRoad = new TextView(c);
        Design.body(turnRoad, Design.T_MICRO, Theme.inkSecondary());
        turnRoad.setMaxLines(1);
        turnRoad.setMaxWidth(Ui.px(220));
        turnRoad.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        trlp.topMargin = Ui.px(1);
        gtext.addView(turnRoad, trlp);
        LinearLayout etaBox = new LinearLayout(c);
        etaBox.setOrientation(LinearLayout.VERTICAL);
        etaBox.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        elp.leftMargin = Ui.px(22);
        guide.addView(etaBox, elp);
        arrive = new TextView(c);
        Design.type(arrive, Design.T_LABEL, Theme.ink(), Design.medium(), 0f);
        arrive.setGravity(Gravity.END);
        arrive.setMaxLines(1);
        arrive.setEllipsize(android.text.TextUtils.TruncateAt.END);
        etaBox.addView(arrive);
        remain = new TextView(c);
        Design.body(remain, Design.T_MICRO, Theme.inkTertiary());
        remain.setGravity(Gravity.END);
        remain.setMaxLines(1);
        remain.setEllipsize(android.text.TextUtils.TruncateAt.END);
        etaBox.addView(remain);
        speedChip = new TextView(c);
        Design.label(speedChip, Design.T_MICRO, Theme.inkSecondary());
        speedChip.setGravity(Gravity.CENTER);
        speedChip.setPadding(Ui.px(9), Ui.px(4), Ui.px(9), Ui.px(4));
        speedChip.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(11)));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        sclp.leftMargin = Ui.px(14);
        guide.addView(speedChip, sclp);
        speedChip.setVisibility(GONE);
        guide.bindPriorityViews(turnDist, turnRoad);

        // ---------- 未导航引导：「去哪儿？」（点开功能球，本身不是功能按钮） ----------
        hint = new TextView(c);
        hint.setText("去哪儿？");
        Design.label(hint, 16f, 0xFFDCE4F0);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Ui.px(14), 0, Ui.px(14), 0);
        hint.setBackground(Design.ripple(glass(0xB3101622, 15), Ui.px(15), 0x2EFFFFFF));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(30));
        hlp.rightMargin = Ui.px(EDGE + BALL_D + 10);
        hlp.bottomMargin = Ui.px(EDGE + (BALL_D - 30) / 2f);
        hlp.gravity = Gravity.BOTTOM | Gravity.END;
        overlay.addView(hint, hlp);
        hint.setOnClickListener(v -> setFabOpen(true));

        // ---------- 展开态遮罩：点地图空白收起（收起态不存在，不吞地图点击） ----------
        fabScrim = new View(c);
        fabScrim.setVisibility(GONE);
        fabScrim.setOnClickListener(v -> setFabOpen(false));
        overlay.addView(fabScrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---------- 展开的功能胶囊：在球左侧水平排开，离球最近的放最右 ----------
        fabRail = new LinearLayout(c);
        fabRail.setOrientation(LinearLayout.HORIZONTAL);
        fabRail.setGravity(Gravity.CENTER_VERTICAL);
        fabRail.setVisibility(GONE);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(ACTION_H));
        rlp.rightMargin = Ui.px(EDGE + BALL_D + GAP);
        rlp.bottomMargin = Ui.px(EDGE + (BALL_D - ACTION_H) / 2f);
        rlp.gravity = Gravity.BOTTOM | Gravity.END;
        overlay.addView(fabRail, rlp);
        actionPill(Icons.NAV, "地图", "nav_map", this::onMapTap);
        actionPill(Icons.SEARCH, "搜索", "nav_search", () -> DataHub.get().navi().openSearch());
        actionPill(Icons.WORK, "公司", "nav_company", () -> DataHub.get().navi().goCompany());
        actionPill(Icons.HOME, "回家", "nav_home", () -> DataHub.get().navi().goHome());

        // ---------- 悬浮球 ----------
        ball = new FrameLayout(c);
        ball.setBackground(Design.ripple(glass(BALL_BG, BALL_D / 2f), Ui.px(BALL_D / 2f), 0x33FFFFFF));
        FrameLayout.LayoutParams ballLp = new FrameLayout.LayoutParams(Ui.px(BALL_D), Ui.px(BALL_D));
        ballLp.rightMargin = Ui.px(EDGE);
        ballLp.bottomMargin = Ui.px(EDGE);
        ballLp.gravity = Gravity.BOTTOM | Gravity.END;
        overlay.addView(ball, ballLp);
        ballIcon = new IconView(c);
        ballIcon.icon(Icons.PLUS).stroke(2.0f).color(0xFFF3F6FB).iconScale(0.42f);
        ball.addView(ballIcon, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        ball.setOnClickListener(v -> setFabOpen(!fabOpen));
        Design.press(ball, 0.92f);

        // ---------- 右侧面板：仅 12×3 有驾驶台（4×3 / 6×3 卡片=整幅地图） ----------
        if (cockpit) {
            buildCockpit();
            // 面板贴着地图窗格右侧：MATCH_PARENT + 左边距 = 窗格宽，占满剩余宽度
            LayoutParams plp = new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
            plp.leftMargin = GridGeometry.spanW(MAP_PANE_SPAN_X);
            content.addView(cockpitPanel, plp);
        }

        // 点地图（而非右侧面板）= 展开态收起 / 打开高德
        mapPane.setOnClickListener(v -> {
            if (fabOpen) setFabOpen(false);
            else onMapTap();
        });
        showContent();
        render();
    }

    private View cockpitPanel;

    /** 半透明玻璃：深色底 + 发丝高光边（悬浮球/胶囊专用，比 SurfaceDrawable 更透）。 */
    private static Drawable glass(int fill, float radius) {
        GradientDrawable g = Design.roundRect(fill, Ui.px(radius));
        g.setStroke(Math.max(1, Math.round(Ui.px(1))), 0x1FFFFFFF);
        return g;
    }

    private void actionPill(String icon, String label, String statsKey, Runnable action) {
        Context c = getContext();
        FrameLayout b = new FrameLayout(c);
        b.setBackground(Design.ripple(glass(ACTION_BG, ACTION_H / 2f),
                Ui.px(ACTION_H / 2f), 0x2EFFFFFF));
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(13), 0, Ui.px(16), 0);
        b.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(1.7f).color(0xFFA8B5C8).iconScale(0.46f);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.px(18), Ui.px(18));
        ilp.rightMargin = Ui.px(7);
        row.addView(iv, ilp);
        TextView t = new TextView(c);
        t.setText(label);
        Design.label(t, Design.T_MICRO, 0xFFF3F6FB);
        row.addView(t);
        b.setOnClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), statsKey);
            setFabOpen(false);
            postDelayed(action, 120);
        });
        Design.press(b, 0.94f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(ACTION_H));
        lp.leftMargin = Ui.px(8);
        fabRail.addView(b, lp);
        actionPills.add(b);
        actionIcons.add(iv);
        actionTexts.add(t);
    }

    // ================= 右侧面板（12×3 驾驶台；6×3 已改为纯地图，信息栏 2026-11-12 实车反馈删除） =================

    /**
     * 12×3 驾驶台：转向主视觉（128 图标 + 大距离 + 路名）｜分隔线｜
     * ETA 纵列（预计到达/时刻/剩余/车速）｜分隔线｜2×2 功能块（地图/搜索/回家/公司）。
     */
    private void buildCockpit() {
        Context c = getContext();
        LinearLayout ck = new LinearLayout(c);
        cockpitPanel = ck;
        ck.setOrientation(LinearLayout.HORIZONTAL);
        int pad = Ui.px(30);
        ck.setPadding(Ui.px(34), Ui.px(30), pad, Ui.px(30));
        ck.setGravity(Gravity.CENTER_VERTICAL);

        // --- 转向主视觉 ---
        LinearLayout turnCol = new LinearLayout(c);
        turnCol.setOrientation(LinearLayout.VERTICAL);
        turnCol.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        ck.addView(turnCol, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 3.6f));
        panelTurn = new TurnIcon(c);
        turnCol.addView(panelTurn, new LinearLayout.LayoutParams(Ui.px(128), Ui.px(128)));
        panelDist = new TextView(c);
        Design.type(panelDist, 46f, Theme.ink(), Design.medium(), -0.02f);
        panelDist.setMaxLines(1);
        panelDist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.px(14);
        turnCol.addView(panelDist, dlp);
        panelRoad = new TextView(c);
        Design.body(panelRoad, 17f, Theme.inkSecondary());
        panelRoad.setMaxLines(2);
        panelRoad.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.px(6);
        turnCol.addView(panelRoad, rlp);
        // 未导航主视觉文案（与转向读数同位切换）
        panelIdleTitle = new TextView(c);
        Design.type(panelIdleTitle, 30f, Theme.ink(), Design.medium(), -0.01f);
        panelIdleTitle.setVisibility(GONE);
        turnCol.addView(panelIdleTitle, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        panelIdleSub = new TextView(c);
        Design.body(panelIdleSub, 16f, Theme.inkSecondary());
        panelIdleSub.setVisibility(GONE);
        LinearLayout.LayoutParams islp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        islp.topMargin = Ui.px(8);
        turnCol.addView(panelIdleSub, islp);

        ck.addView(divider());

        // --- ETA / 车速 ---
        LinearLayout etaCol = new LinearLayout(c);
        etaCol.setOrientation(LinearLayout.VERTICAL);
        etaCol.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        ck.addView(etaCol, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 2.8f));
        panelEtaLabel = new TextView(c);
        Design.label(panelEtaLabel, 16f, Theme.inkTertiary());
        etaCol.addView(panelEtaLabel);
        panelArrive = new TextView(c);
        Design.type(panelArrive, 36f, Theme.ink(), Design.medium(), -0.01f);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.px(6);
        etaCol.addView(panelArrive, alp);
        panelRemain = new TextView(c);
        Design.body(panelRemain, 16f, Theme.inkSecondary());
        LinearLayout.LayoutParams rlp3 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rlp3.topMargin = Ui.px(4);
        etaCol.addView(panelRemain, rlp3);
        LinearLayout speedRow = new LinearLayout(c);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        speedRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        srlp.topMargin = Ui.px(18);
        etaCol.addView(speedRow, srlp);
        panelSpeed = new TextView(c);
        Design.type(panelSpeed, 30f, Theme.ink(), Design.medium(), -0.01f);
        speedRow.addView(panelSpeed);
        panelSpeedUnit = new TextView(c);
        Design.label(panelSpeedUnit, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = Ui.px(6);
        speedRow.addView(panelSpeedUnit, ulp);

        ck.addView(divider());

        // --- 2×2 功能块 ---
        android.widget.GridLayout grid = new android.widget.GridLayout(c);
        grid.setColumnCount(2);
        grid.setRowCount(2);
        ck.addView(grid, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 2.6f));
        cockpitTile(grid, Icons.NAV, "地图", this::onMapTap);
        cockpitTile(grid, Icons.SEARCH, "搜索", () -> DataHub.get().navi().openSearch());
        cockpitTile(grid, Icons.HOME, "回家", () -> DataHub.get().navi().goHome());
        cockpitTile(grid, Icons.WORK, "公司", () -> DataHub.get().navi().goCompany());
    }

    /** 驾驶台竖向分隔线（细、低对比，随主题 chip 色）。 */
    private View divider() {
        View v = new View(getContext());
        v.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(1)));
        panelSurfaces.add(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.px(1), LayoutParams.MATCH_PARENT);
        lp.leftMargin = Ui.px(28);
        lp.rightMargin = Ui.px(28);
        v.setLayoutParams(lp);
        return v;
    }

    /** 驾驶台 2×2 功能块：玻璃底 + 图标 + 文案，纵排。 */
    private void cockpitTile(android.widget.GridLayout grid, String icon, String label,
                             Runnable action) {
        Context c = getContext();
        TextView t = new TextView(c);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        // IconView 无法直接进 TextView 的 drawable 槽（需保持矢量描边风格），用纵排容器
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        int padV = Ui.px(14);
        col.setPadding(Ui.px(18), padV, Ui.px(18), padV);
        col.setBackground(Design.ripple(new SurfaceDrawable(Theme.LEVEL_SUBTLE, Ui.px(18)),
                Ui.px(18), 0x22FFFFFF));
        panelSurfaces.add(col);
        IconView iv = new IconView(c);
        iv.icon(icon).stroke(1.8f).color(Theme.accent()).iconScale(0.9f);
        col.addView(iv, new LinearLayout.LayoutParams(Ui.px(30), Ui.px(30)));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.px(8);
        col.addView(t, tlp);
        Design.label(t, 16f, Theme.ink());
        col.setOnClickListener(v -> postDelayed(action, 60));
        Design.press(col, 0.96f);
        android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams(
                android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
                android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED));
        glp.width = Ui.px(132);
        glp.height = Ui.px(118);
        glp.topMargin = Ui.px(10);
        glp.leftMargin = Ui.px(10);
        grid.addView(col, glp);
        panelActionRows.add(col);
        panelActionIcons.add(iv);
        panelActionTexts.add(t);
    }

    // ================= 悬浮球展开/收起 =================

    private void setFabOpen(boolean open) {
        if (fabOpen == open) return;
        fabOpen = open;
        ballIcon.animate().rotation(open ? 45f : 0f)
                .setDuration(Design.DUR_BASE).setInterpolator(Design.spring()).start();
        render();

        if (open) {
            fabScrim.setVisibility(VISIBLE);
            fabScrim.setAlpha(0f);
            fabScrim.animate().alpha(1f).setDuration(Design.DUR_FAST).start();
            fabRail.setVisibility(VISIBLE);
            for (int i = 0; i < fabRail.getChildCount(); i++) {
                View item = fabRail.getChildAt(i);
                item.animate().cancel();
                item.setAlpha(0f);
                item.setTranslationX(Ui.px(16));
                item.setScaleX(0.9f);
                item.setScaleY(0.9f);
                item.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(i * 32L)
                        .setDuration(Design.DUR_BASE)
                        .setInterpolator(Design.spring()).start();
            }
        } else {
            for (int i = 0; i < fabRail.getChildCount(); i++) {
                View item = fabRail.getChildAt(i);
                item.animate().cancel();
                item.animate().alpha(0f).translationX(Ui.px(12)).scaleX(0.94f).scaleY(0.94f)
                        .setDuration(Design.DUR_FAST).start();
            }
            fabScrim.animate().alpha(0f).setDuration(Design.DUR_FAST)
                    .withEndAction(() -> fabScrim.setVisibility(GONE)).start();
            postDelayed(() -> {
                if (!fabOpen) fabRail.setVisibility(GONE);
            }, Design.DUR_FAST + 20);
        }
    }

    // ================= 真实地图纹理 =================

    private final TextureView.SurfaceTextureListener surfaceListener = new TextureView.SurfaceTextureListener() {
        @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
            releaseMapSurface();
            showRealMap(false);
            lastFrameTs = Long.MIN_VALUE;
            // 显式固定生产端缓冲区尺寸：高德 nativeSurfaceSize() 读的就是它，必须与窗格一致
            st.setDefaultBufferSize(width, height);
            mapSurface = new Surface(st);
            mapBoundW = width;
            mapBoundH = height;
            syncMapSurface();
        }

        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
            if (width <= 0 || height <= 0) return;
            // 与库存一致：尺寸变化不做任何重挂。高德对同一个 Surface 只建一次渲染层，
            // remove+add 反而会让纹理停在最后一帧；改尺寸走整卡重建，拿新的 SurfaceTexture。
            if (width != mapBoundW || height != mapBoundH) {
                L.i("navi map texture resize " + mapBoundW + "x" + mapBoundH
                        + " -> " + width + "x" + height + " (keep surface)");
                mapBoundW = width;
                mapBoundH = height;
            }
        }

        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
            releaseMapSurface();
            return true;
        }

        @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
            // 注意：窗口重绘（切回桌面/暂停恢复）时这个回调也会触发，不代表来了新帧。
            // 用 SurfaceTexture 的时间戳区分「真新帧」和「仅重绘」，否则会把冻住的
            // 地图误判成“已经出帧”，降级图和停滞检测都会失效。
            long ts;
            try {
                ts = st == null ? 0 : st.getTimestamp();
            } catch (Throwable t) {
                ts = 0; // ST 异常时退回「重绘即帧」旧语义
            }
            boolean newFrame = ts != lastFrameTs;
            lastFrameTs = ts;
            if (!newFrame && ts != 0) return; // 同一帧的重绘：忽略
            if (ts == 0 && !AmapMapClient.get().available()) return; // 无高德：保留降级图
            AmapMapClient.get().noteFrame();
            showRealMap(true);
        }
    };

    private final AmapMapClient.Listener mapListener = new AmapMapClient.Listener() {
        @Override public void onMapServiceChanged(boolean connected) {
            if (!connected) showRealMap(false);
        }

        @Override public void onMapFirstFrame() {
            showRealMap(true);
        }
    };

    private void syncMapSurface() { syncMapSurface(false); }

    private void syncMapSurface(boolean force) {
        if (mapSurface == null) return;
        final Surface s = mapSurface;
        // 等本次布局/绘制稳定后再下发：高德在 addSurface 时按 Surface 当前尺寸建渲染层
        post(() -> {
            if (mapSurface != s || !s.isValid()) return;
            AmapMapClient.get().attach(getContext());
            L.i("navi map bind " + mapTexture.getWidth() + "x" + mapTexture.getHeight()
                    + " mode=" + WidgetSpec.naviSizeName(sizeMode) + (force ? " (reload)" : ""));
            AmapMapClient.get().requestSurface(s, MAP_SURFACE_TYPE, force);
        });
    }

    /**
     * 卡片是否真的画在屏幕上：Workspace 用 scrollTo 翻页，别的页里的 TextureView 不参与绘制，
     * 也就不会回调 onSurfaceTextureUpdated —— 没帧不等于地图停了。
     */
    private boolean isMapOnScreen() {
        if (!isShown() || !isAttachedToWindow()) return false;
        android.graphics.Rect r = new android.graphics.Rect();
        return getGlobalVisibleRect(r) && r.width() > 0 && r.height() > 0;
    }

    private void releaseMapSurface() {
        if (mapSurface != null) {
            AmapMapClient.get().releaseSurface(mapSurface, MAP_SURFACE_TYPE);
            mapSurface.release();
            mapSurface = null;
        }
        mapBoundW = mapBoundH = 0;
        showRealMap(false);
    }

    private void showRealMap(boolean on) {
        mapView.setVisibility(on ? GONE : VISIBLE);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AmapMapClient client = AmapMapClient.get();
        client.attach(getContext());
        client.addListener(mapListener);
        // 停滞判定：卡片在屏 + 导航中才把无帧当异常；静止地图不出帧是正常现象。
        // 这里仍按 navigating（而非 showGuidance）判定：失鲜只说明 UI 不展示旧读数，
        // 高德若仍在后台导航，地图画面本应继续更新，停滞恢复逻辑不应被降级打断。
        client.setFrameExpectation(new AmapMapClient.FrameExpectation() {
            @Override public boolean isNavigating() { return DataHub.get().navi.navigating; }
            @Override public boolean isVisible() { return isMapOnScreen(); }
        });
        if (mapSurface != null && mapSurface.isValid()) {
            // 视图重新挂回窗口：对齐库存 onAttached 的 "reload"，刷新可能僵住的纹理
            syncMapSurface(true);
        } else if (mapTexture != null && mapTexture.isAvailable()) {
            syncMapSurface(false);
        }
    }

    @Override protected void onDetachedFromWindow() {
        AmapMapClient.get().setFrameExpectation(null);
        AmapMapClient.get().removeListener(mapListener);
        releaseMapSurface();
        super.onDetachedFromWindow();
    }

    private void onMapTap() {
        // 点地图/信息条：拉起高德地图主界面（与库存桌面一致）
        L.i("navi map tap → wakeMap");
        if (DataHub.get().navi().wakeMap()) return;
        L.w("navi map tap: wakeMap failed");
        String msg = "地图服务不可用，未能唤醒";
        if (getContext() instanceof com.janeluo.launcher.ui.HomeActivity) {
            ((com.janeluo.launcher.ui.HomeActivity) getContext()).toast(msg);
        } else {
            android.widget.Toast.makeText(getContext(), msg, android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.NAVI_CHANGE_INFO, EventConstant.NAVI_CHANGE_STATE,
                EventConstant.NAVI_HOME_ADDRESS, EventConstant.NAVI_COMPANY_ADDRESS,
                EventConstant.NAVI_ALTITUDE, EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    /** 导航三档都是带纹理的大卡：统一卡片圆角（SIZE_WIDE 的细条小圆角语义不适用）。 */
    @Override protected float surfaceRadius() {
        return Ui.px(Design.R_CARD);
    }

    /**
     * 编辑态：卡片右下角是本卡的「尺寸 / 移除」工具条，悬浮球和它抢位置，
     * 这里把球/引导/展开面板一并收起，退出编辑再还原。
     */
    @Override public void setEditDrag(boolean editing, EditDragCallback cb) {
        super.setEditDrag(editing, cb);
        if (editing) {
            if (fabOpen) setFabOpen(false);
            fabRail.setVisibility(GONE);
            fabScrim.setVisibility(GONE);
            ball.setVisibility(GONE);
            hint.setVisibility(GONE);
        } else {
            ball.setVisibility(VISIBLE);
            render();
        }
    }

    @Override protected int surfaceLevel() { return Theme.LEVEL_HERO; }

    /** 地图纹理铺满卡片，底板描边被盖住：交给 foreground 收边。 */
    @Override protected boolean bleedsSurface() { return true; }

    private void render() {
        NaviState n = DataHub.get().navi;
        showContent();
        // 唯一可见性判据：导航中且引导数据未失鲜（失鲜只降级可见性，不销毁数据）
        boolean nav = n.showGuidance();

        ballIcon.color(nav ? Theme.accent() : 0xFFF3F6FB);
        if (mapTint != null) {
            mapTint.setBackgroundColor(Theme.isDark() ? 0x26000000 : 0x00000000);
        }
        // 导航信息胶囊只在导航中出现；展开功能球时让位
        guideBar.setVisibility(nav ? VISIBLE : GONE);
        guideBar.setAlpha(fabOpen ? 0f : 1f);
        // 用户要求 idle 只留「+」：不再显示“去哪儿？”提示。
        hint.setVisibility(GONE);

        if (nav) {
            turnIcon.setTurn(n.turnType);
            turnDist.setText(n.residueDistance == null || n.residueDistance.isEmpty()
                    ? "继续前行" : n.residueDistance);
            turnRoad.setText(n.nextRouteName == null || n.nextRouteName.isEmpty()
                    ? "沿当前道路行驶" : n.nextRouteName);
            arrive.setText(n.arriveTime == null || n.arriveTime.isEmpty() ? "—" : n.arriveTime);
            remain.setText(n.remainDistance == null || n.remainDistance.isEmpty()
                    ? "预计到达" : "剩余 " + n.remainDistance);
            if (pureMap) {
                // 纯地图档：车速收在导航胶囊里；12×3 驾驶台有自己的车速读数
                String sp = validSpeedKmh();
                speedChip.setText(sp == null ? "" : sp + " km/h");
                speedChip.setVisibility(sp == null ? GONE : VISIBLE);
            }
        }
        renderPanel(nav);
        renderPanelTheme();
    }

    /**
     * 当前车速读数（km/h），无有效值时返回 null。
     *
     * <p>唯一来源是 {@link VehicleState}：即 PRODUCT-12 的换算链路（VHAL
     * {@code 0x11600207} 经 {@code speedWithQnx}、adapter 0.1km/h 定点兜底，VHAL 10s 内优先），
     * 与悬浮球 {@code BallStyle.SPEED} 同口径。本轮只做口径对齐——实车读数偏差要拿
     * {@code vehicle aptiv speed=} / {@code vehicle adapter speed raw=} 日志与仪表对照才能定位。
     */
    private static String validSpeedKmh() {
        VehicleState v = DataHub.get().vehicle;
        return v.speedValid ? String.valueOf(v.vehicle_speed) : null;
    }

    /** 驾驶台读数（无面板的纯地图档直接跳过）。 */
    private void renderPanel(boolean nav) {
        if (pureMap) return;
        NaviState n = DataHub.get().navi;
        String speedText = validSpeedKmh();
        if (speedText == null) speedText = "—";

        if (panelTurn != null) panelTurn.setTurn(nav ? n.turnType : 0);
        boolean showNav = nav;
        if (panelDist != null) panelDist.setVisibility(showNav ? VISIBLE : GONE);
        if (panelRoad != null) panelRoad.setVisibility(showNav ? VISIBLE : GONE);
        if (panelEtaLabel != null) {
            panelEtaLabel.setVisibility(showNav ? VISIBLE : GONE);
            panelEtaLabel.setText("预计到达");
        }
        if (panelArrive != null) panelArrive.setVisibility(showNav ? VISIBLE : GONE);
        if (panelRemain != null) panelRemain.setVisibility(showNav ? VISIBLE : GONE);
        if (panelSpeed != null) panelSpeed.setVisibility(showNav ? VISIBLE : GONE);
        if (panelSpeedUnit != null) {
            panelSpeedUnit.setVisibility(showNav ? VISIBLE : GONE);
            panelSpeedUnit.setText("km/h");
        }
        if (panelIdleTitle != null) panelIdleTitle.setVisibility(showNav ? GONE : VISIBLE);
        if (panelIdleSub != null) panelIdleSub.setVisibility(showNav ? GONE : VISIBLE);
        // 驾驶台档未导航时保留功能块（停车场景直达）
        for (View v : panelActionRows) v.setVisibility(VISIBLE);

        if (showNav) {
            if (panelDist != null) {
                panelDist.setText(n.residueDistance == null || n.residueDistance.isEmpty()
                        ? "继续前行" : n.residueDistance);
            }
            if (panelRoad != null) {
                panelRoad.setText(n.nextRouteName == null || n.nextRouteName.isEmpty()
                        ? "沿当前道路行驶" : n.nextRouteName);
            }
            if (panelArrive != null) {
                panelArrive.setText(n.arriveTime == null || n.arriveTime.isEmpty()
                        ? "—" : n.arriveTime);
            }
            if (panelRemain != null) {
                panelRemain.setText(n.remainDistance == null || n.remainDistance.isEmpty()
                        ? "等待路线计算" : "剩余 " + n.remainDistance);
            }
            if (panelSpeed != null) panelSpeed.setText(speedText);
        } else {
            if (panelIdleTitle != null) panelIdleTitle.setText("去哪儿？");
            if (panelIdleSub != null) {
                panelIdleSub.setText("点右侧功能直达，或点地图打开高德");
            }
        }
    }

    /** 面板主题刷新（文本色随 token，玻璃底固定/半自适应）。 */
    private void renderPanelTheme() {
        if (pureMap) return;
        if (panelDist != null) panelDist.setTextColor(Theme.ink());
        if (panelRoad != null) panelRoad.setTextColor(Theme.inkSecondary());
        if (panelEtaLabel != null) panelEtaLabel.setTextColor(Theme.inkTertiary());
        if (panelArrive != null) panelArrive.setTextColor(Theme.ink());
        if (panelRemain != null) panelRemain.setTextColor(Theme.inkSecondary());
        if (panelSpeed != null) panelSpeed.setTextColor(Theme.ink());
        if (panelSpeedUnit != null) panelSpeedUnit.setTextColor(Theme.inkTertiary());
        if (panelIdleTitle != null) panelIdleTitle.setTextColor(Theme.ink());
        if (panelIdleSub != null) panelIdleSub.setTextColor(Theme.inkSecondary());
        for (int i = 0; i < panelActionRows.size(); i++) {
            panelActionIcons.get(i).color(Theme.inkSecondary());
            panelActionTexts.get(i).setTextColor(Theme.ink());
        }
        for (View v : panelSurfaces) {
            if (v instanceof FrameLayout || v instanceof LinearLayout) continue;
            v.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(1)));
        }
    }

    @Override public void onThemeChanged() {
        guideBar.setBackground(new SurfaceDrawable(Theme.LEVEL_DOCK, Ui.px(20)));
        ball.setBackground(Design.ripple(glass(BALL_BG, BALL_D / 2f), Ui.px(BALL_D / 2f), 0x33FFFFFF));
        ballIcon.color(DataHub.get().navi.showGuidance() ? Theme.accent() : 0xFFF3F6FB);
        hint.setBackground(Design.ripple(glass(0xB3101622, 15), Ui.px(15), 0x2EFFFFFF));
        for (int i = 0; i < actionPills.size(); i++) {
            actionPills.get(i).setBackground(Design.ripple(
                    glass(ACTION_BG, ACTION_H / 2f), Ui.px(ACTION_H / 2f), 0x2EFFFFFF));
            actionIcons.get(i).color(0xFFA8B5C8);
            actionTexts.get(i).setTextColor(0xFFF3F6FB);
        }
        for (View v : panelSurfaces) {
            if (v instanceof FrameLayout || v instanceof LinearLayout) {
                v.setBackground(new SurfaceDrawable(Theme.LEVEL_SUBTLE, Ui.px(16)));
            }
        }
        render();
    }

    /**
     * 引导胶囊横向行：按 {@link NaviGuideLayout} 的优先级分配宽度后，以 EXACTLY 回测子 View。
     *
     * <p>默认 LinearLayout 在 AT_MOST 宽度下按“剩余空间”顺序回测 WRAP_CONTENT 子项，长 ETA 会把
     * 后面的项挤到很小；这里先自然测量拿到距离/ETA 的真实宽度，再把宽度分配交给纯策略：
     * 距离整段保留 → 车速 → ETA（不够才压缩）→ 路名（吃剩余空间）。
     */
    static final class GuideRow extends LinearLayout {
        private TextView distView, roadView;

        GuideRow(Context c) {
            super(c);
            setBaselineAligned(false);
        }

        void bindPriorityViews(TextView dist, TextView road) {
            distView = dist;
            roadView = road;
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int count = getChildCount();
            final int widthMode = MeasureSpec.getMode(widthMeasureSpec);
            final int widthSize = MeasureSpec.getSize(widthMeasureSpec);
            final int heightMode = MeasureSpec.getMode(heightMeasureSpec);
            final int heightSize = MeasureSpec.getSize(heightMeasureSpec);
            final int padL = getPaddingLeft(), padR = getPaddingRight();
            final int padT = getPaddingTop(), padB = getPaddingBottom();
            final int childHeightSpec = heightMode == MeasureSpec.UNSPECIFIED
                    ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                    : MeasureSpec.makeMeasureSpec(Math.max(0, heightSize - padT - padB),
                            MeasureSpec.AT_MOST);

            final int[] natW = new int[count];
            final boolean[] visible = new boolean[count];
            int marginsW = 0;
            int maxH = 0;
            for (int i = 0; i < count; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                visible[i] = true;
                child.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                        childHeightSpec);
                natW[i] = child.getMeasuredWidth();
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) child.getLayoutParams();
                marginsW += lp.leftMargin + lp.rightMargin;
                maxH = Math.max(maxH, child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
            }

            // 子项固定顺序：0 转向图标 / 1 距离+路名 / 2 ETA+剩余 / 3 车速 chip
            int iconW = count > 0 && visible[0] ? natW[0] : 0;
            int distW = distView != null ? distView.getMeasuredWidth() : 0;
            int roadW = roadView != null ? roadView.getMeasuredWidth() : 0;
            int etaW = count > 2 && visible[2] ? natW[2] : 0;
            int speedW = count > 3 && visible[3] ? natW[3] : 0;
            int contentWidth = widthMode == MeasureSpec.UNSPECIFIED
                    ? Integer.MAX_VALUE / 4
                    : Math.max(0, widthSize - padL - padR);
            NaviGuideLayout.Widths w = NaviGuideLayout.allocate(contentWidth, iconW, marginsW,
                    distW, roadW, etaW, speedW);

            final int[] finalW = new int[count];
            if (count > 0 && visible[0]) finalW[0] = iconW;
            if (count > 1 && visible[1]) finalW[1] = w.gtext;
            if (count > 2 && visible[2]) finalW[2] = w.eta;
            if (count > 3 && visible[3]) finalW[3] = w.speed;

            maxH = 0;
            for (int i = 0; i < count; i++) {
                if (!visible[i]) continue;
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(finalW[i], MeasureSpec.EXACTLY),
                        childHeightSpec);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) child.getLayoutParams();
                maxH = Math.max(maxH, child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
            }

            int totalW = padL + padR + iconW + marginsW + w.gtext + w.eta + w.speed;
            setMeasuredDimension(
                    resolveSizeAndState(totalW, widthMeasureSpec, 0),
                    resolveSizeAndState(maxH + padT + padB, heightMeasureSpec, 0));
        }
    }

    /** 转向箭头：粗描边 + 发光圆底，随转向语义切换。 */
    static final class TurnIcon extends View {
        private int turn;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        TurnIcon(Context c) { super(c); }

        void setTurn(int t) {
            if (turn != t) {
                // 只在转向语义变化时做一次 220ms 回弹，不持续呼吸。
                animate().cancel();
                setScaleX(0.9f);
                setScaleY(0.9f);
                animate().scaleX(1f).scaleY(1f)
                        .setDuration(Design.DUR_SLOW)
                        .setInterpolator(Design.easeOut())
                        .start();
            }
            turn = t;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Design.alpha(Theme.accent(), 36));
            canvas.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.px(4.4f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(Theme.accent());
            float u = r * 0.46f;
            path.reset();
            switch (turn) {
                case 1: // 左转
                    path.moveTo(cx + u * 0.8f, cy + u);
                    path.lineTo(cx + u * 0.8f, cy - u * 0.2f);
                    path.quadTo(cx + u * 0.8f, cy - u, cx, cy - u);
                    path.lineTo(cx - u * 0.8f, cy - u);
                    path.moveTo(cx - u * 0.2f, cy - u * 1.7f);
                    path.lineTo(cx - u * 0.9f, cy - u);
                    path.lineTo(cx - u * 0.2f, cy - u * 0.3f);
                    break;
                case 2: // 右转
                    path.moveTo(cx - u * 0.8f, cy + u);
                    path.lineTo(cx - u * 0.8f, cy - u * 0.2f);
                    path.quadTo(cx - u * 0.8f, cy - u, cx, cy - u);
                    path.lineTo(cx + u * 0.8f, cy - u);
                    path.moveTo(cx + u * 0.2f, cy - u * 1.7f);
                    path.lineTo(cx + u * 0.9f, cy - u);
                    path.lineTo(cx + u * 0.2f, cy - u * 0.3f);
                    break;
                case 3: // 掉头
                    path.moveTo(cx - u * 0.7f, cy + u);
                    path.lineTo(cx - u * 0.7f, cy - u * 0.3f);
                    path.cubicTo(cx - u * 0.7f, cy - u * 1.3f, cx + u * 0.7f, cy - u * 1.3f,
                            cx + u * 0.7f, cy - u * 0.3f);
                    path.lineTo(cx + u * 0.7f, cy + u * 0.2f);
                    path.moveTo(cx + u * 0.1f, cy - u * 0.5f);
                    path.lineTo(cx + u * 0.7f, cy + u * 0.2f);
                    path.lineTo(cx + u * 1.3f, cy - u * 0.5f);
                    break;
                case 4: // 环岛
                    path.addArc(cx - u, cy - u, cx + u, cy + u, 200, 250);
                    path.moveTo(cx + u * 0.1f, cy - u * 1.1f);
                    path.lineTo(cx + u * 1.1f, cy - u);
                    path.lineTo(cx + u * 0.2f, cy - u * 0.35f);
                    break;
                default: // 直行
                    path.moveTo(cx, cy + u);
                    path.lineTo(cx, cy - u);
                    path.moveTo(cx - u * 0.7f, cy - u * 0.35f);
                    path.lineTo(cx, cy - u);
                    path.lineTo(cx + u * 0.7f, cy - u * 0.35f);
                    break;
            }
            canvas.drawPath(path, p);
        }
    }
}

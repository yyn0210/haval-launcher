package com.janeluo.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewParent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.adapter.AmapMapClient;
import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.service.LauncherService;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.OverlayAnim;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.ui.control.ControlCenterView;
import com.janeluo.launcher.ui.edit.CardEditChrome;
import com.janeluo.launcher.ui.edit.DragController;
import com.janeluo.launcher.ui.edit.EditModeController;
import com.janeluo.launcher.ui.edit.EditOverlay;
import com.janeluo.launcher.wallpaper.WallpaperLayer;
import com.janeluo.launcher.widget.WidgetCard;
import com.janeluo.launcher.widget.WidgetFactory;
import com.janeluo.launcher.widget.WidgetSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 主页（HOME）：DragLayer 分层 —— 壁纸层(z0) < 卡片层(Workspace) < 页指示器 < Dock < 浮层 < 编辑控件 < Toast。
 * 状态栏区 0-40 不被浮层覆盖；长按空白 800ms 进入编辑态；驾驶锁（>5km/h）禁入编辑/壁纸应用/布局重置/HOME 切换。
 *
 * 编辑态职责拆分（2026-11-12 重构）：状态机与驾驶锁动态中断在 {@link EditModeController}，
 * 拖拽全链路在 {@link DragController}；本类只保留装配触发（CardEditChrome/卡片重建）与持久化时机。
 */
public class HomeActivity extends Activity implements EditModeController.Host {
    public static final int EV_CLOSE_OVERLAYS = 429;      // DockReceiver → 关闭浮层
    public static final int EV_LAYOUT_EXTERNAL = 430;     // 外部布局变更（快捷方式安装）
    public static final int EV_USB_REFRESH = 431;

    private static final long LONG_PRESS_MS = 800;
    private static final int DOCK_H = Dock.HEIGHT;   // 96（栏体 72 垂直居中，无英文键标注行）

    private FrameLayout dragLayer;
    /** 语音浮层（常驻最上层，默认隐藏；由语音助手状态广播驱动显示）。 */
    private com.janeluo.launcher.ui.voice.VoiceOverlay voiceOverlay;
    private WallpaperLayer wallpaperLayer;
    private Workspace workspace;
    private PageIndicator pageIndicator;
    private Dock dock;
    private View statusRail;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int lastThemeMode = -1;
    /** AUTO 无大灯信号时按时间兜底：每分钟检查一次，跨过 7:00/18:00 才发主题事件。 */
    private final Runnable themeClockTick = new Runnable() {
        @Override public void run() {
            if (Theme.override() == Theme.MODE_AUTO) {
                int m = Theme.mode();
                if (lastThemeMode != -1 && m != lastThemeMode) {
                    EventCenter.sendEvent(EventConstant.EVENT_THEME_CHANGE);
                }
                lastThemeMode = m;
            } else {
                lastThemeMode = Theme.mode();
            }
            main.postDelayed(this, 60_000);
        }
    };
    private View currentOverlay;
    private ToastView toastView;

    // 编辑态：状态机 + 拖拽控制器（2026-11-12 自本类迁出重构）
    private EditModeController editController;
    private DragController dragController;
    private View editOverlayView;
    private View lastAddedCard; // 连续添加落位感知：从画廊返回编辑态时脉冲指引视线

    // 撤销队列（M5）：连续删除合并展示，一次撤销全部恢复
    private final List<LauncherDb.Favorite> undoSnapshots = new ArrayList<>();
    private View undoBar;
    private int undoTimerToken;
    /** 编辑拖拽调试广播（仅演示模式）：see {@link com.janeluo.launcher.util.EditDragDebug} */
    private final android.content.BroadcastReceiver debugDragReceiver = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, android.content.Intent i) {
            if (!DataHub.get().demoMode()) return;
            float[] s = com.janeluo.launcher.util.EditDragDebug.parse(i.getStringExtra("start"));
            float[] e = com.janeluo.launcher.util.EditDragDebug.parse(i.getStringExtra("edge"));
            float[] t = com.janeluo.launcher.util.EditDragDebug.parse(i.getStringExtra("target"));
            if (s == null || e == null || t == null) return;
            if (!isEditMode()) tryEnterEdit();
            main.postDelayed(() -> com.janeluo.launcher.util.EditDragDebug.run(
                    s[0], s[1], e[0], e[1], t[0], t[1]), 400);
        }
    };

    private final EventCenter.EventInterface systemEvents = new EventCenter.EventInterface() {
        @Override public int[] getAcceptIds() {
            return new int[]{EV_CLOSE_OVERLAYS, EV_LAYOUT_EXTERNAL, EventConstant.EVENT_WALLPAPER,
                    EventConstant.SETTING_CHANGE_STATE, EventConstant.EVENT_TOAST};
        }
        @Override public void onReceive(EventCenter.Event e) {
            if (e.id == EV_CLOSE_OVERLAYS) {
                closeOverlay();
                if (voiceOverlay != null && voiceOverlay.isShowing()) {
                    com.janeluo.launcher.voice.VoiceAssistant.get().dismiss();
                }
            }
            else if (e.id == EV_LAYOUT_EXTERNAL) rebuildPages();
            else if (e.id == EventConstant.EVENT_TOAST) {
                if (e.data != null) toast(String.valueOf(e.data));
            }
            else if (e.id == EventConstant.EVENT_WALLPAPER) {
                wallpaperLayer.loadActive(); // 含取色与深浅色 token 热切换
                applyStatusBarColor();
            }
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        L.i("HomeActivity onCreate");
        Ui.init(this);
        DataHub.get().init(this);
        startService(new Intent(this, LauncherService.class));

        dragLayer = new FrameLayout(this);
        setContentView(dragLayer);
        dragLayer.setBackgroundColor(Color.BLACK);
        hideOriginalDock();

        // z0 壁纸层
        wallpaperLayer = new WallpaperLayer(this);
        dragLayer.addView(wallpaperLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // z1 卡片层：高度跟窗口走（底部留 96px 给 Dock）。
        // 不能用 DisplayMetrics.heightPixels——车机会扣掉 80px 系统状态栏，但窗口按
        // LAYOUT_FULLSCREEN 仍画到 720，差出来的 80px 会把底排卡片截在 Dock 上方。
        workspace = new Workspace(this);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        wlp.bottomMargin = Ui.px(DOCK_H);
        dragLayer.addView(workspace, wlp);
        workspace.setScrollListener(new Workspace.ScrollListener() {
            @Override public void onPageScrolled(float fraction, int page) {
                wallpaperLayer.onWorkspaceScroll(fraction);
                if (pageIndicator != null) pageIndicator.setCurrent(Math.round(fraction));
            }
            @Override public void onPageSettled(int page) {
                if (pageIndicator != null) pageIndicator.setPages(workspace.pageCount(), page, p -> workspace.snapToPage(p));
                LauncherDb.get(HomeActivity.this).putSetting("current_page", String.valueOf(page));
            }
        });
        workspace.setOnLongClickListener(v -> {
            if (!isEditMode()) { main.postDelayed(this::tryEnterEdit, 0); return true; }
            return false;
        });
        // 编辑态单击空白退出（主流桌面肌肉记忆）
        workspace.setOnEmptyClickListener(() -> { if (isEditMode()) exitEdit(); });
        // 长按空白 800ms
        workspace.setOnTouchListener(new LongPressDetector());
        // 编辑态控制器（状态机 + 拖拽），须先于 rebuildPages 创建（卡片交互回调依赖）
        editController = new EditModeController(this);
        dragController = new DragController(this, workspace, dragLayer);
        rebuildPages();

        // z2/z3 Dock（含右侧页指示器；96 高，栏体 72 垂直居中）
        dock = new Dock(this, this);
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(DOCK_H), Gravity.BOTTOM);
        dragLayer.addView(dock, dockLp);
        pageIndicator = dock.pageIndicator();
        // 冷启动页数/当前页同步（rebuildPages 发生时指示器尚不存在）
        pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));

        // Toast 层
        toastView = new ToastView(this);
        toastView.setVisibility(View.GONE);
        dragLayer.addView(toastView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 语音浮层：常驻最上层（在 Toast 之前加入，随后 bringToFront 保证在浮层之上）
        voiceOverlay = new com.janeluo.launcher.ui.voice.VoiceOverlay(this);
        dragLayer.addView(voiceOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        voiceOverlay.bringToFront();
        com.janeluo.launcher.voice.VoiceAssistant.get().attachHome(this);

        EventCenter.register(systemEvents);
        // 编辑拖拽调试手势广播（演示模式门禁，见 EditDragDebug）
        try {
            registerReceiver(debugDragReceiver,
                    new android.content.IntentFilter("com.janeluo.launcher.action.DEBUG_EDIT_DRAG"));
        } catch (Throwable t) {
            L.e("register debug drag receiver", t);
        }
        EventCenter.sendEvent(EventConstant.EVENT_THEME_CHANGE);

        if (!DataHub.get().firstBootDone()) {
            showFirstBootDialog();
        } else if (!com.janeluo.launcher.util.HomeSwitcher.wasAsked(this)) {
            // 升级用户：以前只弹过「去系统设置」的引导，这里补一次真正的设为默认
            main.postDelayed(() -> { if (!isFinishing()) showFirstBootDialog(); }, 600);
        }
        // 用户选过「设为默认」但偏好被 ROM 清掉时自愈；放到首帧之后避免拖慢启动
        main.post(() -> {
            try {
                if (com.janeluo.launcher.util.HomeSwitcher.optedIn(this)
                        && !com.janeluo.launcher.util.HomeSwitcher.isSelfDefault(this)) {
                    com.janeluo.launcher.util.HomeSwitcher.setDefault(this,
                            com.janeluo.launcher.util.HomeSwitcher.self(this));
                }
            } catch (Throwable ignored) {}
        });
        GwmAdapterClient.getInstance().registerServiceStateListener(new GwmAdapterClient.ServiceStateListener() {
            @Override public void onServiceConnected() { EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE); }
            @Override public void onServiceDisconnected() { }
        });
    }

    /** 长按空白 800ms 进入编辑态 */
    private final class LongPressDetector implements View.OnTouchListener {
        private Runnable pending;
        private float downX, downY;

        @Override public boolean onTouch(View v, android.view.MotionEvent e) {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY();
                    pending = () -> { if (!isEditMode()) tryEnterEdit(); };
                    main.postDelayed(pending, LONG_PRESS_MS);
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (pending != null && (Math.abs(e.getX() - downX) > Ui.px(24) || Math.abs(e.getY() - downY) > Ui.px(24))) {
                        main.removeCallbacks(pending); pending = null;
                    }
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (pending != null) { main.removeCallbacks(pending); pending = null; }
                    break;
                default: break;
            }
            return false; // 不消费，让子视图/翻页逻辑继续
        }
    }

    // ================= 页面装配 =================

    public void rebuildPages() {
        com.janeluo.launcher.widget.WidgetCard.resetEntrance();
        workspace.removeAllViews();
        workspace.pages().clear();
        workspace.snapToPage(0); // 重建后回到第 1 页（避免残留 currentPage 越界导致空白）
        LauncherDb db = LauncherDb.get(this);
        List<LauncherDb.Favorite> items = db.loadFavorites();
        if (items.isEmpty()) {
            items = defaultLayout();
            for (LauncherDb.Favorite f : items) db.insertFavorite(f);
            db.putSetting("ui_layout_version", String.valueOf(LAYOUT_VERSION));
            items = db.loadFavorites();
        } else if (migrateLayout(db, items)) {
            // 旧默认布局 → v3「64px 仪表带 + 12×3」默认布局（仅当用户没改过布局时迁移）
            items = db.loadFavorites();
        }
        // 状态轨已提升为常驻 chrome（与 Dock 同级），从网格数据中清掉历史记录
        purgeStatusWidgets(db, items);
        // 导航卡去重：AmapMapClient 是单 Surface 通道，两张导航卡必然一张拿不到纹理
        // （实车复现：重复行导致首屏导航卡灰底、地图画给了另一页的幽灵卡）。
        dedupNaviWidgets(db, items);
        // 旧 12×4 / 自定义布局收敛到 12×3：裁剪越界跨度、消除重叠，放不下就开新页
        normalizeLayout(db, items);

        int maxScreen = 0;
        for (LauncherDb.Favorite f : items) maxScreen = Math.max(maxScreen, f.screen);
        for (int s = 0; s <= maxScreen; s++) workspace.addPage(new CellLayout(this));
        for (LauncherDb.Favorite f : items) {
            if (f.screen >= workspace.pageCount()) continue;
            View card;
            if (f.itemType == 0) {
                card = WidgetFactory.create(this, f);
            } else {
                card = makeShortcutCard(f);
            }
            if (card == null) continue;
            // 编辑态内重建（撤销删除等）：直接显示，不再重播错峰入场
            if (isEditMode() && card instanceof com.janeluo.launcher.widget.WidgetCard) {
                ((com.janeluo.launcher.widget.WidgetCard) card).suppressEntrance();
            }
            card.setTag(R.id.tag_favorite, f);
            attachCardInteractions(card, f);
            CellLayout page = workspace.page(f.screen);
            page.addView(card, new CellLayout.CellLayoutParams(f.cellX, f.cellY, f.spanX, f.spanY));
            page.rebuildOccupied();
        }
        // 恢复上次所在页（进程重启/开机后保持）
        int savedPage = 0;
        try { savedPage = Integer.parseInt(db.getSetting("current_page", "0")); } catch (Throwable ignored) {}
        workspace.snapToPage(Math.min(savedPage, workspace.pageCount() - 1));
        installStatusRail();
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
        // 撤销/外部布局变更可能在编辑态内重建页面：重建后必须重新挂编辑操作层
        if (isEditMode()) setResizeHandles(true);
    }

    /** 布局版本：4 = 12×3 网格 + 导航全高三档（2026-11-12 删 7×2 中卡，默认导航 4×3 纵向铺满）。 */
    private static final int LAYOUT_VERSION = 4;

    /**
     * 旧默认布局一次性迁移到 v4：
     * - v1（8 件：车辆条+媒体+导航+天气+时钟/胎压/蓝牙/最近）
     * - v2（6 件：占满整行的状态轨 + 地图/媒体 + 能耗/胎压/最近）
     * - v3（5 件：地图 7×2 + 媒体 5×2 + 能耗/胎压/最近，7×2 已随导航档位重构删除）
     * 用户改过布局则保留，只做后续的 12×3 收敛，避免覆盖自定义。
     */
    private boolean migrateLayout(LauncherDb db, List<LauncherDb.Favorite> items) {
        String version = db.getSetting("ui_layout_version", "0");
        if (String.valueOf(LAYOUT_VERSION).equals(version)) return false;

        boolean v1 = items.size() == 8
                && has(items, WidgetSpec.TYPE_VEHICLE, 0, 0, 12, 1)
                && has(items, WidgetSpec.TYPE_MEDIA, 0, 1, 6, 2)
                && has(items, WidgetSpec.TYPE_NAVI, 6, 1, 3, 2)
                && has(items, WidgetSpec.TYPE_WEATHER, 9, 1, 3, 2)
                && has(items, WidgetSpec.TYPE_CLOCK, 0, 3, 2, 1)
                && has(items, WidgetSpec.TYPE_TIRE, 2, 3, 2, 1)
                && has(items, WidgetSpec.TYPE_BT, 4, 3, 2, 1)
                && has(items, WidgetSpec.TYPE_RECENT, 6, 3, 4, 1);
        boolean v2 = items.size() == 6
                && has(items, WidgetSpec.TYPE_STATUS, 0, 0, 12, 1)
                && has(items, WidgetSpec.TYPE_NAVI, 0, 1, 7, 2)
                && has(items, WidgetSpec.TYPE_MEDIA, 7, 1, 5, 2)
                && has(items, WidgetSpec.TYPE_ENERGY, 0, 3, 3, 1)
                && has(items, WidgetSpec.TYPE_TIRE, 3, 3, 3, 1)
                && has(items, WidgetSpec.TYPE_RECENT, 6, 3, 6, 1);
        boolean v3 = items.size() == 5
                && has(items, WidgetSpec.TYPE_NAVI, 0, 0, 7, 2)
                && has(items, WidgetSpec.TYPE_MEDIA, 7, 0, 5, 2)
                && has(items, WidgetSpec.TYPE_ENERGY, 0, 2, 3, 1)
                && has(items, WidgetSpec.TYPE_TIRE, 3, 2, 3, 1)
                && has(items, WidgetSpec.TYPE_RECENT, 6, 2, 6, 1);

        db.putSetting("ui_layout_version", String.valueOf(LAYOUT_VERSION));
        if (v1 || v2 || v3) {
            db.clearFavorites();
            for (LauncherDb.Favorite f : defaultLayout()) db.insertFavorite(f);
            return true;
        }
        return false;
    }

    /** 状态轨已提升为常驻 chrome：清掉历史 favorites 中的状态轨记录。 */
    private void purgeStatusWidgets(LauncherDb db, List<LauncherDb.Favorite> items) {
        for (int i = items.size() - 1; i >= 0; i--) {
            LauncherDb.Favorite f = items.get(i);
            if (f.itemType == 0 && f.widgetType == WidgetSpec.TYPE_STATUS) {
                db.deleteFavorite(f.id);
                items.remove(i);
            }
        }
    }

    /**
     * 导航卡去重（自愈）：全局只保留一张（页码最小者），多余的从库和列表中删除。
     * 单 Surface 通道下多余导航卡只会是「永远灰底的幽灵卡」，没有任何可用形态。
     */
    private void dedupNaviWidgets(LauncherDb db, List<LauncherDb.Favorite> items) {
        LauncherDb.Favorite keep = null;
        List<LauncherDb.Favorite> removed = new ArrayList<>();
        for (LauncherDb.Favorite f : items) {
            if (f.itemType != 0 || f.widgetType != WidgetSpec.TYPE_NAVI) continue;
            if (keep == null || f.screen < keep.screen) {
                if (keep != null) removed.add(keep);
                keep = f;
            } else {
                removed.add(f);
            }
        }
        if (removed.isEmpty()) return;
        for (LauncherDb.Favorite f : removed) {
            if (f.id > 0) db.deleteFavorite(f.id);
            items.remove(f);
        }
        L.w("navi dedup: removed " + removed.size() + " duplicate navi card(s)");
    }

    /** 把旧 12×4 / 自定义布局收敛到 12×3：裁剪跨度、消除越界与重叠，放不下就开新页。 */
    private void normalizeLayout(LauncherDb db, List<LauncherDb.Favorite> items) {
        fixNavBounds(db, items);
        packLayoutV4(db, items);
        int pages = 1;
        for (LauncherDb.Favorite f : items) pages = Math.max(pages, Math.max(0, f.screen) + 1);
        List<boolean[][]> occ = new ArrayList<>();
        for (int i = 0; i < pages; i++) occ.add(new boolean[GridGeometry.ROWS][GridGeometry.COLS]);

        for (LauncherDb.Favorite f : items) {
            int sx = Math.max(1, Math.min(GridGeometry.COLS, f.spanX));
            int sy = Math.max(1, Math.min(GridGeometry.ROWS, f.spanY));
            int screen = Math.max(0, f.screen);
            boolean changed = sx != f.spanX || sy != f.spanY || screen != f.screen;
            int cx = f.cellX, cy = f.cellY;
            if (!fits(occ.get(screen), cx, cy, sx, sy)) {
                int[] spot = firstFree(occ, screen, sx, sy);
                if (spot == null) {
                    occ.add(new boolean[GridGeometry.ROWS][GridGeometry.COLS]);
                    screen = occ.size() - 1;
                    cx = 0; cy = 0;
                } else {
                    screen = spot[0]; cx = spot[1]; cy = spot[2];
                }
                changed = true;
            }
            if (changed) {
                f.spanX = sx; f.spanY = sy; f.screen = screen; f.cellX = cx; f.cellY = cy;
                if (f.id > 0) db.updateFavorite(f);
            }
            mark(occ.get(screen), cx, cy, sx, sy);
        }
    }

    private static boolean fits(boolean[][] occ, int cx, int cy, int sx, int sy) {
        if (cx < 0 || cy < 0 || cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        for (int y = cy; y < cy + sy; y++)
            for (int x = cx; x < cx + sx; x++)
                if (occ[y][x]) return false;
        return true;
    }

    /**
     * 导航卡档位与跨度跟随规格表（2026-11-12 全高三档：非法 sizeMode 收敛到 4×3）：
     * 旧布局里大卡占更多列时，右侧同排的卡片左移补位，避免留下空洞。
     */
    private void fixNavBounds(LauncherDb db, List<LauncherDb.Favorite> items) {
        for (LauncherDb.Favorite f : items) {
            if (f.itemType != 0 || f.widgetType != WidgetSpec.TYPE_NAVI) continue;
            // 7×2 中卡已删除：残留的非法档位（如 SIZE_MEDIUM）收敛到 4×3 纯地图，
            // 再由下方跨度表接管（NaviWidget 构造器也做了同样的兜底）。
            boolean sizeOk = false;
            for (int s : WidgetSpec.supportedSizes(WidgetSpec.TYPE_NAVI)) {
                if (s == f.sizeMode) sizeOk = true;
            }
            if (!sizeOk) {
                f.sizeMode = WidgetSpec.SIZE_LARGE_TALL;
                if (f.id > 0) db.updateFavorite(f);
            }
            int sx = WidgetSpec.spanXFor(f.widgetType, f.sizeMode);
            int sy = WidgetSpec.spanYFor(f.widgetType, f.sizeMode);
            if (f.spanX == sx && f.spanY == sy) continue;
            int freed = f.spanX - sx;
            f.spanX = sx;
            f.spanY = sy;
            if (f.id > 0) db.updateFavorite(f);
            if (freed <= 0) continue;

            boolean[][] occ = new boolean[GridGeometry.ROWS][GridGeometry.COLS];
            for (LauncherDb.Favorite o : items)
                if (o.screen == f.screen) mark(occ, o.cellX, o.cellY, o.spanX, o.spanY);
            List<LauncherDb.Favorite> movers = new ArrayList<>();
            for (LauncherDb.Favorite o : items) {
                if (o == f || o.screen != f.screen) continue;
                if (o.cellX < f.cellX + f.spanX) continue;   // 只看导航右侧
                if (o.cellY >= f.cellY + f.spanY || o.cellY + o.spanY <= f.cellY) continue;
                movers.add(o);
            }
            movers.sort((a, b) -> Integer.compare(a.cellX, b.cellX));
            for (LauncherDb.Favorite o : movers) {
                int target = o.cellX;
                for (int nx = f.cellX + f.spanX; nx < o.cellX; nx++) {
                    if (fitsIgnoring(occ, nx, o.cellY, o.spanX, o.spanY, o)) { target = nx; break; }
                }
                if (target == o.cellX) continue;
                mark(occ, o.cellX, o.cellY, o.spanX, o.spanY, false);
                o.cellX = target;
                mark(occ, target, o.cellY, o.spanX, o.spanY);
                if (o.id > 0) db.updateFavorite(o);
            }
        }
    }

    /** 与 fits 相同，但忽略 self 自身占用的格子（用于「原地左移多少格」试位）。 */
    private static boolean fitsIgnoring(boolean[][] occ, int cx, int cy, int sx, int sy,
                                        LauncherDb.Favorite self) {
        if (cx < 0 || cy < 0 || cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        for (int y = cy; y < cy + sy; y++)
            for (int x = cx; x < cx + sx; x++) {
                boolean own = x >= self.cellX && x < self.cellX + self.spanX
                        && y >= self.cellY && y < self.cellY + self.spanY;
                if (occ[y][x] && !own) return false;
            }
        return true;
    }

    /**
     * 一次性左对齐（布局 v4，只跑一次）：导航大卡 6→4 列后，把同页卡片按行左移补掉空列，
     * 之后不再干预用户排布。
     */
    private void packLayoutV4(LauncherDb db, List<LauncherDb.Favorite> items) {
        if ("1".equals(db.getSetting("ui_pack_version", "0"))) return;
        db.putSetting("ui_pack_version", "1");
        int pages = 1;
        for (LauncherDb.Favorite f : items) pages = Math.max(pages, Math.max(0, f.screen) + 1);
        for (int s = 0; s < pages; s++) {
            List<LauncherDb.Favorite> pageItems = new ArrayList<>();
            for (LauncherDb.Favorite f : items) if (f.screen == s) pageItems.add(f);
            pageItems.sort((a, b) -> a.cellY != b.cellY
                    ? Integer.compare(a.cellY, b.cellY) : Integer.compare(a.cellX, b.cellX));
            boolean[][] occ = new boolean[GridGeometry.ROWS][GridGeometry.COLS];
            for (LauncherDb.Favorite f : pageItems) {
                int sx = Math.max(1, Math.min(GridGeometry.COLS, f.spanX));
                int sy = Math.max(1, Math.min(GridGeometry.ROWS, f.spanY));
                int nx = f.cellX, ny = f.cellY;
                boolean placed = false;
                // 先尝试本行最左的空位（补掉空列）；放不下再保留原位/找任意空位
                for (int x = 0; x < f.cellX; x++) {
                    if (fits(occ, x, f.cellY, sx, sy)) { nx = x; placed = true; break; }
                }
                if (!placed && fits(occ, f.cellX, f.cellY, sx, sy)) placed = true;
                if (!placed) {
                    for (int y = 0; y < GridGeometry.ROWS && !placed; y++)
                        for (int x = 0; x + sx <= GridGeometry.COLS; x++)
                            if (fits(occ, x, y, sx, sy)) { nx = x; ny = y; placed = true; break; }
                }
                if (!placed) continue; // 放不下：留给 normalizeLayout 分页兜底
                if (nx != f.cellX || ny != f.cellY) {
                    f.cellX = nx; f.cellY = ny;
                    if (f.id > 0) db.updateFavorite(f);
                }
                f.spanX = sx;
                f.spanY = sy;
                mark(occ, nx, ny, sx, sy);
            }
        }
    }

    private static int[] firstFree(List<boolean[][]> occ, int fromScreen, int sx, int sy) {
        for (int s = fromScreen; s < occ.size(); s++) {
            boolean[][] page = occ.get(s);
            for (int y = 0; y + sy <= GridGeometry.ROWS; y++)
                for (int x = 0; x + sx <= GridGeometry.COLS; x++)
                    if (fits(page, x, y, sx, sy)) return new int[]{s, x, y};
        }
        return null;
    }

    private static void mark(boolean[][] occ, int cx, int cy, int sx, int sy) {
        mark(occ, cx, cy, sx, sy, true);
    }

    private static void mark(boolean[][] occ, int cx, int cy, int sx, int sy, boolean val) {
        for (int y = cy; y < cy + sy; y++)
            for (int x = cx; x < cx + sx; x++) occ[y][x] = val;
    }

    /** 仪表带是常驻 chrome：固定在状态栏下方、网格之上，不参与分页/编辑/持久化。 */
    private void installStatusRail() {
        if (statusRail != null) {
            dragLayer.removeView(statusRail);
            statusRail = null;
        }
        LauncherDb.Favorite railFav = new LauncherDb.Favorite();
        railFav.itemType = 0;
        railFav.widgetType = WidgetSpec.TYPE_STATUS;
        railFav.sizeMode = WidgetSpec.SIZE_WIDE;
        railFav.spanX = GridGeometry.COLS;
        railFav.spanY = 1;
        View rail = WidgetFactory.create(this, railFav);
        if (rail == null) return;
        statusRail = rail;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.px(GridGeometry.GRID_W), Ui.px(GridGeometry.RAIL_H),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        rail.setVisibility(isEditMode() ? View.GONE : View.VISIBLE);
        // 插在壁纸/工作区之上、Dock 与浮层之下
        dragLayer.addView(rail, Math.min(2, dragLayer.getChildCount()), lp);
    }

    private static boolean has(List<LauncherDb.Favorite> items, int type, int x, int y, int sx, int sy) {
        for (LauncherDb.Favorite f : items) {
            if (f.itemType == 0 && f.widgetType == type
                    && f.cellX == x && f.cellY == y && f.spanX == sx && f.spanY == sy) return true;
        }
        return false;
    }

    private View makeShortcutCard(LauncherDb.Favorite f) {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(new WidgetCard.CardDrawable(Theme.cardBg(), Theme.cardStroke(), Ui.px(Theme.R_CARD_S)));
        TextView tv = new TextView(this);
        tv.setText(f.title != null ? f.title : "");
        tv.setTextColor(Theme.textPrimary());
        tv.setTextSize(Theme.T_SUB * Ui.scale);
        tv.setGravity(Gravity.CENTER);
        card.addView(tv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // 快捷方式点击启动（intent 由「添加到桌面」/INSTALL_SHORTCUT 写入）
        if (f.intent != null && f.intent.length() > 0) {
            card.setOnClickListener(v -> {
                try {
                    Intent it = Intent.parseUri(f.intent, 0);
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(it);
                } catch (Throwable t) {
                    toast(getString(R.string.toast_open_failed));
                }
            });
        }
        return card;
    }

    /**
     * 默认布局（2026-11-16 用户实车布局）：
     * 导航 4×3（用户常用档位）｜媒体 4×2 + 越野 4×2｜
     * 底排天气 2×1 + 胎压 2×1 + 蓝牙 2×1，右下 2×1 留空（可自行放能耗/最近）。
     *
     * 仅首次安装/重置时使用；存量用户布局不迁移、不覆盖。
     */
    public static java.util.ArrayList<LauncherDb.Favorite> defaultLayout() {
        java.util.ArrayList<LauncherDb.Favorite> out = new java.util.ArrayList<>();
        out.add(fav(WidgetSpec.TYPE_NAVI, WidgetSpec.SIZE_LARGE_TALL, 0, 0, 4, 3));
        out.add(fav(WidgetSpec.TYPE_MEDIA, WidgetSpec.SIZE_MEDIUM, 4, 0, 4, 2));
        out.add(fav(WidgetSpec.TYPE_OFFROAD, WidgetSpec.SIZE_MEDIUM, 8, 0, 4, 2));
        out.add(fav(WidgetSpec.TYPE_WEATHER, WidgetSpec.SIZE_SMALL, 4, 2, 2, 1));
        out.add(fav(WidgetSpec.TYPE_TIRE, WidgetSpec.SIZE_SMALL, 6, 2, 2, 1));
        out.add(fav(WidgetSpec.TYPE_BT, WidgetSpec.SIZE_SMALL, 8, 2, 2, 1));
        return out;
    }

    private static LauncherDb.Favorite fav(int type, int size, int x, int y, int sx, int sy) {
        LauncherDb.Favorite f = new LauncherDb.Favorite();
        f.itemType = 0; f.widgetType = type; f.sizeMode = size;
        f.cellX = x; f.cellY = y; f.spanX = sx; f.spanY = sy;
        f.screen = 0;
        return f;
    }

    private void attachCardInteractions(View card, LauncherDb.Favorite f) {
        // 非编辑态长按任意卡片 → 进入编辑（主流车机肌肉记忆）；编辑态内由 WidgetCard 直接拖拽
        if (card instanceof com.janeluo.launcher.widget.WidgetCard) {
            ((com.janeluo.launcher.widget.WidgetCard) card)
                    .setLongPressListener(c -> { if (!isEditMode()) tryEnterEdit(); });
        } else {
            card.setOnLongClickListener(v -> {
                if (!isEditMode()) tryEnterEdit();
                return true;
                // 编辑态快捷方式拖拽由 setResizeHandles 挂的 OnTouchListener 驱动（DragController）
            });
        }
    }

    // ================= 编辑态（状态机委托 EditModeController，拖拽委托 DragController） =================

    public boolean isEditMode() { return editController != null && editController.isEditing(); }

    public void toggleEdit() {
        if (isEditMode()) exitEdit(); else tryEnterEdit();
    }

    public void tryEnterEdit() {
        if (isEditMode()) return;
        if (DataHub.get().drivingLocked()) {
            toast(getString(R.string.toast_driving_lock));
            return;
        }
        LocalStats.bump(this, "edit_enter");
        editController.enter();
    }

    public void enterEdit() { editController.enter(); }

    public void exitEdit() { editController.exit(); }

    // ---- EditModeController.Host 装配回调 ----
    // workspace()/dock()/toast(String) 由本类既有同名公有方法直接满足（Dock 返回类型协变）。

    @Override public void setResizeHandles(boolean on) {
        for (CellLayout page : workspace.pages()) {
            for (int i = 0; i < page.getChildCount(); i++) {
                View card = page.getChildAt(i);
                Object tag = card.getTag(R.id.tag_favorite);
                if (!(tag instanceof LauncherDb.Favorite)) continue;
                LauncherDb.Favorite f = (LauncherDb.Favorite) tag;
                FrameLayout host = (card instanceof FrameLayout) ? (FrameLayout) card : null;
                if (host == null) continue;
                if (host instanceof WidgetCard) {
                    ((WidgetCard) host).setEditDrag(on, dragController);
                } else {
                    // 快捷方式卡（非 WidgetCard）：编辑态用触摸监听驱动拖拽（原实现从未接通，本次补齐）
                    card.setOnTouchListener(on ? dragController::handleShortcutTouch : null);
                }
                View chrome = host.findViewWithTag("edit_chrome");
                if (on) {
                    if (chrome == null) {
                        CardEditChrome box = new CardEditChrome(this, f,
                                () -> cycleSize(f, host, page),
                                () -> removeFavorite(f, host));
                        box.setTag("edit_chrome");
                        host.addView(box, new FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                        chrome = box;
                    }
                    chrome.setVisibility(View.VISIBLE);
                } else if (chrome != null) {
                    host.removeView(chrome);
                }
            }
        }
    }

    @Override public void setWallpaperDim(boolean on) { wallpaperLayer.setEditDim(on); }

    @Override public View statusRail() { return statusRail; }

    @Override public void ensureEditOverlay() {
        if (editOverlayView == null) {
            editOverlayView = new EditOverlay(this);
            addOverlayInternal(editOverlayView);
        }
        currentOverlay = editOverlayView;
    }

    @Override public void removeEditOverlay() {
        // 防御：编辑态内打开的次级浮层（画廊/抽屉）必须一并移除，避免 currentOverlay 清空后残留
        if (currentOverlay != null && currentOverlay != editOverlayView
                && currentOverlay.getParent() == dragLayer) {
            dragLayer.removeView(currentOverlay);
        }
        if (editOverlayView != null) {
            dragLayer.removeView(editOverlayView);
            editOverlayView = null;
        }
        currentOverlay = null;
    }

    @Override public void persistLayout() { workspace.persistAll(); }

    @Override public void refreshPageIndicator() {
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(),
                    p -> workspace.snapToPage(p));
        }
    }

    @Override public boolean drivingLocked() { return DataHub.get().drivingLocked(); }

    @Override public String str(int resId) { return getString(resId); }

    /** 拖拽控制器查询编辑条（删除区悬停反馈） */
    public EditOverlay editOverlay() {
        return editOverlayView instanceof EditOverlay ? (EditOverlay) editOverlayView : null;
    }

    // ---- 尺寸调整（装配型操作：重建卡片实例，保留在本类） ----

    private void cycleSize(LauncherDb.Favorite f, View card, CellLayout page) {
        int next = WidgetSpec.nextSize(f.widgetType, f.sizeMode);
        if (next < 0) {
            toast(getString(R.string.toast_no_space_keep));
            return;
        }
        int nsx = WidgetSpec.spanXFor(f.widgetType, next),
                nsy = WidgetSpec.spanYFor(f.widgetType, next);
        CellLayout.CellLayoutParams lp = CellLayout.paramsOf(card);
        int oldX = lp.cellX, oldY = lp.cellY, osx = f.spanX, osy = f.spanY;
        // 先模拟摘除自身
        lp.spanX = nsx; lp.spanY = nsy;
        page.rebuildOccupied();
        // mark 中未排除自身——直接检查区域（含自身占位则回退）
        boolean free = page.isFreeWithSelf(lp.cellX, lp.cellY, nsx, nsy, card);
        if (free) {
            com.janeluo.launcher.util.L.i("cycleSize " + f.widgetType + " -> " + next + " inPlace");
            applySizeChange(page, card, f, next, lp.cellX, lp.cellY);
        } else {
            // 尝试从当前位置找新空位
            int[] pos = page.firstFreeExcluding(nsx, nsy, card);
            if (pos != null) {
                com.janeluo.launcher.util.L.i("cycleSize -> " + next + " freeAt " + pos[0] + "," + pos[1]);
                applySizeChange(page, card, f, next, pos[0], pos[1]);
            } else if (page.canPlaceWithPush(card, oldX, oldY, nsx, nsy)) {
                // 原位推挤腾位（与拖拽同语义：推得动就放，被推卡片带平移过渡）
                com.janeluo.launcher.util.L.i("cycleSize -> " + next + " pushAt " + oldX + "," + oldY);
                page.placeWithPush(card, oldX, oldY);
                applySizeChange(page, card, f, next, oldX, oldY);
            } else if (evictOverlappedAndResize(page, card, f, next, oldX, oldY, nsx, nsy)) {
                // 页面排满推不动（导航全高三档在默认布局下必然如此）：
                // 把新尺寸压到的卡片迁往其它页/新页，自身原位放大
                com.janeluo.launcher.util.L.i("cycleSize -> " + next + " evicted, rebuilt");
            } else {
                com.janeluo.launcher.util.L.w("cycleSize -> " + next + " no space, revert");
                lp.cellX = oldX; lp.cellY = oldY; lp.spanX = f.spanX = osx; lp.spanY = f.spanY = osy;
                page.rebuildOccupied();
                // 说清目标尺寸与原因：用户知道要挪走多少才能放大
                toast(getString(R.string.edit_size_no_space, nsx, nsy));
            }
        }
    }

    /**
     * 页面排满时的放大兜底（2026-11-12 导航全高三档）：把新矩形压到的卡片整体迁移——
     * 优先本页与其它已有页的空隙，放不下开新页；自身在新矩形原位放大。
     * 纯数据层改完后 rebuildPages 一次重建（卡片由 WidgetFactory 按新 sizeMode 创建），
     * 期间撤销队列不感知（尺寸切换可再 ⤡ 切回，非删除语义）。
     */
    private boolean evictOverlappedAndResize(CellLayout page, View card, LauncherDb.Favorite f,
                                             int next, int nx, int ny, int nsx, int nsy) {
        // 1. 新矩形压到的卡片（矩形相交，不含自身）
        List<LauncherDb.Favorite> evicted = new ArrayList<>();
        for (int i = 0; i < page.getChildCount(); i++) {
            View v = page.getChildAt(i);
            if (v == card) continue;
            Object tag = v.getTag(R.id.tag_favorite);
            if (!(tag instanceof LauncherDb.Favorite)) continue;
            LauncherDb.Favorite o = (LauncherDb.Favorite) tag;
            if (o.cellX < nx + nsx && o.cellX + o.spanX > nx
                    && o.cellY < ny + nsy && o.cellY + o.spanY > ny) evicted.add(o);
        }
        if (evicted.isEmpty()) return false;

        // 2. 全工作区占用快照：本页排除被迁卡片与自身；其它页照常；自身新位预占
        List<CellLayout> pages = workspace.pages();
        int selfScreen = Math.max(0, pages.indexOf(page));
        List<boolean[][]> occ = new ArrayList<>();
        for (int p = 0; p < pages.size(); p++) {
            boolean[][] g = new boolean[GridGeometry.ROWS][GridGeometry.COLS];
            CellLayout pl = pages.get(p);
            for (int i = 0; i < pl.getChildCount(); i++) {
                View v = pl.getChildAt(i);
                Object tag = v.getTag(R.id.tag_favorite);
                if (!(tag instanceof LauncherDb.Favorite)) continue;
                if (pl == page && (v == card || evicted.contains(tag))) continue;
                LauncherDb.Favorite fo = (LauncherDb.Favorite) tag;
                mark(g, fo.cellX, fo.cellY, fo.spanX, fo.spanY);
            }
            occ.add(g);
        }
        mark(occ.get(selfScreen), nx, ny, nsx, nsy);

        // 3. 被迁卡片依次找位：从本页起扫已有页空隙，扫不开新页
        List<int[]> spots = new ArrayList<>();
        for (LauncherDb.Favorite o : evicted) {
            int[] spot = firstFree(occ, 0, o.spanX, o.spanY);
            if (spot == null) {
                occ.add(new boolean[GridGeometry.ROWS][GridGeometry.COLS]);
                spot = new int[]{occ.size() - 1, 0, 0};
            }
            spots.add(spot);
            boolean[][] g = occ.get(spot[0]);
            mark(g, spot[1], spot[2], o.spanX, o.spanY);
        }

        // 4. 落库 + 整体重建（编辑操作层由 rebuildPages 重新挂载）
        LauncherDb db = LauncherDb.get(this);
        f.sizeMode = next;
        f.spanX = nsx; f.spanY = nsy;
        f.cellX = nx; f.cellY = ny;
        if (f.id > 0) db.updateFavorite(f);
        for (int i = 0; i < evicted.size(); i++) {
            LauncherDb.Favorite o = evicted.get(i);
            int[] s = spots.get(i);
            o.screen = s[0]; o.cellX = s[1]; o.cellY = s[2];
            if (o.id > 0) db.updateFavorite(o);
        }
        rebuildPages();
        workspace.persistAll();
        workspace.snapToPage(selfScreen);
        return true;
    }

    /**
     * 尺寸档位变更：组件内容/字号/地图宿主在构造期按 sizeMode 确定，必须重建卡片，
     * 仅改 CellLayoutParams 会导致导航卡切到 LARGE 后仍无真实地图纹理。
     */
    private void applySizeChange(CellLayout page, View card, LauncherDb.Favorite f,
                                 int sizeMode, int cellX, int cellY) {
        f.sizeMode = sizeMode;
        f.spanX = WidgetSpec.spanXFor(f.widgetType, sizeMode);
        f.spanY = WidgetSpec.spanYFor(f.widgetType, sizeMode);
        f.cellX = cellX; f.cellY = cellY;
        View newCard = WidgetFactory.create(this, f);
        if (newCard == null) {
            // 快捷方式等非组件卡：无需重建，仅更新占位
            CellLayout.CellLayoutParams lp = CellLayout.paramsOf(card);
            lp.cellX = cellX; lp.cellY = cellY; lp.spanX = f.spanX; lp.spanY = f.spanY;
            card.setLayoutParams(lp);
            page.rebuildOccupied();
            page.requestLayout();
            workspace.persistAll();
            return;
        }
        newCard.setTag(R.id.tag_favorite, f);
        attachCardInteractions(newCard, f);
        // 原位换卡不做入场淡入：避免中途出现「卡片消失一帧」的空档
        if (newCard instanceof WidgetCard) {
            ((WidgetCard) newCard).suppressEntrance();
        }
        int idx = page.indexOfChild(card);
        page.removeView(card);
        page.addView(newCard, idx, new CellLayout.CellLayoutParams(cellX, cellY, f.spanX, f.spanY));
        page.rebuildOccupied();
        page.requestLayout();
        // 尺寸切换过渡：新卡从 0.92 弹入（拖拽/落位同一套 easeOut 语义）
        newCard.setScaleX(0.92f); newCard.setScaleY(0.92f); newCard.setAlpha(0f);
        newCard.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(160).setInterpolator(Design.easeOut()).start();
        if (isEditMode()) setResizeHandles(true); // 新卡重挂操作层与拖拽回调
        workspace.persistAll();
    }

    // ---- 删除与撤销（M5 撤销队列：连续删除合并，一次撤销全部恢复） ----

    public void removeFavorite(LauncherDb.Favorite f, View card) {
        if (f == null || card == null) return;
        final LauncherDb.Favorite snapshot = f.copy();
        snapshot.id = 0;
        final String label = f.itemType == 1
                ? (f.title == null ? getString(R.string.edit_shortcut_default) : f.title)
                : WidgetSpec.typeLabel(f.widgetType);

        ViewParent parent = card.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(card);
            if (parent instanceof CellLayout) ((CellLayout) parent).rebuildOccupied();
        }
        LauncherDb.get(this).deleteFavorite(f.id);
        workspace.persistAll();
        showUndo(label, snapshot);
    }

    /**
     * 底部撤销条（4.2s 安全网）：连续删除时快照入队、计时刷新、文案合并为
     * 「已移除 N 个组件」；点撤销一次恢复全部，超时统一提交（清空队列）。
     */
    private void showUndo(String label, LauncherDb.Favorite snapshot) {
        undoSnapshots.add(snapshot);
        hideUndo(false); // 只移除旧条视图，快照保留
        String text = undoSnapshots.size() == 1
                ? getString(R.string.edit_removed_one, label)
                : getString(R.string.edit_removed_many, undoSnapshots.size());

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.px(20), 0, Ui.px(10), 0);
        bar.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(26)));
        bar.setElevation(Ui.px(20));

        TextView lbl = new TextView(this);
        lbl.setText(text);
        Design.body(lbl, 15f, Theme.ink());
        lbl.setMaxLines(1);
        lbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(lbl, new LinearLayout.LayoutParams(0, Ui.px(60), 1f));

        TextView undo = new TextView(this);
        undo.setText(R.string.edit_undo);
        Design.label(undo, 15f, Theme.accent());
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(Ui.px(18), 0, Ui.px(18), 0);
        undo.setBackground(Design.ripple(Design.roundRect(Theme.accentSoft(0x24), Ui.px(18)),
                Ui.px(18), 0x22FFFFFF));
        undo.setOnClickListener(v -> {
            hideUndo(true);
            restoreUndo();
        });
        Design.press(undo, 0.94f);
        bar.addView(undo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.px(44)));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.px(560), Ui.px(60), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.px(isEditMode() ? 96 : 104);
        dragLayer.addView(bar, lp);
        bar.bringToFront();
        bar.setAlpha(0f);
        bar.setTranslationY(Ui.px(12));
        bar.animate().alpha(1f).translationY(0f)
                .setDuration(Design.DUR_BASE).setInterpolator(Design.easeOut()).start();
        undoBar = bar;
        // 计时刷新：token 使旧计时失效，新删除重开 4.2s 窗口
        final int token = ++undoTimerToken;
        main.postDelayed(() -> {
            if (undoTimerToken == token && undoBar == bar) {
                hideUndo(false);
                undoSnapshots.clear();
            }
        }, 4200);
    }

    private void restoreUndo() {
        if (undoSnapshots.isEmpty()) return;
        int targetScreen = -1;
        LauncherDb db = LauncherDb.get(this);
        for (LauncherDb.Favorite f : undoSnapshots) {
            db.insertFavorite(f);
            targetScreen = Math.max(targetScreen, f.screen);
        }
        undoSnapshots.clear();
        rebuildPages();
        if (targetScreen >= 0 && targetScreen < workspace.pageCount()) {
            workspace.snapToPage(targetScreen);
        }
    }

    private void hideUndo(boolean animate) {
        final View bar = undoBar;
        undoBar = null;
        if (bar == null) return;
        if (!animate) {
            if (bar.getParent() == dragLayer) dragLayer.removeView(bar);
            return;
        }
        bar.animate().alpha(0f).translationY(Ui.px(10))
                .setDuration(150).setInterpolator(Design.easeOut())
                .withEndAction(() -> { if (bar.getParent() == dragLayer) dragLayer.removeView(bar); })
                .start();
    }

    /** 添加组件至当前页首个空位（无空位自动新页） */
    public void addWidget(LauncherDb.Favorite f) { addWidget(f, false); }

    /**
     * @param silent true 时不弹「已添加」中心 Toast——画廊已有底部提示条，避免双重反馈。
     *               分页/空间不足的提示仍然保留。
     */
    public void addWidget(LauncherDb.Favorite f, boolean silent) {
        // 状态轨是常驻 chrome，已不再作为可添加组件
        if (f.widgetType == WidgetSpec.TYPE_STATUS) return;
        int sx, sy;
        if (f.itemType == 1) {
            // 快捷方式：抽屉按 1×1 落库，桌面上按 2×1 呈现，避免名字挤在单格里
            sx = Math.max(2, Math.min(GridGeometry.COLS, f.spanX));
            sy = Math.max(1, Math.min(GridGeometry.ROWS, f.spanY));
        } else {
            sx = WidgetSpec.spanXFor(f.widgetType, f.sizeMode);
            sy = WidgetSpec.spanYFor(f.widgetType, f.sizeMode);
        }
        f.spanX = sx; f.spanY = sy;
        // 驾驶安全：单页可交互卡片 ≤8（超限自动新页）
        if (workspace.currentPage().getChildCount() >= 8) {
            CellLayout np = new CellLayout(this);
            workspace.addPage(np);
            workspace.snapToPage(workspace.pageCount() - 1);
            toast(getString(R.string.toast_no_space));
        }
        CellLayout page = workspace.currentPage();
        int[] free = page.firstFree(sx, sy);
        if (free == null) {
            CellLayout np = new CellLayout(this);
            workspace.addPage(np);
            workspace.snapToPage(workspace.pageCount() - 1);
            page = np;
            free = new int[]{0, 0};
            toast(getString(R.string.toast_no_space));
        }
        f.screen = workspace.pages().indexOf(page);
        f.cellX = free[0]; f.cellY = free[1];
        LauncherDb.get(this).insertFavorite(f);
        // 小组件走 WidgetFactory；应用快捷（itemType=1）走快捷卡，避免 create 返回 null 留下空白页
        View card = f.itemType == 0 ? WidgetFactory.create(this, f) : makeShortcutCard(f);
        if (card == null) return;
        card.setTag(R.id.tag_favorite, f);
        attachCardInteractions(card, f);
        page.addView(card, new CellLayout.CellLayoutParams(f.cellX, f.cellY, f.spanX, f.spanY));
        page.rebuildOccupied();
        if (isEditMode()) setResizeHandles(true); // 新卡在编辑态下也需操作层与拖拽回调
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
        // 连续添加（M4）：记住刚添加的卡片，画廊关闭返回编辑态时脉冲指引视线
        lastAddedCard = card;
        if (!silent) toast(getString(R.string.toast_added));
    }

    /** 从画廊返回编辑态：刚添加的卡片脉冲一次（scale 1→1.04→1），把视线引到落位处。 */
    private void pulseLastAdded() {
        final View card = lastAddedCard;
        lastAddedCard = null;
        if (card == null || card.getParent() == null) return;
        card.animate().cancel();
        card.animate().scaleX(1.04f).scaleY(1.04f)
                .setDuration(200).setInterpolator(Design.easeOut())
                .withEndAction(() -> card.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220).setInterpolator(Design.easeOut()).start())
                .start();
    }

    /** 布局重置（P6；行驶中禁用；二次确认，主流安全网）。重置后撤销队列作废。 */
    public void resetLayout() {
        if (DataHub.get().drivingLocked()) {
            toast(getString(R.string.toast_reset_disabled));
            return;
        }
        GlassDialog.confirm(this, getString(R.string.reset_dialog_title),
                getString(R.string.reset_dialog_msg),
                getString(R.string.reset_dialog_ok), () -> {
                    if (DataHub.get().drivingLocked()) {
                        toast(getString(R.string.toast_reset_disabled));
                        return;
                    }
                    closeOverlayNow();
                    undoSnapshots.clear();
                    hideUndo(false);
                    LauncherDb.get(this).clearFavorites();
                    rebuildPages();
                    workspace.snapToPage(0);
                    workspace.persistAll();
                    toast(getString(R.string.toast_layout_reset));
                });
    }

    /** P1 布局预设：越野版（当前默认）/ 经典六卡 / 极简地图；二次确认，不锁定。 */
    public void applyLayoutPreset(int preset) {
        if (DataHub.get().drivingLocked()) {
            toast(getString(R.string.toast_reset_disabled));
            return;
        }
        String[] names = {"越野版（当前）", "经典六卡", "极简地图"};
        String name = names[Math.max(0, Math.min(names.length - 1, preset))];
        GlassDialog.confirm(this, "切换布局：" + name,
                "将替换当前桌面布局；已添加的快捷方式/卡片会被清除。",
                "切换", () -> {
                    if (DataHub.get().drivingLocked()) {
                        toast(getString(R.string.toast_reset_disabled));
                        return;
                    }
                    closeOverlayNow();
                    undoSnapshots.clear();
                    hideUndo(false);
                    LocalStats.bump(this, "layout_preset");
                    LauncherDb db = LauncherDb.get(this);
                    db.clearFavorites();
                    for (LauncherDb.Favorite f : presetLayout(preset)) db.insertFavorite(f);
                    rebuildPages();
                    workspace.snapToPage(0);
                    workspace.persistAll();
                    toast("布局已切换：" + name);
                });
    }

    private static java.util.ArrayList<LauncherDb.Favorite> presetLayout(int preset) {
        if (preset == 0) return defaultLayout();
        java.util.ArrayList<LauncherDb.Favorite> out = new java.util.ArrayList<>();
        if (preset == 1) {
            // 经典六卡：地图 4×3 + 媒体/天气 4×2 + 能耗/胎压/最近
            out.add(fav(WidgetSpec.TYPE_NAVI, WidgetSpec.SIZE_LARGE_TALL, 0, 0, 4, 3));
            out.add(fav(WidgetSpec.TYPE_MEDIA, WidgetSpec.SIZE_MEDIUM, 4, 0, 4, 2));
            out.add(fav(WidgetSpec.TYPE_WEATHER, WidgetSpec.SIZE_MEDIUM, 8, 0, 4, 2));
            out.add(fav(WidgetSpec.TYPE_ENERGY, WidgetSpec.SIZE_SMALL, 4, 2, 3, 1));
            out.add(fav(WidgetSpec.TYPE_TIRE, WidgetSpec.SIZE_SMALL, 7, 2, 3, 1));
            out.add(fav(WidgetSpec.TYPE_RECENT, WidgetSpec.SIZE_SMALL, 10, 2, 2, 1));
        } else {
            // 极简地图：整幅 12×3 导航
            out.add(fav(WidgetSpec.TYPE_NAVI, WidgetSpec.SIZE_WIDE, 0, 0, 12, 3));
        }
        return out;
    }

    // ================= 浮层 =================

    public void showAllApps() {
        closeOverlayNow();
        currentOverlay = new com.janeluo.launcher.ui.AllAppsView(this);
        addOverlayAbove(currentOverlay);
        OverlayAnim.in(currentOverlay);
    }

    public void showGallery() {
        closeOverlayNow();
        currentOverlay = new com.janeluo.launcher.ui.GalleryView(this);
        addOverlayAbove(currentOverlay);
        OverlayAnim.in(currentOverlay);
    }

    /** 数据探针（设置 → 数据探针）：打开即启动手机下载服务。 */
    public void showProbe() {
        closeOverlayNow();
        currentOverlay = new com.janeluo.launcher.ui.probe.ProbePanel(this);
        addOverlayAbove(currentOverlay);
        OverlayAnim.in(currentOverlay);
    }

    /**
     * 语音助手设置（设置 → 语音助手）：复用设置菜单的「滚动 + 左下锚定」承载方式，
     * 内容为 {@link com.janeluo.launcher.ui.voice.VoiceSettingsPanel}。
     */
    public void showVoiceSettings() {
        closeOverlayNow();
        com.janeluo.launcher.ui.voice.VoiceSettingsPanel panel =
                new com.janeluo.launcher.ui.voice.VoiceSettingsPanel(this);
        int sb = com.janeluo.launcher.util.SystemPanel.statusBarHeight(this);
        int screenH = dragLayer != null && dragLayer.getHeight() > 0
                ? dragLayer.getHeight() : Ui.px(720);
        int maxH = Math.max(Ui.px(260), screenH - Ui.px(120) - (sb + Ui.px(8)));
        android.graphics.drawable.Drawable bg = com.janeluo.launcher.util.Design.roundRect(
                com.janeluo.launcher.util.Theme.LEVEL_PANEL, Ui.px(24));
        panel.setBackground(bg);
        panel.setElevation(Ui.px(20));
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x88000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closeOverlay());
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                Ui.px(560), maxH, Gravity.START | Gravity.BOTTOM);
        mlp.leftMargin = Ui.px(48);
        mlp.bottomMargin = Ui.px(120);
        scrim.addView(panel, mlp);
        currentOverlay = scrim;
        dragLayer.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(180).start();
        OverlayAnim.in(panel);
        if (dock != null) dock.refreshVoiceEntry();
    }

    public void showSettingsMenu() {
        closeOverlayNow();
        com.janeluo.launcher.ui.SettingsMenu menu = new com.janeluo.launcher.ui.SettingsMenu(this);
        // 设置项可能超过「状态栏底 ~ Dock 上方」：套一层 ScrollView，
        // 避免原车 80px 状态栏把标题和首行盖住（emulator 24px 时仍完整显示）。
        int sb = com.janeluo.launcher.util.SystemPanel.statusBarHeight(this);
        // 用窗口实际高度；DisplayMetrics 在车机会少掉 80px 状态栏
        int screenH = dragLayer != null && dragLayer.getHeight() > 0
                ? dragLayer.getHeight() : Ui.px(720);
        int maxH = Math.max(Ui.px(260), screenH - Ui.px(120) - (sb + Ui.px(8)));
        menu.measure(View.MeasureSpec.makeMeasureSpec(Ui.px(380), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int contentH = menu.getMeasuredHeight();
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        android.graphics.drawable.Drawable bg = menu.getBackground();
        menu.setBackground(null);
        scroll.setBackground(bg);
        scroll.setElevation(Ui.px(20));
        menu.setElevation(0);
        scroll.addView(menu, new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x88000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closeOverlay());
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                Ui.px(380), Math.min(contentH, maxH), Gravity.START | Gravity.BOTTOM);
        mlp.leftMargin = Ui.px(48);
        mlp.bottomMargin = Ui.px(120);   // 页设计：卡片锚定左下、距屏底 120（底栏上方）
        scrim.addView(scroll, mlp);
        currentOverlay = scrim;
        dragLayer.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(180).start();
        OverlayAnim.in(scroll);
    }

    /**
     * 切换桌面主题：0=自动（跟随大灯，无车灯信号时回落壁纸亮度）/1=浅色/2=深色。
     * 持久化后广播主题事件，WidgetCard/Dock/状态轨各自热刷新。
     */
    public void setThemeMode(int mode) {
        Theme.setOverride(mode);
        Theme.saveOverride(this, mode);
        lastThemeMode = Theme.mode();
        EventCenter.sendEvent(EventConstant.EVENT_THEME_CHANGE);
    }

    public void showHvacPanel() {
        closeOverlayNow();
        currentOverlay = new com.janeluo.launcher.ui.hvac.HvacPanelView(this);
        addOverlayAbove(currentOverlay);
    }

    /** 顶部下拉控制中心（亮度/音量/蓝牙/Wi-Fi/静音）。 */
    public void showControlCenter() {
        if (currentOverlay instanceof ControlCenterView) return;
        if (isEditMode()) exitEdit(); // 控制中心是全局系统层，先收起编辑态，避免两层编辑 UI 叠在下面
        closeOverlayNow();
        currentOverlay = new ControlCenterView(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.TOP);
        // 全屏承载：scrim 要覆盖贴顶的状态轨；入场由视图自己播（遮罩淡入 + 面板下滑）
        dragLayer.addView(currentOverlay, lp);
    }

    /**
     * 顶部下拉：整条状态栏就是把手（v5）。
     *
     * 旧实现是一条浮在 y40 的 72×6 胶囊把手，视觉上把状态栏又往下压了一截；
     * v5 状态栏贴顶后，把手由 StatusRailWidget 的整条下滑手势承担，
     * 顶部不再有悬空元素。车机系统状态栏自己的手势仍然优先生效（系统窗口在应用之上）。
     */
    public void openTopPanel() { onPullDown(); }

    /** 顶部下拉：系统通知栏 / 桌面控制中心。 */
    private void onPullDown() {
        boolean system = DataHub.get().pullSystemPanel();
        L.i("pull down: systemPanel=" + system);
        if (system) openSystemPanel();
        else showControlCenter();
    }

    /** 系统通知栏：本车 GwmSystemUI 只认状态栏手势，SystemPanel 负责注入/退回标准 API。 */
    public void openSystemPanel() {
        if (isEditMode()) exitEdit();
        closeOverlayNow();
        com.janeluo.launcher.util.SystemPanel.open(this, opened -> {
            if (!opened) toast("系统通知栏不可用，请从屏幕顶部下拉");
        });
    }

    /** Dock 主页键：关浮层、退编辑、回第 1 页。 */
    public void goHome() {
        if (currentOverlay != null) closeOverlayNow();
        if (isEditMode()) exitEdit();
        if (workspace.currentPageIndex() != 0) workspace.snapToPage(0);
    }

    /** Dock 导航键：唤醒地图；失败才提示。 */
    public void openNavi() {
        if (!DataHub.get().navi().wakeMap()) toast("地图服务不可用");
    }

    /** Dock 音乐键：拉起当前/上次/任一媒体应用。 */
    public void openMusic() {
        DataHub.get().media().startMediaApp(this);
    }

    /** 关闭当前浮层（带 180ms 下沉淡出）。 */
    public void closeOverlay() { closeOverlay(true); }

    /** 立即移除浮层，用于「打开另一个浮层」的切换，避免新旧两层叠加。 */
    public void closeOverlayNow() { closeOverlay(false); }

    private void closeOverlay(boolean animate) {
        if (currentOverlay != null && currentOverlay != editOverlayView) {
            final View v = currentOverlay;
            currentOverlay = null;
            if (animate && v instanceof OverlayAnim.Transition) {
                ((OverlayAnim.Transition) v).animateOut(
                        () -> { if (v.getParent() == dragLayer) dragLayer.removeView(v); });
            } else if (animate) {
                OverlayAnim.out(v, () -> { if (v.getParent() == dragLayer) dragLayer.removeView(v); });
            } else if (v.getParent() == dragLayer) {
                dragLayer.removeView(v);
            }
        }
        // 从画廊/抽屉返回编辑态：编辑条仍在，重新挂回 currentOverlay，避免返回键状态丢失
        if (isEditMode() && editOverlayView != null) {
            if (editOverlayView.getParent() == null) {
                dragLayer.addView(editOverlayView, overlayParams(editOverlayView));
            }
            currentOverlay = editOverlayView;
            pulseLastAdded(); // 连续添加落位感知：返回即指引刚添加的卡片
        }
    }

    /** 打开次级浮层（画廊/抽屉/设置/空调）：编辑条保留在下层，不打断编辑态 */
    private void addOverlayAbove(View v) {
        dragLayer.addView(v, overlayParams(v));
    }

    private FrameLayout.LayoutParams overlayParams(View v) {
        FrameLayout.LayoutParams lp;
        if (v instanceof SettingsMenu) {
            lp = new FrameLayout.LayoutParams(Ui.px(360), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
            lp.leftMargin = Ui.px(48);
            lp.bottomMargin = Ui.px(120);
        } else if (v instanceof AllAppsView || v instanceof GalleryView
                || v instanceof com.janeluo.launcher.ui.probe.ProbePanel
                || v instanceof com.janeluo.launcher.ui.edit.EditOverlay) {
            // 全屏浮层（P3/P5/编辑态）：y10..720，覆盖底栏（系统状态栏已透明，桌面贴顶）
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP);
            lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        } else {
            // 编辑态/空调面板：内容区 y10..624，底部 Dock 保持可见
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    dockTop() - Ui.px(GridGeometry.STATUS_SAFE), Gravity.TOP);
            lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        }
        return lp;
    }

    private void addOverlayInternal(View v) {
        dragLayer.addView(v, overlayParams(v));
    }

    public void openWallpaperPicker() {
        // 行驶中可浏览，应用按钮在 P4 内置灰（page-design §7）
        startActivity(new Intent(this, com.janeluo.launcher.wallpaper.WallpaperPickerActivity.class));
    }

    /** 切回灵控球（SYS-02）：清掉 opt-in，直接把系统首选 HOME 写回原桌面；写失败才引导系统选择器。 */
    public void switchBackToLingkongqiu() {
        // 撤销首页空调组件登记（home_widget_hvac_create=1），把空调面板行为还给灵控球
        com.janeluo.launcher.data.HvacWidgetBridge.stopWatchdog();
        com.janeluo.launcher.data.HvacWidgetBridge.release(this);
        try {
            com.janeluo.launcher.util.HomeSwitcher.setOptIn(this, false);
            boolean ok = com.janeluo.launcher.util.HomeSwitcher
                    .setDefault(this, com.janeluo.launcher.util.HomeSwitcher.lingkongqiu());
            // 兼容场景启动器（原桌面靠这条广播感知 HOME 变化）
            Intent it = new Intent("com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT");
            it.putExtra("component", com.janeluo.launcher.util.HomeSwitcher.lingkongqiu());
            sendBroadcast(it);
            if (ok) {
                toast("已切回灵控球");
                return;
            }
            toast(getString(R.string.toast_switch_home_sent));
            main.postDelayed(() -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_HOME_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    toast(getString(R.string.toast_switch_home_no_resp));
                } catch (Throwable ignored) {}
            }, 800);
        } catch (Throwable t) {
            L.e("switch home", t);
        }
    }

    /** 设为默认桌面（设置菜单/首启引导共用）：直接写系统首选 HOME；被 ROM 拒绝时靠开机拉起兜底。 */
    public void setAsDefaultHome() {
        if (com.janeluo.launcher.util.HomeSwitcher.setSelfAsDefault(this)) {
            toast("已设为默认桌面，下次开机直接进入");
        } else {
            // 部分 ROM 把 SET_PREFERRED_APPLICATIONS 只留给系统应用：偏好写不进去，
            // 但开机时仍会把简洛桌面拉到前台，用户看到的就是「开机进入简洛桌面」。
            toast("已开启开机自动进入简洛桌面");
        }
    }

    // ================= 首启引导 =================

    private void showFirstBootDialog() {
        DataHub.get().markFirstBootDone();
        com.janeluo.launcher.util.HomeSwitcher.markAsked(this);
        GlassDialog.confirm(this, getString(R.string.first_boot_dialog),
                "将「简洛桌面」设为系统默认桌面，下次开机直接进入。",
                getString(R.string.first_boot_ok), this::setAsDefaultHome);
    }

    // ================= Toast =================

    public void toast(String text) {
        toastView.bringToFront();
        toastView.show(text);
    }

    private final class ToastView extends View {
        private final android.graphics.Paint bg = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint txt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private String text = "";
        private long until;

        ToastView(Context c) {
            super(c);
        }

        void show(String t) {
            text = t;
            until = System.currentTimeMillis() + 2500;
            setVisibility(VISIBLE);
            invalidate();
            postDelayed(() -> {
                if (System.currentTimeMillis() >= until) setVisibility(GONE);
            }, 2600);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (System.currentTimeMillis() > until) { setVisibility(GONE); return; }
            float ts = Ui.scale;
            txt.setTextSize(22 * ts);
            float tw = txt.measureText(text);
            float w = Math.min(Ui.px(600), tw + Ui.px(64));
            float h = Ui.px(64);
            float cx = getWidth() / 2f;
            float cy = Ui.px(520) + h / 2f;
            bg.setColor(Theme.isDark() ? 0xF0202838 : 0xF0F4F7FC);
            float r = Ui.px(32);
            android.graphics.RectF rect = new android.graphics.RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            canvas.drawRoundRect(rect, r, r, bg);
            txt.setColor(Theme.textPrimary());
            txt.setTextAlign(android.graphics.Paint.Align.CENTER);
            canvas.drawText(text, cx, cy + Ui.px(8), txt);
            postInvalidateDelayed(120);
        }
    }

    // ================= 生命周期 =================

    /**
     * 系统状态栏透明（v5 edge-to-edge）：桌面整幅绘制到 y0，状态栏内容从约 y22 起。
     * 原车 GwmSystemUI 的状态栏窗口本身是 TRANSLUCENT，透明色不会产生可见条带；
     * 若保留不透明色，0..40 会形成一条压暗死区，正是"离顶部太高"的观感来源。
     */
    private void applyStatusBarColor() {
        try {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
        } catch (Throwable ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        com.janeluo.launcher.voice.VoiceAssistant.get().init(this);
        com.janeluo.launcher.voice.VoiceAssistant.get().attachHome(this);
        if (dock != null) dock.refreshVoiceEntry();
        // 回桌面：地图通道 remove → add 重挂一轮（库存 linkLoad 语义）。
        // 高德在窗口不可见期间会停止往这条 Surface 出帧，不重挂会停在最后一帧。
        AmapMapClient.get().setForeground(true);
        hideOriginalDock();
        applyStatusBarColor();
        lastThemeMode = Theme.mode();
        main.removeCallbacks(themeClockTick);
        main.postDelayed(themeClockTick, 60_000);
        // 原车 GwmVehicle 在 FUNCTION_HVAC_HMI_DISPLAY=2（空调被写入）时读这个键：
        // =2 且非息屏/TOD → 不拉原车空调面板；!=2 → 拉面板（实车 2026-11-11 实证）。
        // 该键会被库存/灵控球动态写 1，必须前台看门狗 + 每次车控写入前断言，不能只写一次。
        com.janeluo.launcher.data.HvacWidgetBridge.startWatchdog(this);
        EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE);
    }

    @Override protected void onPause() {
        main.removeCallbacks(themeClockTick);
        // 离开桌面（打开应用/全屏地图/息屏）：撤掉地图渲染层，Surface 对象保留，
        // 回前台由 setForeground(true) 重新 remove→add。库存 pause 时同样 removedSurface。
        com.janeluo.launcher.data.HvacWidgetBridge.stopWatchdog();
        AmapMapClient.get().setForeground(false);
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // 从其它应用/弹窗返回时系统会恢复导航栏，重新隐藏
        if (hasFocus) hideOriginalDock();
    }

    /**
     * 隐藏原车左侧 dock：SystemUI 的 SideMenuManger 以 TYPE_NAVIGATION_BAR 窗口绘制
     * （100dp 全高，车辆/导航/音乐/全部应用四键）。请求隐藏导航栏即可让系统收起它；
     * 不加 SYSTEM_UI_FLAG_FULLSCREEN，顶部状态栏保持可见。
     * LAYOUT_* 让本窗口按 1920×720 全幅绘制，不被 dock 宽度挤压。
     */
    private void hideOriginalDock() {
        try {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        } catch (Throwable t) {
            L.w("hide original dock: " + t.getMessage());
        }
    }

    @Override protected void onDestroy() {
        com.janeluo.launcher.voice.VoiceAssistant.get().detachHome(this);
        if (editController != null) editController.destroy(); // 注销车速事件订阅（驾驶锁动态中断）
        try { unregisterReceiver(debugDragReceiver); } catch (Throwable ignored) {}
        EventCenter.unregister(systemEvents);
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        // 语音浮层优先：BACK 先退出语音
        if (voiceOverlay != null && voiceOverlay.isShowing()) {
            com.janeluo.launcher.voice.VoiceAssistant.get().dismiss();
            return;
        }
        // 先关最上层浮层（编辑态内的画廊/抽屉 → 回到编辑），再退编辑，最后才是 HOME 不退出
        if (currentOverlay != null && currentOverlay != editOverlayView) { closeOverlay(); return; }
        if (isEditMode()) { exitEdit(); return; }
        // HOME 不退出
    }

    /** BACK 在 Activity 层统一收口：避免 GridView/输入框等子 View 吞掉返回键。 */
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        // 方向盘语音键：先给语音助手，命中即消费（通道②）
        if (com.janeluo.launcher.voice.VoiceAssistant.get().onKeyEvent(event)) return true;
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) onBackPressed();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && Intent.ACTION_MAIN.equals(intent.getAction())) {
            handleHomeIntent();
        }
    }

    /** HOME 键语义：关浮层 → 退编辑 → 回第 1 页。 */
    private void handleHomeIntent() {
        if (currentOverlay != null) closeOverlayNow();
        if (isEditMode()) exitEdit();
        if (workspace.currentPageIndex() != 0) workspace.snapToPage(0);
    }

    public Workspace workspace() { return workspace; }
    public FrameLayout dragLayer() { return dragLayer; }
    public WallpaperLayer wallpaperLayer() { return wallpaperLayer; }
    public Dock dock() { return dock; }

    /**
     * 内容区底缘 = Dock 顶缘。优先用窗口实际高度：车机 DisplayMetrics 会排除 80px
     * 系统状态栏，直接减 96 会让编辑层/空调面板也短 80px。首帧前回落到 720 设计稿。
     */
    private int dockTop() {
        int h = dragLayer != null ? dragLayer.getHeight() : 0;
        if (h <= 0) h = Ui.px(720);
        return h - Ui.px(DOCK_H);
    }
}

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
import android.view.ViewParent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.service.LauncherService;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.wallpaper.WallpaperLayer;
import com.janeluo.launcher.widget.WidgetCard;
import com.janeluo.launcher.widget.WidgetFactory;
import com.janeluo.launcher.widget.WidgetSpec;

import java.util.List;

/**
 * 主页（HOME）：DragLayer 分层 —— 壁纸层(z0) < 卡片层(Workspace) < 页指示器 < Dock < 浮层 < 编辑控件 < Toast。
 * 状态栏区 0-40 不被浮层覆盖；长按空白 800ms 进入编辑态；驾驶锁（>5km/h）禁入编辑/壁纸应用/布局重置/HOME 切换。
 */
public class HomeActivity extends Activity {
    public static final int EV_CLOSE_OVERLAYS = 429;      // DockReceiver → 关闭浮层
    public static final int EV_LAYOUT_EXTERNAL = 430;     // 外部布局变更（快捷方式安装）
    public static final int EV_USB_REFRESH = 431;

    private static final long LONG_PRESS_MS = 800;
    private static final int DOCK_H = Dock.HEIGHT;   // 96（栏体 72 垂直居中，无英文键标注行）

    private FrameLayout dragLayer;
    private WallpaperLayer wallpaperLayer;
    private Workspace workspace;
    private PageIndicator pageIndicator;
    private Dock dock;
    private final Handler main = new Handler(Looper.getMainLooper());
    private View currentOverlay;
    private boolean editMode;
    private ToastView toastView;
    private final EventCenter.EventInterface systemEvents = new EventCenter.EventInterface() {
        @Override public int[] getAcceptIds() {
            return new int[]{EV_CLOSE_OVERLAYS, EV_LAYOUT_EXTERNAL, EventConstant.EVENT_WALLPAPER,
                    EventConstant.SETTING_CHANGE_STATE};
        }
        @Override public void onReceive(EventCenter.Event e) {
            if (e.id == EV_CLOSE_OVERLAYS) closeOverlay();
            else if (e.id == EV_LAYOUT_EXTERNAL) rebuildPages();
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

        // z0 壁纸层
        wallpaperLayer = new WallpaperLayer(this);
        dragLayer.addView(wallpaperLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // z1 卡片层
        workspace = new Workspace(this);
        dragLayer.addView(workspace, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dockTop()));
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
            if (!editMode) { main.postDelayed(this::tryEnterEdit, 0); return true; }
            return false;
        });
        // 长按空白 800ms
        workspace.setOnTouchListener(new LongPressDetector());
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

        EventCenter.register(systemEvents);
        EventCenter.sendEvent(EventConstant.EVENT_THEME_CHANGE);

        if (!DataHub.get().firstBootDone()) showFirstBootDialog();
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
                    pending = () -> { if (!editMode && !DataHub.get().drivingLocked()) enterEdit(); };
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
        workspace.removeAllViews();
        workspace.pages().clear();
        workspace.snapToPage(0); // 重建后回到第 1 页（避免残留 currentPage 越界导致空白）
        LauncherDb db = LauncherDb.get(this);
        List<LauncherDb.Favorite> items = db.loadFavorites();
        if (items.isEmpty()) {
            items = defaultLayout();
            for (LauncherDb.Favorite f : items) db.insertFavorite(f);
            items = db.loadFavorites();
        }
        int maxScreen = db.maxScreen();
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
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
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

    /** 默认布局（spec §4）：车辆信息 WIDE + 媒体 LARGE + 导航/天气 3×2 + 时钟/胎压/蓝牙 SMALL + 最近应用 4×1 */
    public static java.util.ArrayList<LauncherDb.Favorite> defaultLayout() {
        java.util.ArrayList<LauncherDb.Favorite> out = new java.util.ArrayList<>();
        out.add(fav(WidgetSpec.TYPE_VEHICLE, WidgetSpec.SIZE_WIDE, 0, 0, 12, 1));
        out.add(fav(WidgetSpec.TYPE_MEDIA, WidgetSpec.SIZE_LARGE, 0, 1, 6, 2));
        out.add(fav(WidgetSpec.TYPE_NAVI, WidgetSpec.SIZE_MEDIUM, 6, 1, 3, 2));
        out.add(fav(WidgetSpec.TYPE_WEATHER, WidgetSpec.SIZE_MEDIUM, 9, 1, 3, 2));
        out.add(fav(WidgetSpec.TYPE_CLOCK, WidgetSpec.SIZE_SMALL, 0, 3, 2, 1));
        out.add(fav(WidgetSpec.TYPE_TIRE, WidgetSpec.SIZE_SMALL, 2, 3, 2, 1));
        out.add(fav(WidgetSpec.TYPE_BT, WidgetSpec.SIZE_SMALL, 4, 3, 2, 1));
        out.add(fav(WidgetSpec.TYPE_RECENT, WidgetSpec.SIZE_MEDIUM, 6, 3, 4, 1));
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
        card.setOnLongClickListener(v -> {
            if (editMode) {
                startDrag(card, f);
                return true;
            }
            return false;
        });
        // 行驶锁：编辑态内卡片拖拽
    }

    // ================= 编辑态 =================

    public boolean isEditMode() { return editMode; }

    public void toggleEdit() {
        if (editMode) exitEdit(); else tryEnterEdit();
    }

    public void tryEnterEdit() {
        if (editMode) return;
        if (DataHub.get().drivingLocked()) {
            toast(getString(R.string.toast_driving_lock));
            return;
        }
        enterEdit();
    }

    private View editOverlayView;

    public void enterEdit() {
        editMode = true;
        workspace.setEditMode(true);
        wallpaperLayer.setEditDim(true); // 编辑态 10% 暗化
        setResizeHandles(true);
        // 编辑条移入底部 Dock 区（y624..720），隐藏 Dock 避免遮挡 ⤡ 手柄
        if (dock != null) dock.setVisibility(View.GONE);
        if (editOverlayView == null) {
            editOverlayView = new com.janeluo.launcher.ui.edit.EditOverlay(this);
            addOverlayInternal(editOverlayView);
        }
        currentOverlay = editOverlayView;
    }

    public void exitEdit() {
        editMode = false;
        setResizeHandles(false);
        workspace.setEditMode(false);
        wallpaperLayer.setEditDim(false);
        if (editOverlayView != null) {
            dragLayer.removeView(editOverlayView);
            editOverlayView = null;
        }
        currentOverlay = null;
        if (dock != null) dock.setVisibility(View.VISIBLE);
        workspace.persistAll();
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
    }

    /** 编辑态 ⤡ 档位循环手柄（导航仅 MEDIUM↔LARGE纵扩 两档；空间不足保持原档 Toast） */
    public void setResizeHandles(boolean on) {
        for (CellLayout page : workspace.pages()) {
            for (int i = 0; i < page.getChildCount(); i++) {
                View card = page.getChildAt(i);
                Object tag = card.getTag(R.id.tag_favorite);
                if (!(tag instanceof LauncherDb.Favorite)) continue;
                LauncherDb.Favorite f = (LauncherDb.Favorite) tag;
                FrameLayout host = (card instanceof FrameLayout) ? (FrameLayout) card : null;
                if (host == null) continue;
                if (host instanceof com.janeluo.launcher.widget.WidgetCard) {
                    ((com.janeluo.launcher.widget.WidgetCard) host).setEditDrag(on, editDragCb);
                }
                TextView handle = host.findViewWithTag("resize_handle");
                if (on) {
                    if (handle == null) {
                        handle = new TextView(this);
                        handle.setTag("resize_handle");
                        handle.setText("⤡");
                        handle.setTextColor(Color.WHITE);
                        handle.setTextSize(20 * Ui.scale);
                        handle.setGravity(Gravity.CENTER);
                        handle.setBackground(new WidgetCard.CardDrawable(Theme.accent(), Theme.accent(), Ui.px(16)));
                        int s = Ui.px(76); // 卡片 0.96 缩放下实际热区 ≥72
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.END);
                        lp.rightMargin = Ui.px(8); lp.bottomMargin = Ui.px(8);
                        host.addView(handle, lp);
                        handle.setOnClickListener(v -> cycleSize(f, host, page));
                    }
                    handle.setVisibility(android.view.View.VISIBLE);
                } else if (handle != null) {
                    host.removeView(handle);
                }
            }
        }
    }

    private void cycleSize(LauncherDb.Favorite f, View card, CellLayout page) {
        int next = WidgetSpec.nextSize(f.widgetType, f.sizeMode);
        if (next < 0) {
            toast(getString(R.string.toast_no_space_keep));
            return;
        }
        int nsx = WidgetSpec.spanX(next), nsy = WidgetSpec.spanY(next);
        CellLayout.CellLayoutParams lp = CellLayout.paramsOf(card);
        int oldX = lp.cellX, oldY = lp.cellY, osx = f.spanX, osy = f.spanY;
        // 先模拟摘除自身
        lp.spanX = nsx; lp.spanY = nsy;
        page.rebuildOccupied();
        // mark 中未排除自身——直接检查区域（含自身占位则回退）
        boolean free = page.isFreeWithSelf(lp.cellX, lp.cellY, nsx, nsy, card);
        if (free) {
            f.sizeMode = next; f.spanX = nsx; f.spanY = nsy;
            card.setLayoutParams(lp);
            page.rebuildOccupied();
            page.requestLayout();
            workspace.persistAll();
        } else {
            // 尝试从当前位置找新空位
            int[] pos = page.firstFreeExcluding(nsx, nsy, card);
            if (pos != null) {
                f.sizeMode = next; f.spanX = nsx; f.spanY = nsy;
                lp.cellX = pos[0]; lp.cellY = pos[1];
                card.setLayoutParams(lp);
                page.rebuildOccupied();
                page.requestLayout();
                workspace.persistAll();
            } else {
                lp.cellX = oldX; lp.cellY = oldY; lp.spanX = f.spanX = osx; lp.spanY = f.spanY = osy;
                page.rebuildOccupied();
                toast(getString(R.string.toast_no_space_keep));
            }
        }
    }

    /** 编辑态拖拽（DragController 简化）：半透明跟手 + 落点推挤 + 顶部移除热区 */
    private View dragGhost;
    private LauncherDb.Favorite dragFav;
    private View dragSource;

    public void startDrag(View source, LauncherDb.Favorite f) {
        dragSource = source;
        dragFav = f;
        if (dragGhost != null) dragLayer.removeView(dragGhost);
        dragGhost = new View(this);
        dragGhost.setBackground(new GradientDrawable());
        dragGhost.setBackground(new WidgetCard.CardDrawable(Theme.accent(), Theme.accent(),
                Ui.px(Theme.R_CARD_S)));
        int w = GridGeometry.spanW(f.spanX), h = GridGeometry.spanH(f.spanY);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = (int) (source.getX() + workspace.getLeft()); lp.topMargin = (int) (source.getY() + workspace.getTop());
        dragGhost.setAlpha(0.55f);
        dragLayer.addView(dragGhost, lp);
        source.setAlpha(0.25f);
        toast(getString(R.string.edit_hint_drag));
        dragGhost.setOnTouchListener(new DragTouchListener());
        dragGhost.setClickable(true);
    }

    /** 编辑态拖拽：由卡片手势转发（WidgetCard.EditDragCallback） */
    private final com.janeluo.launcher.widget.WidgetCard.EditDragCallback editDragCb =
            new com.janeluo.launcher.widget.WidgetCard.EditDragCallback() {
                @Override public void onDragStart(com.janeluo.launcher.widget.WidgetCard card) {
                    Object tag = card.getTag(R.id.tag_favorite);
                    if (tag instanceof LauncherDb.Favorite) startDrag(card, (LauncherDb.Favorite) tag);
                }
                @Override public void onDragMove(float rawX, float rawY) { moveGhost(rawX, rawY); }
                @Override public void onDragEnd(float rawX, float rawY) {
                    if (dragGhost == null) return;
                    if (rawY < Ui.px(64)) {
                        removeFavorite(dragFav, dragSource);
                    } else {
                        dropDragged();
                    }
                    endDrag();
                }
                @Override public void onDragCancel() {
                    if (dragSource != null) {
                        dragSource.animate().alpha(1f).setDuration(120).start();
                        // 取消拖拽：位置不落位，恢复原格
                        Object tag = dragSource.getTag(R.id.tag_favorite);
                        if (tag instanceof LauncherDb.Favorite) {
                            CellLayout.CellLayoutParams lp = CellLayout.paramsOf(dragSource);
                            LauncherDb.Favorite f2 = (LauncherDb.Favorite) tag;
                            lp.cellX = f2.cellX; lp.cellY = f2.cellY;
                            workspace.currentPage().requestLayout();
                        }
                    }
                    endDrag();
                }
            };

    private long edgeDwellStart; private int edgeDir;

    private void moveGhost(float rawX, float rawY) {
        if (dragGhost == null || dragFav == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dragGhost.getLayoutParams();
        lp.leftMargin = (int) rawX - GridGeometry.spanW(dragFav.spanX) / 2;
        lp.topMargin = (int) rawY - GridGeometry.spanH(dragFav.spanY) / 2;
        dragGhost.setLayoutParams(lp);
        // 目标格高亮
        int cx = Math.max(0, Math.min(GridGeometry.COLS - dragFav.spanX,
                GridGeometry.toCellX(dragLayer.getWidth(), dragGhost.getX())));
        int cy = Math.max(0, Math.min(GridGeometry.ROWS - dragFav.spanY, GridGeometry.toCellY(dragGhost.getY())));
        workspace.currentPage().setHighlight(cx, cy, dragFav.spanX, dragFav.spanY);
        // 拖卡至边缘 300ms 翻页
        int dir = rawX < Ui.px(80) ? -1 : (rawX > Ui.px(1840) ? 1 : 0);
        if (dir != 0 && dir == edgeDir) {
            if (edgeDwellStart == 0) edgeDwellStart = System.currentTimeMillis();
            else if (System.currentTimeMillis() - edgeDwellStart >= 300) {
                workspace.snapToPage(workspace.currentPageIndex() + dir);
                edgeDwellStart = 0;
            }
        } else { edgeDir = dir; edgeDwellStart = 0; }
    }

    private final class DragTouchListener implements View.OnTouchListener {
        @Override public boolean onTouch(View v, android.view.MotionEvent e) {
            if (dragGhost == null) return false;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_MOVE: {
                    moveGhost(e.getRawX(), e.getRawY());
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP: {
                    // 顶部移除热区
                    if (e.getRawY() < Ui.px(64)) {
                        removeFavorite(dragFav, dragSource);
                    } else {
                        dropDragged();
                    }
                    endDrag();
                    return true;
                }
                case android.view.MotionEvent.ACTION_CANCEL:
                    endDrag();
                    return true;
                default: return false;
            }
        }
    }

    private void dropDragged() {
        int cx = GridGeometry.toCellX(dragLayer.getWidth(), dragGhost.getX() - 0);
        int cy = GridGeometry.toCellY(dragGhost.getY());
        // 限制越界
        cx = Math.min(GridGeometry.COLS - dragFav.spanX, cx);
        cy = Math.min(GridGeometry.ROWS - dragFav.spanY, cy);
        CellLayout page = workspace.currentPage();
        if (page.areaFreeFor(cx, cy, dragFav.spanX, dragFav.spanY, dragSource)) {
            CellLayout.CellLayoutParams lp = CellLayout.paramsOf(dragSource);
            lp.cellX = cx; lp.cellY = cy;
            page.requestLayout();
            dragSource.animate().alpha(1f).setDuration(120).start();
        } else if (page.placeWithPush(dragSource, cx, cy)) {
            dragSource.animate().alpha(1f).setDuration(120).start();
            // 推挤的其他卡片同步持久化
            workspace.persistAll();
        } else {
            toast(getString(R.string.toast_no_space_keep));
            dragSource.animate().alpha(1f).setDuration(120).start();
        }
    }

    private void endDrag() {
        for (CellLayout p : workspace.pages()) p.clearHighlight();
        final View ghost = dragGhost;
        dragGhost = null;
        if (ghost != null) {
            ghost.setOnTouchListener(null);
            dragLayer.post(() -> {
                try { if (ghost.getParent() != null) dragLayer.removeView(ghost); } catch (Throwable ignored) {}
            });
        }
        dragSource = null; dragFav = null;
    }

    public void removeFavorite(LauncherDb.Favorite f, View card) {
        ViewParent parent = card.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(card);
            if (parent instanceof CellLayout) ((CellLayout) parent).rebuildOccupied();
        }
        LauncherDb.get(this).deleteFavorite(f.id);
        workspace.persistAll();
    }

    /** 添加组件至当前页首个空位（无空位自动新页） */
    public void addWidget(LauncherDb.Favorite f) {
        int sx = Math.max(f.spanX, WidgetSpec.spanX(f.sizeMode));
        int sy = Math.max(f.spanY, WidgetSpec.spanY(f.sizeMode));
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
        if (editMode) setResizeHandles(true); // 新卡在编辑态下也需 ⤡ 手柄
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
        toast(getString(R.string.toast_added));
    }

    /** 布局重置（P6；行驶中禁用） */
    public void resetLayout() {
        if (DataHub.get().drivingLocked()) {
            toast(getString(R.string.toast_reset_disabled));
            return;
        }
        LauncherDb.get(this).clearFavorites();
        rebuildPages();
        workspace.snapToPage(0);
        workspace.persistAll();
        toast(getString(R.string.toast_layout_reset));
    }

    // ================= 浮层 =================

    public void showAllApps() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.AllAppsView(this);
        addOverlayAbove(currentOverlay);
    }

    public void showGallery() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.GalleryView(this);
        addOverlayAbove(currentOverlay);
    }

    public void showSettingsMenu() {
        closeOverlay();
        com.janeluo.launcher.ui.SettingsMenu menu = new com.janeluo.launcher.ui.SettingsMenu(this);
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x22000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closeOverlay());
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(Ui.px(360), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.BOTTOM);
        mlp.leftMargin = Ui.px(48);
        mlp.bottomMargin = Ui.px(120);   // 页设计：卡片锚定左下、距屏底 120（底栏上方）
        scrim.addView(menu, mlp);
        currentOverlay = scrim;
        dragLayer.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public void showHvacPanel() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.hvac.HvacPanelView(this);
        addOverlayAbove(currentOverlay);
    }

    public void closeOverlay() {
        if (currentOverlay != null && currentOverlay != editOverlayView) {
            dragLayer.removeView(currentOverlay);
            currentOverlay = null;
        }
        if (editMode && editOverlayView != null && editOverlayView.getParent() == null) {
            dragLayer.addView(editOverlayView, overlayParams(editOverlayView));
            currentOverlay = editOverlayView;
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
                || v instanceof com.janeluo.launcher.ui.edit.EditOverlay) {
            // 全屏浮层（P3/P5/编辑态）：y40..720，覆盖底栏（不覆盖状态栏）
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP);
            lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        } else {
            // 编辑态/空调面板：内容区 y40..624，底部 Dock 保持可见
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

    /** 切回灵控球（SYS-02）+ 800ms 无响应引导系统默认桌面 */
    public void switchBackToLingkongqiu() {
        try {
            Intent it = new Intent("com.gwm.app.gwmscenelauncher.CHANGE_HOME_COMPONENT");
            it.putExtra("component", new ComponentNameShim().value());
            sendBroadcast(it);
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

    private static final class ComponentNameShim {
        android.content.ComponentName value() {
            return new android.content.ComponentName("com.gwm.dynamiclauncher", "com.gwm.dynamiclauncher.ball.ball.DynamicLauncherActivity");
        }
    }

    // ================= 首启引导 =================

    private void showFirstBootDialog() {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(R.string.first_boot_dialog)
                .setPositiveButton(R.string.first_boot_ok, (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_HOME_SETTINGS));
                    } catch (Throwable ignored) {}
                    DataHub.get().markFirstBootDone();
                })
                .setNegativeButton(R.string.first_boot_no, (d, w) -> DataHub.get().markFirstBootDone())
                .show();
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

    /** 状态栏建议色（取色主色，按模式压暗） */
    private void applyStatusBarColor() {
        try {
            getWindow().setStatusBarColor(Theme.statusBarColor(WallpaperLayer.sMainColor));
        } catch (Throwable ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        applyStatusBarColor();
        EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE);
    }

    @Override protected void onDestroy() {
        EventCenter.unregister(systemEvents);
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (editMode) { exitEdit(); return; }
        if (currentOverlay != null) { closeOverlay(); return; }
        // HOME 不退出
    }

    public Workspace workspace() { return workspace; }
    public FrameLayout dragLayer() { return dragLayer; }
    public WallpaperLayer wallpaperLayer() { return wallpaperLayer; }
    public Dock dock() { return dock; }

    private int dockTop() { return Ui.px(720 - DOCK_H); }
}

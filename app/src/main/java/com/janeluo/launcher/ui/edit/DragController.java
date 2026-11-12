package com.janeluo.launcher.ui.edit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.ui.CellLayout;
import com.janeluo.launcher.ui.GridGeometry;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.ui.Workspace;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetCard;

/**
 * 编辑态拖拽控制器（2026-11-12 自 HomeActivity 迁出重构）：
 * - 卡片快照 ghost 跟手，起拖「抬起感」（微放大 + 投影），松手吸附动画（ghost 飞向目标格）；
 * - 落点预览错误前置：可放/推得动=蓝色高亮，推不动=红色高亮（{@link CellLayout#canPlaceWithPush}）；
 * - 推挤落位由 {@link CellLayout#placeWithPush} 做平移过渡；
 * - 边缘 300ms 驻留翻页，翻页后立即重算落点，可连续跨页；
 * - 顶部删除热区（{@link EditOverlay#removeZoneBottomPx()} 单源）；
 * - 取消/放不下时 ghost 飞回原格，替代瞬移恢复。
 *
 * 坐标系归一：dragLayer 全屏铺满 (0,0)，screen 坐标 == dragLayer 坐标；
 * ghost 用 FrameLayout.LayoutParams margin 定位，格换算、热区判定全部经
 * {@link #cellRectInLayer} / {@link GridGeometry#toCellX} 一套换算。
 */
public final class DragController implements WidgetCard.EditDragCallback {

    private static final long EDGE_DWELL_MS = 300; // 边缘驻留翻页阈值
    private static final int SNAP_MS = 240;        // 松手吸附动画
    private static final float EDGE_ZONE = 80;     // 左右翻页热区宽

    private final HomeActivity home;
    private final Workspace workspace;
    private final FrameLayout dragLayer;

    private View dragGhost, dragSource;
    private LauncherDb.Favorite dragFav;
    private boolean settling; // 吸附/回飞动画进行中，屏蔽新拖拽

    private long edgeDwellStart;
    private int edgeDir;

    public DragController(HomeActivity home, Workspace workspace, FrameLayout dragLayer) {
        this.home = home;
        this.workspace = workspace;
        this.dragLayer = dragLayer;
    }

    public boolean dragging() { return dragGhost != null; }

    // ================= 手势回调（WidgetCard.EditDragCallback） =================

    @Override public void onDragStart(WidgetCard card) {
        if (settling) return; // 上一次吸附/回飞未结束，忽略新拖拽
        Object tag = card.getTag(R.id.tag_favorite);
        if (tag instanceof LauncherDb.Favorite) startDrag(card, (LauncherDb.Favorite) tag);
    }

    @Override public void onDragMove(float rawX, float rawY) {
        moveGhost(rawX, rawY);
    }

    @Override public void onDragEnd(float rawX, float rawY) {
        L.i("drag end (" + (int) rawX + "," + (int) rawY + ")");
        if (dragGhost == null || dragFav == null) return;
        if (rawY < EditOverlay.removeZoneBottomPx()) {
            home.removeFavorite(dragFav, dragSource);
            fadeOutGhost();
            return;
        }
        dropDragged();
    }

    @Override public void onDragCancel() {
        L.i("drag cancel");
        if (dragGhost == null || dragSource == null || dragFav == null) { endDrag(); return; }
        // 取消拖拽：位置不落位，ghost 飞回原格后恢复源卡
        RectF back = cellRectInLayer(workspace.currentPage(),
                dragFav.cellX, dragFav.cellY, dragFav.spanX, dragFav.spanY);
        flyGhostTo(back, this::endDrag);
    }

    // ================= 拖拽生命周期 =================

    private void startDrag(View source, LauncherDb.Favorite f) {
        dragSource = source;
        dragFav = f;
        if (dragGhost != null) dragLayer.removeView(dragGhost);

        FrameLayout ghost = new FrameLayout(home);
        View chrome = (source instanceof ViewGroup)
                ? ((ViewGroup) source).findViewWithTag("edit_chrome") : null;
        try {
            if (chrome != null) chrome.setVisibility(View.INVISIBLE);
            Bitmap bmp = Bitmap.createBitmap(Math.max(1, source.getWidth()),
                    Math.max(1, source.getHeight()), Bitmap.Config.ARGB_8888);
            source.draw(new Canvas(bmp));
            ImageView snap = new ImageView(home);
            snap.setImageBitmap(bmp);
            snap.setScaleType(ImageView.ScaleType.FIT_XY);
            ghost.addView(snap, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        } catch (Throwable t) {
            L.w("drag snapshot: " + t.getMessage());
        } finally {
            if (chrome != null) chrome.setVisibility(View.VISIBLE);
        }
        // 快照兜底轮廓：即使 TextureView 内容抓不到，也有清晰的卡片边界
        ghost.setBackground(new WidgetCard.CardDrawable(0x00000000, Theme.accent(),
                Ui.px(Theme.R_CARD_S)));
        ghost.setElevation(Ui.px(18));
        ghost.setAlpha(0.94f);
        ghost.setClickable(true);

        // 起拖位姿：源卡当前所在格，走统一换算（不再用 getX() + workspace.getLeft() 双路径）
        ViewGroup parent = (ViewGroup) source.getParent();
        CellLayout page = parent instanceof CellLayout ? (CellLayout) parent : workspace.currentPage();
        CellLayout.CellLayoutParams srcLp = CellLayout.paramsOf(source);
        RectF origin = cellRectInLayer(page, srcLp.cellX, srcLp.cellY, f.spanX, f.spanY);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                (int) origin.width(), (int) origin.height());
        lp.leftMargin = (int) origin.left;
        lp.topMargin = (int) origin.top;
        dragLayer.addView(ghost, lp);
        dragGhost = ghost;
        // 抬起感：0.96 → 1.03 微放大；吸附落位时缩回 1.0
        ghost.setScaleX(0.96f); ghost.setScaleY(0.96f);
        ghost.animate().scaleX(1.03f).scaleY(1.03f)
                .setDuration(140).setInterpolator(Design.easeOut()).start();
        source.setAlpha(0.18f);
        updateDropPreview();
        L.i("drag start " + f.spanX + "x" + f.spanY + " at " + f.screen + "#" + srcLp.cellX + "," + srcLp.cellY);
    }

    private void moveGhost(float rawX, float rawY) {
        if (dragGhost == null || dragFav == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dragGhost.getLayoutParams();
        lp.leftMargin = (int) rawX - GridGeometry.spanW(dragFav.spanX) / 2;
        lp.topMargin = (int) rawY - GridGeometry.spanH(dragFav.spanY) / 2;
        dragGhost.setLayoutParams(lp);
        updateDropPreview();
        // 删除区悬停反馈；悬停时清掉格高亮，避免红蓝并存歧义
        EditOverlay ov = home.editOverlay();
        boolean hoverRemove = rawY < EditOverlay.removeZoneBottomPx();
        if (ov != null) ov.setRemoveHover(hoverRemove);
        if (hoverRemove) workspace.currentPage().clearHighlight();
        // 拖卡至边缘驻留翻页；翻页后立即重算落点，驻留计时清零可连续跨页
        int dir = rawX < Ui.px(EDGE_ZONE) ? -1
                : (rawX > dragLayer.getWidth() - Ui.px(EDGE_ZONE) ? 1 : 0);
        if (dir != 0 && dir == edgeDir) {
            if (edgeDwellStart == 0) {
                edgeDwellStart = System.currentTimeMillis();
            } else if (System.currentTimeMillis() - edgeDwellStart >= EDGE_DWELL_MS) {
                int target = workspace.currentPageIndex() + dir;
                if (target >= 0 && target < workspace.pageCount()) {
                    workspace.snapToPage(target);
                    edgeDwellStart = 0;
                    updateDropPreview();
                    L.i("drag page flip -> " + target);
                }
            }
        } else {
            edgeDir = dir; edgeDwellStart = 0;
        }
    }

    /** 落点预览（错误前置）：可放/推得动=蓝，推不动=红 */
    private void updateDropPreview() {
        if (dragGhost == null || dragFav == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dragGhost.getLayoutParams();
        CellLayout page = workspace.currentPage();
        int cx = Math.max(0, Math.min(GridGeometry.COLS - dragFav.spanX,
                GridGeometry.toCellX(dragLayer.getWidth(), lp.leftMargin)));
        int cy = Math.max(0, Math.min(GridGeometry.ROWS - dragFav.spanY,
                GridGeometry.toCellY(lp.topMargin)));
        boolean free = page.areaFreeFor(cx, cy, dragFav.spanX, dragFav.spanY, dragSource);
        boolean ok = free || page.canPlaceWithPush(dragSource, cx, cy);
        page.setHighlight(cx, cy, dragFav.spanX, dragFav.spanY, ok);
    }

    private void dropDragged() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dragGhost.getLayoutParams();
        int cx = Math.max(0, Math.min(GridGeometry.COLS - dragFav.spanX,
                GridGeometry.toCellX(dragLayer.getWidth(), lp.leftMargin)));
        int cy = Math.max(0, Math.min(GridGeometry.ROWS - dragFav.spanY,
                GridGeometry.toCellY(lp.topMargin)));
        CellLayout page = workspace.currentPage();
        CellLayout srcPage = dragSource.getParent() instanceof CellLayout
                ? (CellLayout) dragSource.getParent() : page;
        CellLayout.CellLayoutParams srcLp = CellLayout.paramsOf(dragSource);
        int oldCx = srcLp.cellX, oldCy = srcLp.cellY;
        // 跨页拖拽（驻留翻页后松手）：源卡还挂在旧页，必须先摘到目标页再做落位判定，
        // 否则 lp 改的是旧页卡片、requestLayout 落在新页——松手后卡片留在原位（实车复现）。
        boolean crossPage = srcPage != page;
        if (crossPage) {
            srcPage.removeView(dragSource);
            srcPage.rebuildOccupied();
            page.addView(dragSource, new CellLayout.CellLayoutParams(
                    cx, cy, dragFav.spanX, dragFav.spanY));
            page.rebuildOccupied();
        }
        boolean placed;
        if (page.areaFreeFor(cx, cy, dragFav.spanX, dragFav.spanY, dragSource)) {
            srcLp.cellX = cx; srcLp.cellY = cy;
            page.requestLayout();
            placed = true;
        } else {
            placed = page.placeWithPush(dragSource, cx, cy); // 推挤带平移过渡
            if (placed) workspace.persistAll();              // 被推卡片的位置同步落库
        }
        if (!placed) {
            if (crossPage) {
                // 弹回原页原格：页面同步翻回去，用户看得到卡片回去的轨迹
                page.removeView(dragSource);
                page.rebuildOccupied();
                srcPage.addView(dragSource, new CellLayout.CellLayoutParams(
                        oldCx, oldCy, dragFav.spanX, dragFav.spanY));
                srcPage.rebuildOccupied();
                srcPage.requestLayout();
                workspace.snapToPage(workspace.pages().indexOf(srcPage));
            }
            home.toast(home.getString(R.string.toast_no_space_keep));
            RectF back = cellRectInLayer(srcPage, oldCx, oldCy, dragFav.spanX, dragFav.spanY);
            flyGhostTo(back, this::endDrag);
            return;
        }
        // 同步 Favorite 内存数据：撤销/取消拖拽的回飞语义依赖 f.cellX/cellY/screen
        dragFav.cellX = srcLp.cellX; dragFav.cellY = srcLp.cellY;
        dragFav.screen = workspace.pages().indexOf(page);
        L.i("drag drop -> page " + dragFav.screen + " cell " + srcLp.cellX + "," + srcLp.cellY
                + " cross=" + crossPage + " placed=" + placed);
        if (!crossPage && cx == oldCx && cy == oldCy) {
            endDrag(); // 同页原位放下，无动画
            return;
        }
        workspace.persistAll();
        RectF target = cellRectInLayer(page, srcLp.cellX, srcLp.cellY, dragFav.spanX, dragFav.spanY);
        flyGhostTo(target, this::endDrag);
    }

    // ================= 快捷方式卡触摸驱动（非 WidgetCard） =================

    private float scDownX, scDownY;
    private boolean scArmed;

    /**
     * 快捷方式卡（普通 FrameLayout，无 WidgetCard 手势链）在编辑态由 setResizeHandles
     * 挂接本监听：DOWN 记起点 → MOVE>8px 起拖 → UP 落位/删除。
     * 原实现只在长按里 startDrag，MOVE/UP 从未接通（ghost 卡死），本次补齐。
     * 与 WidgetCard 同一套 8px 起拖阈值；DOWN 不消费，保留长按等其他手势。
     */
    public boolean handleShortcutTouch(View v, android.view.MotionEvent e) {
        if (settling) return false;
        switch (e.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                scDownX = e.getRawX(); scDownY = e.getRawY();
                scArmed = false;
                return false;
            case android.view.MotionEvent.ACTION_MOVE:
                if (!scArmed) {
                    if (Math.abs(e.getRawX() - scDownX) > Ui.px(8)
                            || Math.abs(e.getRawY() - scDownY) > Ui.px(8)) {
                        Object tag = v.getTag(R.id.tag_favorite);
                        if (!(tag instanceof LauncherDb.Favorite)) return false;
                        scArmed = true;
                        startDrag(v, (LauncherDb.Favorite) tag);
                        moveGhost(e.getRawX(), e.getRawY());
                    }
                    return scArmed;
                }
                moveGhost(e.getRawX(), e.getRawY());
                return true;
            case android.view.MotionEvent.ACTION_UP:
                if (!scArmed) return false;
                scArmed = false;
                onDragEnd(e.getRawX(), e.getRawY());
                return true;
            case android.view.MotionEvent.ACTION_CANCEL:
                if (!scArmed) return false;
                scArmed = false;
                onDragCancel();
                return true;
            default:
                return scArmed;
        }
    }

    // ================= ghost 位姿与动画 =================

    /** (page, cell) → dragLayer 坐标矩形：落点/回飞/起拖共用的唯一换算入口 */
    private RectF cellRectInLayer(CellLayout page, int cx, int cy, int sx, int sy) {
        float x = workspace.getLeft() + page.getLeft() - workspace.getScrollX()
                + GridGeometry.cellLeft(page.getWidth(), cx);
        float y = workspace.getTop() + GridGeometry.cellTop(cy);
        return new RectF(x, y, x + GridGeometry.spanW(sx), y + GridGeometry.spanH(sy));
    }

    /** ghost 平滑飞向目标格（吸附/回飞共用）；期间 settling=true 屏蔽新拖拽 */
    private void flyGhostTo(RectF target, Runnable done) {
        final View ghost = dragGhost;
        if (ghost == null) { if (done != null) done.run(); return; }
        settling = true;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) ghost.getLayoutParams();
        float dx = target.left - lp.leftMargin;
        float dy = target.top - lp.topMargin;
        ghost.animate().cancel();
        ghost.animate().translationX(dx).translationY(dy).scaleX(1f).scaleY(1f)
                .setDuration(SNAP_MS).setInterpolator(Design.easeOut())
                .withEndAction(() -> {
                    settling = false;
                    if (done != null) done.run();
                }).start();
    }

    /** 拖拽删除：ghost 缩小淡出（源卡已由 removeFavorite 移除） */
    private void fadeOutGhost() {
        final View ghost = dragGhost;
        dragGhost = null; dragSource = null; dragFav = null;
        edgeDwellStart = 0; edgeDir = 0;
        clearPreview();
        if (ghost != null) {
            settling = true;
            ghost.animate().alpha(0f).scaleX(1.1f).scaleY(1.1f)
                    .setDuration(160).setInterpolator(Design.easeOut())
                    .withEndAction(() -> {
                        settling = false;
                        try { if (ghost.getParent() != null) dragLayer.removeView(ghost); }
                        catch (Throwable ignored) {}
                    }).start();
        }
    }

    private void endDrag() {
        clearPreview();
        final View ghost = dragGhost;
        final View src = dragSource;
        dragGhost = null; dragSource = null; dragFav = null;
        edgeDwellStart = 0; edgeDir = 0;
        if (src != null) src.animate().alpha(1f).setDuration(120).start();
        if (ghost != null) {
            dragLayer.post(() -> {
                try { if (ghost.getParent() != null) dragLayer.removeView(ghost); }
                catch (Throwable ignored) {}
            });
        }
    }

    private void clearPreview() {
        for (CellLayout p : workspace.pages()) p.clearHighlight();
        EditOverlay ov = home.editOverlay();
        if (ov != null) ov.setRemoveHover(false);
    }
}

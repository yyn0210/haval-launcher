# -*- coding: utf-8 -*-
"""修复批次 1：EditOverlay 触摸穿透 / HomeActivity 浮层栈 / endDrag 加固 / PageIndicator 可点。"""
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

# 1) EditOverlay 不拦截网格触摸
patch('ui/edit/EditOverlay.java', [(
    '''        bar.addView(done);
        setClickable(true); // 拦截透传
    }''',
    '''        bar.addView(done);
        // 根容器不消费触摸：网格区（卡片拖拽/⤡）需可穿透；仅顶部移除热区与底部完成条自身可交互
        setClickable(false);
        setFocusable(false);
        remove.setClickable(false);
        bar.setClickable(false);
    }'''
)])

# 2) HomeActivity 浮层栈（编辑条保持） + endDrag 加固
patch('ui/HomeActivity.java', [(
    '''    public void enterEdit() {
        editMode = true;
        workspace.setEditMode(true);
        setResizeHandles(true);
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.edit.EditOverlay(this);
        addOverlay(currentOverlay);
    }''',
    '''    private View editOverlayView;

    public void enterEdit() {
        editMode = true;
        workspace.setEditMode(true);
        setResizeHandles(true);
        if (editOverlayView == null) {
            editOverlayView = new com.janeluo.launcher.ui.edit.EditOverlay(this);
            addOverlayInternal(editOverlayView);
        }
        currentOverlay = editOverlayView;
    }'''
), (
    '''    public void exitEdit() {
        editMode = false;
        setResizeHandles(false);
        workspace.setEditMode(false);
        workspace.persistAll();
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
    }''',
    '''    public void exitEdit() {
        editMode = false;
        setResizeHandles(false);
        workspace.setEditMode(false);
        if (editOverlayView != null) {
            dragLayer.removeView(editOverlayView);
            editOverlayView = null;
        }
        currentOverlay = null;
        workspace.persistAll();
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
    }'''
), (
    '''    public void closeOverlay() {
        if (currentOverlay != null) {
            dragLayer.removeView(currentOverlay);
            currentOverlay = null;
        }
    }''',
    '''    public void closeOverlay() {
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
            lp.bottomMargin = Ui.px(DOCK_H + 12);
        } else {
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dockTop(), Gravity.TOP);
            lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        }
        return lp;
    }

    private void addOverlayInternal(View v) {
        dragLayer.addView(v, overlayParams(v));
    }'''
), (
    '''    public void showAllApps() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.AllAppsView(this);
        addOverlay(currentOverlay);
    }

    public void showGallery() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.GalleryView(this);
        addOverlay(currentOverlay);
    }

    public void showSettingsMenu() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.SettingsMenu(this);
        addOverlay(currentOverlay);
    }

    public void showHvacPanel() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.hvac.HvacPanelView(this);
        addOverlay(currentOverlay);
    }

    private void addOverlay(View v) {
        FrameLayout.LayoutParams lp;
        if (v instanceof SettingsMenu) {
            // P6 桌面设置：360px 宽卡片，贴 Dock 上缘左侧弹出
            lp = new FrameLayout.LayoutParams(Ui.px(360), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
            lp.leftMargin = Ui.px(48);
            lp.bottomMargin = Ui.px(DOCK_H + 12);
        } else {
            lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dockTop(), Gravity.TOP);
            lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE); // 状态栏区不被浮层覆盖
        }
        dragLayer.addView(v, lp);
    }''',
    '''    public void showAllApps() {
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
        currentOverlay = new com.janeluo.launcher.ui.SettingsMenu(this);
        addOverlayAbove(currentOverlay);
    }

    public void showHvacPanel() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.hvac.HvacPanelView(this);
        addOverlayAbove(currentOverlay);
    }'''
), (
    '''    private void endDrag() {
        if (dragGhost != null) { dragLayer.removeView(dragGhost); dragGhost = null; }
        dragSource = null; dragFav = null;
    }''',
    '''    private void endDrag() {
        final View ghost = dragGhost;
        dragGhost = null;
        if (ghost != null) {
            ghost.setOnTouchListener(null);
            dragLayer.post(() -> {
                try { if (ghost.getParent() != null) dragLayer.removeView(ghost); } catch (Throwable ignored) {}
            });
        }
        dragSource = null; dragFav = null;
    }'''
)])

# 3) PageIndicator 可点
patch('ui/PageIndicator.java', [(
    '''    @Override public boolean performClick() {
        // 点击区域近似按三分段映射到页
        if (clickListener != null && count > 1) {
            float frac = (getLastX()) / getWidth();
            int page = Math.max(0, Math.min(count - 1, (int) (frac * count)));
            clickListener.onDotClicked(page);
        }
        return super.performClick();
    }

    private float lastX = 0;

    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) lastX = e.getX();
        return super.onTouchEvent(e);
    }

    private float getLastX() { return lastX; }
}''',
    '''    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        if (count > 1) {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    return true;
                case android.view.MotionEvent.ACTION_UP: {
                    float frac = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, getWidth())));
                    int page = Math.max(0, Math.min(count - 1, (int) (frac * count)));
                    if (clickListener != null) clickListener.onDotClicked(page);
                    performClick();
                    return true;
                }
                default:
                    return true;
            }
        }
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}'''
)])
print('batch1 done')

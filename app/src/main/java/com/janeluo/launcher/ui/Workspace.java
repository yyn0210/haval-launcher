package com.janeluo.launcher.ui;

import android.content.Context;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.OverScroller;

import com.janeluo.launcher.R;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetCard;

import java.util.ArrayList;
import java.util.List;

/**
 * 多页工作区（WP-15 Workspace(PagedView) 简化自建）：
 * 页水平排布、滑动 320ms 贴齐、拖至边缘 300ms 翻页、视差 0.6 通知壁纸层、页指示器联动。
 * 空页自动删除（退出编辑态时）。
 */
public class Workspace extends ViewGroup {
    public interface ScrollListener { void onPageScrolled(float fraction, int page); void onPageSettled(int page); }

    private static final long SNAP_MS = 320;
    private static final float PAGE_FLIP_THRESHOLD = 0.4f;

    private final List<CellLayout> pages = new ArrayList<>();
    private final OverScroller scroller = new OverScroller(getContext());
    private VelocityTracker tracker;
    private int currentPage;
    private float downX, downY, lastX;
    private boolean dragging, editMode;
    private ScrollListener listener;
    private Runnable emptyClickListener;
    private long downTime;
    private long edgeDwellStart;
    private int edgeDir;

    public Workspace(Context c) {
        super(c);
        setClipChildren(false); setClipToPadding(false);
    }

    public void setScrollListener(ScrollListener l) { listener = l; }

    /** 空白单击（非拖拽/翻页）回调：编辑态用于「点空白退出」。 */
    public void setOnEmptyClickListener(Runnable r) { emptyClickListener = r; }

    public void addPage(CellLayout page) {
        pages.add(page);
        addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        requestLayout();
    }

    public List<CellLayout> pages() { return pages; }
    public CellLayout page(int i) { return pages.get(i); }
    public int pageCount() { return pages.size(); }
    public CellLayout currentPage() { return pages.get(Math.max(0, Math.min(pages.size() - 1, currentPage))); }
    public int currentPageIndex() { return currentPage; }

    public void snapToPage(int page) {
        if (pages.isEmpty()) return;
        page = Math.max(0, Math.min(pages.size() - 1, page));
        currentPage = page;
        if (getWidth() <= 0) { scrollTo(0, 0); notifySettled(); return; } // 尚未布局
        int target = page * getWidth();
        scroller.startScroll(getScrollX(), 0, (int) (target - getScrollX()), 0, (int) SNAP_MS);
        postInvalidateOnAnimation();
        notifySettled();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
        for (CellLayout p : pages) p.measure(wSpec, hSpec);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        for (int i = 0; i < pages.size(); i++) {
            int x = i * w;
            pages.get(i).layout(x, 0, x + w, b - t);
        }
        if (changed) scrollTo(currentPage * w, 0);
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), 0);
            notifyScroll();
            postInvalidateOnAnimation();
        }
    }

    private void notifyScroll() {
        if (listener != null && getWidth() > 0) {
            float frac = (float) getScrollX() / getWidth();
            listener.onPageScrolled(frac, currentPage);
        }
    }

    private void notifySettled() { if (listener != null) listener.onPageSettled(currentPage); }

    @Override public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downX = lastX = ev.getX(); downY = ev.getY();
                if (!scroller.isFinished()) scroller.abortAnimation();
                tracker = VelocityTracker.obtain();
                tracker.addMovement(ev);
                dragging = false;
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                if (tracker != null) tracker.addMovement(ev);
                if (!dragging && Math.abs(ev.getX() - downX) > Ui.px(24)
                        && Math.abs(ev.getX() - downX) > Math.abs(ev.getY() - downY) * 1.4f) {
                    dragging = true;
                    L.i("ws intercept drag start");
                    return true;
                }
                break;
            default: break;
        }
        return false;
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent ev) {
        if (tracker == null) tracker = VelocityTracker.obtain();
        tracker.addMovement(ev);
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downX = lastX = ev.getX();
                downY = ev.getY();
                downTime = System.currentTimeMillis();
                return true;
            case android.view.MotionEvent.ACTION_MOVE: {
                if (!dragging) {
                    // DOWN 直接落到 onTouchEvent 时（空白区），在 MOVE 中提升为拖拽态
                    float tdx = ev.getX() - downX;
                    float tdy = ev.getY() - downY;
                    if (Math.abs(tdx) > Ui.px(24) && Math.abs(tdx) > Math.abs(tdy) * 1.4f) {
                        dragging = true;
                        lastX = ev.getX();
                    } else {
                        return true; // 消费但不滚动（等待方向判定）
                    }
                }
                float dx = ev.getX() - lastX;
                lastX = ev.getX();
                int max = (pages.size() - 1) * getWidth();
                int nx = (int) (getScrollX() - dx);
                nx = Math.max(-Ui.px(80), Math.min(max + Ui.px(80), nx));
                scrollTo(nx, 0);
                notifyScroll();
                // 拖至边缘 300ms 翻页
                int dir = nx <= 0 ? -1 : (nx >= max && max > 0 ? 1 : 0);
                if (dir != 0 && dir == edgeDir) {
                    if (edgeDwellStart == 0) edgeDwellStart = System.currentTimeMillis();
                    else if (System.currentTimeMillis() - edgeDwellStart >= 300) {
                        int target = currentPage + dir;
                        if (target >= 0 && target < pages.size()) { snapToPage(target); edgeDwellStart = 0; }
                    }
                } else { edgeDwellStart = 0; edgeDir = dir; }
                return true;
            }
            case android.view.MotionEvent.ACTION_UP: {
                tracker.computeCurrentVelocity(1000);
                float vx = tracker.getXVelocity();
                tracker.recycle(); tracker = null;
                if (!dragging) {
                    // 短按空白（<450ms 且位移小）：编辑态点空白退出，避免和长按进编辑冲突
                    boolean tap = System.currentTimeMillis() - downTime < 450
                            && Math.abs(ev.getX() - downX) < Ui.px(12)
                            && Math.abs(ev.getY() - downY) < Ui.px(12);
                    if (tap && emptyClickListener != null) emptyClickListener.run();
                    return true;
                }
                dragging = false;
                int target;
                float scrolled = (float) getScrollX() / getWidth();
                if (Math.abs(vx) > 500) {
                    // 快速滑动：不论拖动距离，按方向翻到相邻页
                    // （原左滑 floor(scrolled+0.2) 需拖过 80% 屏宽，而右滑因边缘钳位总能返回）
                    target = vx < 0 ? (int) Math.ceil(scrolled + 0.0001f)
                            : (int) Math.floor(scrolled - 0.0001f);
                    target = Math.max(0, Math.min(pages.size() - 1, target));
                } else {
                    target = Math.round(scrolled);
                }
                L.i("workspace up dragging=" + dragging + " vx=" + (int) vx
                        + " scrolled=" + scrolled + " -> target=" + target);
                snapToPage(target);
                return true;
            }
            case android.view.MotionEvent.ACTION_CANCEL: {
                L.i("workspace CANCEL dragging=" + dragging);
                if (tracker != null) { tracker.recycle(); tracker = null; }
                dragging = false;
                return true;
            }
            default: return false;
        }
    }

    public void setEditMode(boolean on) {
        editMode = on;
        // 不持续抖动（2026-11 决策保留）：主流座舱编辑态用「静态缩放 + 角标操作层」表达；
        // 本次升级：进入时卡片错峰缩放（12ms 阶梯）+ 结束后一次性呼吸脉冲提示「可编辑」
        float scale = on ? 0.985f : 1f;
        int idx = 0;
        for (CellLayout p : pages) {
            for (int i = 0; i < p.getChildCount(); i++) {
                View v = p.getChildAt(i);
                if (v instanceof WidgetCard) {
                    final View card = v;
                    card.animate().cancel();
                    card.animate().scaleX(scale).scaleY(scale)
                            .setStartDelay(on ? Math.min(idx, 10) * 12L : 0)
                            .setDuration(on ? 160 : 140)
                            .setInterpolator(com.janeluo.launcher.util.Design.easeOut())
                            .withEndAction(on ? () -> breathe(card) : null)
                            .start();
                    idx++;
                }
            }
        }
        if (!on) removeEmptyPages();
    }

    /** 一次性呼吸脉冲（0.985→1.01→0.985，约 240ms）：只提示一次，不做持续抖动。 */
    private void breathe(View v) {
        if (!editMode) return;
        v.animate().scaleX(1.01f).scaleY(1.01f)
                .setDuration(110).setInterpolator(com.janeluo.launcher.util.Design.easeOut())
                .withEndAction(() -> v.animate().scaleX(0.985f).scaleY(0.985f)
                        .setDuration(130)
                        .setInterpolator(com.janeluo.launcher.util.Design.easeOut())
                        .start())
                .start();
    }

    public boolean isEditMode() { return editMode; }

    /** 空页自动删除（保留至少 1 页） */
    public void removeEmptyPages() {
        for (int i = pages.size() - 1; i >= 1; i--) {
            if (pages.get(i).getChildCount() == 0) {
                removeView(pages.get(i));
                pages.remove(i);
                if (currentPage >= pages.size()) currentPage = pages.size() - 1;
                snapToPage(currentPage);
                persistAll();
            }
        }
    }

    public void persistAll() {
        LauncherDb db = LauncherDb.get(getContext());
        db.clearFavorites();
        for (int s = 0; s < pages.size(); s++) {
            CellLayout p = pages.get(s);
            for (int i = 0; i < p.getChildCount(); i++) {
                View v = p.getChildAt(i);
                Object tag = v.getTag(R.id.tag_favorite);
                if (tag instanceof LauncherDb.Favorite) {
                    LauncherDb.Favorite orig = (LauncherDb.Favorite) tag;
                    LauncherDb.Favorite f = orig.copy();
                    f.screen = s;
                    // 保留原 _id（表已清空，重建后主键不变）：
                    // 按组件实例 id 拼 key 的设置（如 quick_tiles.visible.<id>）不因重排/重启失联。
                    f.id = orig.id;
                    CellLayout.CellLayoutParams lp = CellLayout.paramsOf(v);
                    f.cellX = lp.cellX; f.cellY = lp.cellY;
                    db.insertFavorite(f);
                    // 把重建后的 id 回写卡片 tag，保持内存与库一致
                    orig.id = f.id;
                }
            }
        }
    }
}

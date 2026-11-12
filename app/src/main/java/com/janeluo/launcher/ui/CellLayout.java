package com.janeluo.launcher.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 单页网格容器：12×3 固定网格，子视图经 CellLayoutParams(cellX/cellY/spanX/spanY) 摆位。
 * 占用格追踪支持：碰撞检测、首个空位查找、碰撞推挤（编辑态）。
 */
public class CellLayout extends ViewGroup {

    public static final class CellLayoutParams extends LayoutParams {
        public int cellX, cellY, spanX = 1, spanY = 1;
        public CellLayoutParams(int cx, int cy, int sx, int sy) {
            super(WRAP_CONTENT, WRAP_CONTENT);
            cellX = cx; cellY = cy; spanX = Math.max(1, sx); spanY = Math.max(1, sy);
        }
    }

    private final boolean[][] occupied = new boolean[GridGeometry.ROWS][GridGeometry.COLS];
    private int hlX = -1, hlY = -1, hlSX, hlSY;
    private boolean hlValid = true; // 高亮双态：可放=蓝 / 不可放=红（拖拽时预判，错误前置）
    private final android.graphics.Paint hlPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private final List<View> cellViews = new ArrayList<>();
    private boolean[][] highlight; // 编辑态目标格高亮（非 null 时叠加绘制）

    public CellLayout(Context c) { super(c); setClipChildren(false); setClipToPadding(false); }

    public static CellLayoutParams paramsOf(View v) {
        return (CellLayoutParams) v.getLayoutParams();
    }

    /** 占用矩阵重建 */
    public void rebuildOccupied() {
        for (boolean[] row : occupied) java.util.Arrays.fill(row, false);
        cellViews.clear();
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            CellLayoutParams lp = paramsOf(v);
            cellViews.add(v);
            mark(lp, true);
        }
    }

    private void mark(CellLayoutParams lp, boolean val) {
        for (int y = lp.cellY; y < Math.min(GridGeometry.ROWS, lp.cellY + lp.spanY); y++)
            for (int x = lp.cellX; x < Math.min(GridGeometry.COLS, lp.cellX + lp.spanX); x++)
                occupied[y][x] = val;
    }

    /** 编辑态目标格高亮（默认可放/蓝） */
    public void setHighlight(int cx, int cy, int sx, int sy) {
        setHighlight(cx, cy, sx, sy, true);
    }

    /** 编辑态目标格高亮，valid=false 时画红色（落点不可放，松手会失败） */
    public void setHighlight(int cx, int cy, int sx, int sy, boolean valid) {
        hlX = cx; hlY = cy; hlSX = sx; hlSY = sy;
        hlValid = valid;
        invalidate();
    }

    public void clearHighlight() { hlX = -1; invalidate(); }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        super.dispatchDraw(canvas);
        if (hlX >= 0) {
            hlPaint.setColor(hlValid ? 0x553d7bff : 0x66ff5252);
            hlPaint.setStyle(android.graphics.Paint.Style.FILL);
            float left = GridGeometry.cellLeft(getWidth(), hlX);
            float top = GridGeometry.cellTop(hlY);
            android.graphics.RectF r = new android.graphics.RectF(left, top,
                    left + GridGeometry.spanW(hlSX), top + GridGeometry.spanH(hlSY));
            canvas.drawRoundRect(r, Ui.px(20), Ui.px(20), hlPaint);
        }
    }

    /** 区域是否空闲 */
    public boolean isFree(int cx, int cy, int sx, int sy) {
        if (cx < 0 || cy < 0 || cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        for (int y = cy; y < cy + sy; y++)
            for (int x = cx; x < cx + sx; x++)
                if (occupied[y][x]) return false;
        return true;
    }

    /** 首个可容纳 (sx,sy) 的空位；找不到返回 null */
    public int[] firstFree(int sx, int sy) {
        for (int y = 0; y + sy <= GridGeometry.ROWS; y++)
            for (int x = 0; x + sx <= GridGeometry.COLS; x++)
                if (isFree(x, y, sx, sy)) return new int[]{x, y};
        return null;
    }

    /** 区域内是否包含某视图 */
    public boolean areaFreeFor(int cx, int cy, int sx, int sy, View self) {
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v == self) continue;
            if (overlaps(paramsOf(v), cx, cy, sx, sy)) return false;
        }
        return true;
    }

    /** 区域是否空闲（排除 self 自身占位） */
    public boolean isFreeWithSelf(int cx, int cy, int sx, int sy, View self) {
        if (cx < 0 || cy < 0 || cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v == self) continue;
            if (overlaps(paramsOf(v), cx, cy, sx, sy)) return false;
        }
        return true;
    }

    /**
     * 矩形相交判定（逐子 View 比较，不能走 {@link #viewAt}）。
     * 放大卡片时自身已先按新跨度改过 LayoutParams，viewAt 会先命中自身，
     * 从而漏掉被压在下面的邻居——曾导致导航放大到 6×3 后与能耗/胎压重叠。
     */
    private static boolean overlaps(CellLayoutParams lp, int cx, int cy, int sx, int sy) {
        return cx < lp.cellX + lp.spanX && cx + sx > lp.cellX
                && cy < lp.cellY + lp.spanY && cy + sy > lp.cellY;
    }

    /** 首个可容纳空位（排除 self；供档位切换落位） */
    public int[] firstFreeExcluding(int sx, int sy, View self) {
        for (int y = 0; y + sy <= GridGeometry.ROWS; y++)
            for (int x = 0; x + sx <= GridGeometry.COLS; x++)
                if (isFreeWithSelf(x, y, sx, sy, self)) return new int[]{x, y};
        return null;
    }

    private View viewAt(int x, int y) {
        for (View v : cellViews) {
            CellLayoutParams lp = paramsOf(v);
            if (x >= lp.cellX && x < lp.cellX + lp.spanX && y >= lp.cellY && y < lp.cellY + lp.spanY) return v;
        }
        return null;
    }

    /**
     * 与目标新矩形相交的子视图（矩形相交判定，排除 self）。
     * 不能用 viewAt 逐格收集：档位切换会先把自身 LayoutParams 改成新跨度，
     * 放大后的自身会先命中每个格子，把真正压在下面的邻居全部遮蔽
     * ——曾导致导航 4×3→6×3 时「无需推挤」直接落位，与媒体卡重叠（2026-11-12 实车）。
     */
    public List<View> overlappingViews(int cx, int cy, int sx, int sy, View self) {
        List<View> out = new ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v == self) continue;
            if (overlaps(paramsOf(v), cx, cy, sx, sy)) out.add(v);
        }
        return out;
    }

    /** 按 (cx,cy,sx,sy) 直接标记/清除占用（mark(CellLayoutParams) 的矩形版本）。 */
    private void markRect(int cx, int cy, int sx, int sy, boolean val) {
        for (int y = cy; y < Math.min(GridGeometry.ROWS, cy + sy); y++)
            for (int x = cx; x < Math.min(GridGeometry.COLS, cx + sx); x++)
                occupied[y][x] = val;
    }

    /** 重建占用矩阵但跳过 self（推挤搜索期间 target 的旧位要清空、新位要预占）。 */
    private void rebuildOccupiedExcluding(View self) {
        for (boolean[] row : occupied) java.util.Arrays.fill(row, false);
        cellViews.clear();
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v == self) continue;
            cellViews.add(v);
            mark(paramsOf(v), true);
        }
    }

    /** 碰撞推挤：与目标区重叠的视图沿 +x/+y 方向推到最近空位；无法推挤返回 false；被推卡片平移过渡 */
    public boolean placeWithPush(View target, int cx, int cy) {
        CellLayoutParams lp = paramsOf(target);
        int sx = lp.spanX, sy = lp.spanY;
        if (cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        // 收集受影响视图：矩形相交，不被放大的自身遮蔽
        List<View> pushed = overlappingViews(cx, cy, sx, sy, target);
        // 摘除自身占位，并预占新落位区域：推挤搜索不得把别的卡推进 target 的新位置，
        // 否则推完必然与 target 重叠（同一位也不会被两张被推卡抢占：逐张即时提交占位）
        rebuildOccupiedExcluding(target);
        markRect(cx, cy, sx, sy, true);
        List<int[]> newPositions = new ArrayList<>();
        for (View p : pushed) {
            CellLayoutParams plp = paramsOf(p);
            int[] np = findPushPos(plp.spanX, plp.spanY, cx + sx, cy);
            if (np == null) { // 回滚
                rebuildOccupied();
                return false;
            }
            newPositions.add(np);
            markRect(np[0], np[1], plp.spanX, plp.spanY, true);
        }
        // 记录被推视图的旧布局位置：落位后按差值做补偿平移（拖拽即所得的过渡反馈）
        List<int[]> oldPos = new ArrayList<>();
        for (View p : pushed) oldPos.add(new int[]{p.getLeft(), p.getTop()});
        for (int i = 0; i < pushed.size(); i++) {
            CellLayoutParams plp = paramsOf(pushed.get(i));
            int[] np = newPositions.get(i);
            plp.cellX = np[0]; plp.cellY = np[1];
        }
        lp.cellX = cx; lp.cellY = cy;
        rebuildOccupied();
        requestLayout();
        animatePushed(pushed, oldPos);
        return true;
    }

    /** 模拟能否推挤落位（不动真格、不改占位）：拖拽高亮预判用，与 placeWithPush 同一套查找逻辑 */
    public boolean canPlaceWithPush(View target, int cx, int cy) {
        CellLayoutParams lp = paramsOf(target);
        return canPlaceWithPush(target, cx, cy, lp.spanX, lp.spanY);
    }

    /** 跨跨度模拟推挤（sizeMode 切换腾位用）：按给定 (sx,sy) 试探，不改自身 LayoutParams 与占位 */
    public boolean canPlaceWithPush(View target, int cx, int cy, int sx, int sy) {
        if (cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        List<View> pushed = overlappingViews(cx, cy, sx, sy, target);
        if (pushed.isEmpty()) return true;
        // 与 placeWithPush 同一套预占逻辑：新区域占住、逐张即时提交，模拟结果才一致
        rebuildOccupiedExcluding(target);
        markRect(cx, cy, sx, sy, true);
        boolean ok = true;
        for (View p : pushed) {
            CellLayoutParams plp = paramsOf(p);
            int[] np = findPushPos(plp.spanX, plp.spanY, cx + sx, cy);
            if (np == null) { ok = false; break; }
            markRect(np[0], np[1], plp.spanX, plp.spanY, true);
        }
        rebuildOccupied();
        return ok;
    }

    /** 被推卡片平移过渡：布局落定后按新旧差值补偿，再动画归零（250ms easeOut） */
    private void animatePushed(List<View> pushed, List<int[]> oldPos) {
        for (int i = 0; i < pushed.size(); i++) {
            final View v = pushed.get(i);
            final int[] old = oldPos.get(i);
            v.post(() -> {
                float dx = old[0] - v.getLeft(), dy = old[1] - v.getTop();
                if (dx == 0 && dy == 0) return;
                v.animate().cancel();
                v.setTranslationX(dx); v.setTranslationY(dy);
                v.animate().translationX(0f).translationY(0f)
                        .setDuration(250).setInterpolator(Design.easeOut()).start();
            });
        }
    }

    private int[] findPushPos(int sx, int sy, int searchFromX, int searchFromY) {
        for (int y = searchFromY; y + sy <= GridGeometry.ROWS; y++) {
            for (int x = (y == searchFromY ? searchFromX : 0); x + sx <= GridGeometry.COLS; x++) {
                if (isFree(x, y, sx, sy)) return new int[]{x, y};
            }
        }
        return null;
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            CellLayoutParams lp = paramsOf(v);
            int cw = GridGeometry.spanW(lp.spanX), ch = GridGeometry.spanH(lp.spanY);
            v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            CellLayoutParams lp = paramsOf(v);
            int x = GridGeometry.cellLeft(w, lp.cellX);
            int y = GridGeometry.cellTop(lp.cellY);
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
        }
    }
}

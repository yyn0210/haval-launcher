package com.janeluo.launcher.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 单页网格容器：12×4 固定网格，子视图经 CellLayoutParams(cellX/cellY/spanX/spanY) 摆位。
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

    /** 编辑态目标格高亮 */
    public void setHighlight(int cx, int cy, int sx, int sy) {
        hlX = cx; hlY = cy; hlSX = sx; hlSY = sy;
        invalidate();
    }

    public void clearHighlight() { hlX = -1; invalidate(); }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        super.dispatchDraw(canvas);
        if (hlX >= 0) {
            hlPaint.setColor(0x553d7bff);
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
        for (int y = cy; y < Math.min(GridGeometry.ROWS, cy + sy); y++)
            for (int x = cx; x < Math.min(GridGeometry.COLS, cx + sx); x++) {
                View o = viewAt(x, y);
                if (o != null && o != self) return false;
            }
        return true;
    }

    /** 区域是否空闲（排除 self 自身占位） */
    public boolean isFreeWithSelf(int cx, int cy, int sx, int sy, View self) {
        if (cx < 0 || cy < 0 || cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        for (int y = cy; y < cy + sy; y++)
            for (int x = cx; x < cx + sx; x++) {
                View o = viewAt(x, y);
                if (o != null && o != self) return false;
            }
        return true;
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

    /** 碰撞推挤：与目标区重叠的视图沿 +x/+y 方向推到最近空位；无法推挤返回 false */
    public boolean placeWithPush(View target, int cx, int cy) {
        CellLayoutParams lp = paramsOf(target);
        int sx = lp.spanX, sy = lp.spanY;
        if (cx + sx > GridGeometry.COLS || cy + sy > GridGeometry.ROWS) return false;
        // 收集受影响视图
        List<View> pushed = new ArrayList<>();
        for (int y = cy; y < cy + sy; y++)
            for (int x = cx; x < cx + sx; x++) {
                View o = viewAt(x, y);
                if (o != null && o != target && !pushed.contains(o)) pushed.add(o);
            }
        // 先临时移除 target 自身占位
        mark(lp, false);
        cellViews.remove(target);
        // 尝试推挤
        List<int[]> newPositions = new ArrayList<>();
        for (View p : pushed) {
            CellLayoutParams plp = paramsOf(p);
            int[] np = findPushPos(plp.spanX, plp.spanY, cx + sx, cy);
            if (np == null) { // 回滚
                rebuildOccupied();
                return false;
            }
            newPositions.add(np);
        }
        for (int i = 0; i < pushed.size(); i++) {
            CellLayoutParams plp = paramsOf(pushed.get(i));
            int[] np = newPositions.get(i);
            plp.cellX = np[0]; plp.cellY = np[1];
        }
        lp.cellX = cx; lp.cellY = cy;
        rebuildOccupied();
        requestLayout();
        return true;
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

package com.janeluo.launcher.ui;

import com.janeluo.launcher.util.Ui;

/**
 * 12×4 网格几何（feature-design §4，2026-11-05 底栏压缩后修订）：
 * cell 137×134、格距 16、左右边距 48（设计像素）；内容区 y40..624（底栏 96）；
 * 状态栏区 0-40 不被浮层覆盖。运行时经 Ui.px 缩放。
 */
public final class GridGeometry {
    public static final int COLS = 12, ROWS = 4;
    public static final int CELL_W = 137, CELL_H = 134, GAP = 16, MARGIN = 48, STATUS_SAFE = 40;
    public static final int GRID_W = COLS * CELL_W + (COLS - 1) * GAP;   // 1820
    public static final int GRID_H = ROWS * CELL_H + (ROWS - 1) * GAP;   // 584

    /** 网格左缘 x（设计 px → 实际 px） */
    public static int gridLeft(int viewW) { return (viewW - Ui.px(GRID_W)) / 2; }
    /** 网格顶缘 y（实际 px；状态栏安全区下沿起，4 行恰好收于 Dock 上缘） */
    public static int gridTop() { return Ui.px(STATUS_SAFE); }

    /** cell 坐标 → 实际 px 矩形 */
    public static int cellLeft(int viewW, int cellX) { return gridLeft(viewW) + Ui.px(cellX * (CELL_W + GAP)); }
    public static int cellTop(int cellY) { return gridTop() + Ui.px(cellY * (CELL_H + GAP)); }
    public static int spanW(int spanX) { return Ui.px(spanX * CELL_W + (spanX - 1) * GAP); }
    public static int spanH(int spanY) { return Ui.px(spanY * CELL_H + (spanY - 1) * GAP); }

    /** 实际 px → cell 坐标 */
    public static int toCellX(int viewW, float px) {
        int rel = (int) (px - gridLeft(viewW));
        return Math.max(0, Math.min(COLS - 1, rel / Ui.px(CELL_W + GAP)));
    }

    public static int toCellY(float py) {
        int rel = (int) (py - gridTop());
        return Math.max(0, Math.min(ROWS - 1, rel / Ui.px(CELL_H + GAP)));
    }

    private GridGeometry() {}
}

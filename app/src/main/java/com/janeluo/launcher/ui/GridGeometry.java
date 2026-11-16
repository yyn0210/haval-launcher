package com.janeluo.launcher.ui;

import com.janeluo.launcher.util.Ui;

/**
 * 12×3 网格几何（2026-11-10 v5 edge-to-edge 状态栏）：
 * 顶部 10px 光学内缩 + 48px 状态栏（时间/车辆读数/天气/连接态，独立于网格）
 * + 12px 呼吸 + 3 行 × 170px；cell 137×170、格距 16、左右边距 48；
 * 内容区 y0..624（底栏 96），系统状态栏改为透明，桌面整幅绘制到屏幕顶端。
 *
 * 高度账本：10（顶部内缩）+ 48（状态栏）+ 12（间隔）+ 3×170 + 2×16 = 612；
 * 网格底 612 与 Dock 顶 624 之间正好 12px，与顶部呼吸对称。
 *
 * 为什么不再预留 40px：本车 GwmSystemUI 状态栏视觉为空（透明窗口），
 * 预留 40px 只会在屏幕顶部留下一条 40px 的死区，把整条状态栏压到 y51 才开始。
 * v5 把桌面画到屏幕顶端，状态栏内容从 y≈22 起（时间字形），视觉上真正"贴顶"。
 */
public final class GridGeometry {
    public static final int COLS = 12, ROWS = 3;
    public static final int CELL_W = 137, CELL_H = 170, GAP = 16, MARGIN = 48, STATUS_SAFE = 10;
    public static final int RAIL_H = 48, RAIL_GAP = 12;
    public static final int GRID_W = COLS * CELL_W + (COLS - 1) * GAP;   // 1820
    public static final int GRID_H = ROWS * CELL_H + (ROWS - 1) * GAP;   // 542
    public static final int DOCK_H = 96;

    /** 网格左缘 x（设计 px → 实际 px） */
    public static int gridLeft(int viewW) { return (viewW - Ui.px(GRID_W)) / 2; }
    /**
     * 网格顶缘 y（实际 px）= 状态栏安全区 + 仪表带 + 间隔。
     * 固定 1920×720 基线：不做「按屏幕高度垂直居中」——车载 DisplayMetrics 会排除
     * 80px 系统状态栏，按它居中/截断会把底排卡片压到 Dock 下面。
     */
    public static int gridTop() { return Ui.px(STATUS_SAFE + RAIL_H + RAIL_GAP); }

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

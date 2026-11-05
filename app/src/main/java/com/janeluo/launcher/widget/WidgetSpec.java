package com.janeluo.launcher.widget;

/**
 * 小组件规格常量：类型 9 类 + 尺寸档位 5 档（feature-design §3/§4 档位表）。
 * 网格 12×4（cell 137×134）；SMALL 2×1(290×134) MEDIUM 4×2(596×284) LARGE 6×2(902×284)
 * LARGE纵扩 6×4(902×584) WIDE 12×1(1820×134)。
 */
public final class WidgetSpec {
    public static final int TYPE_MEDIA = 1, TYPE_NAVI = 2, TYPE_WEATHER = 3, TYPE_CLOCK = 4,
            TYPE_VEHICLE = 5, TYPE_TIRE = 6, TYPE_BT = 7, TYPE_RECENT = 8, TYPE_QUICK = 9;

    public static final int SIZE_SMALL = 0, SIZE_MEDIUM = 1, SIZE_LARGE = 2, SIZE_LARGE_TALL = 3, SIZE_WIDE = 4;

    /** 各类型支持的档位（受限组件锁档；导航仅 MEDIUM↔LARGE纵扩 两档循环） */
    public static int[] supportedSizes(int type) {
        switch (type) {
            case TYPE_MEDIA: return new int[]{SIZE_MEDIUM, SIZE_LARGE};
            case TYPE_NAVI: return new int[]{SIZE_MEDIUM, SIZE_LARGE_TALL};
            case TYPE_WEATHER: return new int[]{SIZE_SMALL, SIZE_MEDIUM};
            case TYPE_CLOCK: return new int[]{SIZE_SMALL};
            case TYPE_VEHICLE: return new int[]{SIZE_WIDE};
            case TYPE_TIRE: return new int[]{SIZE_SMALL};
            case TYPE_BT: return new int[]{SIZE_SMALL};
            case TYPE_RECENT: return new int[]{SIZE_SMALL, SIZE_MEDIUM};
            case TYPE_QUICK: return new int[]{SIZE_SMALL};
            default: return new int[]{SIZE_SMALL};
        }
    }

    /** ⤡ 循环：返回下一档（仅两档循环者返回下一档；单档/锁档返回 -1 表示不可切换） */
    public static int nextSize(int type, int current) {
        int[] sizes = supportedSizes(type);
        if (sizes.length < 2) return -1;
        for (int i = 0; i < sizes.length; i++) {
            if (sizes[i] == current) return sizes[(i + 1) % sizes.length];
        }
        return sizes[0];
    }

    public static int spanX(int sizeMode) {
        switch (sizeMode) {
            case SIZE_SMALL: return 2;
            case SIZE_MEDIUM: return 4;
            case SIZE_LARGE: case SIZE_LARGE_TALL: return 6;
            case SIZE_WIDE: return 12;
            default: return 2;
        }
    }

    public static int spanY(int sizeMode) {
        switch (sizeMode) {
            case SIZE_SMALL: case SIZE_WIDE: return 1;
            case SIZE_MEDIUM: case SIZE_LARGE: return 2;
            case SIZE_LARGE_TALL: return 4;
            default: return 1;
        }
    }

    public static String sizeLabel(int sizeMode) {
        switch (sizeMode) {
            case SIZE_SMALL: return "小卡 2×1";
            case SIZE_MEDIUM: return "中卡 4×2";
            case SIZE_LARGE: return "大卡 6×2";
            case SIZE_LARGE_TALL: return "大卡 6×4";
            case SIZE_WIDE: return "宽条 12×1";
            default: return "";
        }
    }

    public static String typeLabel(int type) {
        switch (type) {
            case TYPE_MEDIA: return "媒体";
            case TYPE_NAVI: return "导航";
            case TYPE_WEATHER: return "天气";
            case TYPE_CLOCK: return "时钟";
            case TYPE_VEHICLE: return "车辆信息";
            case TYPE_TIRE: return "胎压";
            case TYPE_BT: return "蓝牙";
            case TYPE_RECENT: return "最近应用";
            case TYPE_QUICK: return "快捷开关";
            default: return "组件";
        }
    }

    /** 画廊分页（P3：推荐|车辆|媒体|信息|快捷） */
    public static int galleryTab(int type) {
        switch (type) {
            case TYPE_VEHICLE: case TYPE_TIRE: return 1;
            case TYPE_MEDIA: case TYPE_NAVI: return 2;
            case TYPE_WEATHER: case TYPE_CLOCK: case TYPE_BT: return 3;
            case TYPE_RECENT: case TYPE_QUICK: return 4;
            default: return 0;
        }
    }

    private WidgetSpec() {}
}

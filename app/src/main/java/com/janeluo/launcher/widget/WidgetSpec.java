package com.janeluo.launcher.widget;

/**
 * 小组件规格常量：类型 12 类 + 尺寸档位 6 档。
 * 网格 12×3（cell 137×170）；SMALL 2×1 COMPACT 3×2 MEDIUM 4×2 LARGE 6×2
 * LARGE纵扩 4×3（导航纯地图卡=高德绘制区宽度） WIDE 12×1。
 * 导航三档全部纵向铺满（2026-11-12 二次改版）：4×3 纯地图 / 6×3 大地图 / 12×3 全幅驾驶台；
 * 7×2 中卡已删除，6×3 信息栏实车反馈删除（4×3/6×3 卡片=整幅地图，12×3 右侧为驾驶台）。
 * 媒体卡另有 2×2(SMALL) / 3×2(COMPACT) 两档响应式布局。
 */
public final class WidgetSpec {
    public static final int TYPE_MEDIA = 1, TYPE_NAVI = 2, TYPE_WEATHER = 3, TYPE_CLOCK = 4,
            TYPE_VEHICLE = 5, TYPE_TIRE = 6, TYPE_BT = 7, TYPE_RECENT = 8, TYPE_QUICK = 9,
            TYPE_OFFROAD = 10, TYPE_STATUS = 11, TYPE_ENERGY = 12;

    public static final int SIZE_SMALL = 0, SIZE_MEDIUM = 1, SIZE_LARGE = 2, SIZE_LARGE_TALL = 3,
            SIZE_WIDE = 4, SIZE_COMPACT = 5;

    /** 各类型支持的档位（受限组件锁档；导航三档全部纵向铺满：4×3 ↔ 6×3 ↔ 12×3 循环） */
    public static int[] supportedSizes(int type) {
        switch (type) {
            case TYPE_MEDIA: return new int[]{SIZE_SMALL, SIZE_COMPACT, SIZE_MEDIUM, SIZE_LARGE};
            case TYPE_NAVI: return new int[]{SIZE_LARGE_TALL, SIZE_LARGE, SIZE_WIDE};
            case TYPE_WEATHER: return new int[]{SIZE_SMALL, SIZE_MEDIUM};
            case TYPE_CLOCK: return new int[]{SIZE_SMALL};
            case TYPE_VEHICLE: return new int[]{SIZE_WIDE};
            case TYPE_TIRE: return new int[]{SIZE_SMALL};
            case TYPE_BT: return new int[]{SIZE_SMALL};
            case TYPE_RECENT: return new int[]{SIZE_SMALL, SIZE_MEDIUM};
            case TYPE_QUICK: return new int[]{SIZE_SMALL};
            case TYPE_OFFROAD: return new int[]{SIZE_MEDIUM, SIZE_LARGE};
            case TYPE_STATUS: return new int[]{SIZE_WIDE};
            case TYPE_ENERGY: return new int[]{SIZE_SMALL};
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

    /**
     * 按类型 × 档位的真实跨度（2026-11-12 导航全高三档）。
     *
     * 默认布局按「主视觉」手工调过个别组件的跨度（媒体 5×2、最近应用 6×1、
     * 能耗/胎压 3×1），与通用档位表并不一致。尺寸切换、画廊预览、添加组件都必须走这张表，
     * 否则大卡切回中卡时会被改成通用的 4×2，既回不到原跨度，也可能因为变宽而「空间不足」。
     */
    public static int spanXFor(int type, int sizeMode) {
        switch (type) {
            case TYPE_NAVI:
                // 导航三档全部纵向铺满（spanY=3）。7×2（1055px 宽）已删除；
                // 6×3 信息栏已删除（2026-11-12 实车反馈）：4×3/6×3 卡片=整幅地图，
                // 12×3 地图窗格恒为 596px（4 列），右侧交给驾驶台。
                if (sizeMode == SIZE_LARGE_TALL) return 4;
                if (sizeMode == SIZE_LARGE) return 6;
                if (sizeMode == SIZE_WIDE) return 12;
                return 4; // 旧 SIZE_MEDIUM 等非法档位：收敛到 4×3 纯地图
            case TYPE_MEDIA:
                if (sizeMode == SIZE_SMALL) return 2;
                if (sizeMode == SIZE_COMPACT) return 3;
                return sizeMode == SIZE_LARGE ? 5 : 4;
            case TYPE_RECENT:
                return sizeMode == SIZE_MEDIUM ? 6 : 2;
            case TYPE_ENERGY:
                return 3;
            case TYPE_TIRE:
                // 2026-11-16 用户实车布局：胎压 2×1，与天气/蓝牙同宽
                return 2;
            case TYPE_STATUS:
                return 12;
            default:
                return spanX(sizeMode);
        }
    }

    public static int spanYFor(int type, int sizeMode) {
        switch (type) {
            case TYPE_NAVI:
                return 3; // 全高三档：纵向铺满工作区
            case TYPE_MEDIA:
                return 2;
            case TYPE_RECENT:
                return 1;
            case TYPE_ENERGY: case TYPE_TIRE:
            case TYPE_STATUS:
                return 1;
            default:
                return spanY(sizeMode);
        }
    }

    /** 画廊/编辑层的尺寸文案：名称 + 该类型该档位的真实跨度。 */
    public static String sizeLabelFor(int type, int sizeMode) {
        String name;
        switch (type) {
            case TYPE_NAVI:
                name = naviSizeName(sizeMode);
                break;
            case TYPE_STATUS: name = "顶部仪表带"; break;
            case TYPE_ENERGY: case TYPE_TIRE: name = "信息卡"; break;
            default: name = sizeName(sizeMode); break;
        }
        return name + " " + spanXFor(type, sizeMode) + "×" + spanYFor(type, sizeMode);
    }

    /** 导航三档的语义名（全部纵向铺满；4×3/6×3 纯地图，12×3 带驾驶台）。 */
    public static String naviSizeName(int sizeMode) {
        switch (sizeMode) {
            case SIZE_LARGE_TALL: return "纯地图";
            case SIZE_LARGE: return "大地图";
            case SIZE_WIDE: return "全幅驾驶台";
            default: return "纯地图";
        }
    }

    public static String sizeName(int sizeMode) {
        switch (sizeMode) {
            case SIZE_SMALL: return "小卡";
            case SIZE_COMPACT: return "紧凑卡";
            case SIZE_MEDIUM: return "中卡";
            case SIZE_LARGE: return "大卡";
            case SIZE_LARGE_TALL: return "大卡";
            case SIZE_WIDE: return "宽条";
            default: return "";
        }
    }

    /** 通用档位跨度（仅当类型没有专门条目时使用，例如快捷方式/未知组件）。 */
    public static int spanX(int sizeMode) {
        switch (sizeMode) {
            case SIZE_SMALL: return 2;
            case SIZE_COMPACT: return 3;
            case SIZE_MEDIUM: return 4;
            case SIZE_LARGE: case SIZE_LARGE_TALL: return 6;
            case SIZE_WIDE: return 12;
            default: return 2;
        }
    }

    public static int spanY(int sizeMode) {
        switch (sizeMode) {
            case SIZE_SMALL: case SIZE_WIDE: return 1;
            case SIZE_COMPACT: case SIZE_MEDIUM: case SIZE_LARGE: return 2;
            case SIZE_LARGE_TALL: return 3;
            default: return 1;
        }
    }

    public static String sizeLabel(int sizeMode) {
        return sizeName(sizeMode) + " " + spanX(sizeMode) + "×" + spanY(sizeMode);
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
            case TYPE_OFFROAD: return "越野";
            case TYPE_STATUS: return "状态轨";
            case TYPE_ENERGY: return "能耗";
            default: return "组件";
        }
    }

    /** 画廊分页（P3：推荐|车辆|媒体|信息|快捷） */
    public static int galleryTab(int type) {
        switch (type) {
            case TYPE_VEHICLE: case TYPE_TIRE: case TYPE_OFFROAD: case TYPE_ENERGY: return 1;
            case TYPE_MEDIA: case TYPE_NAVI: return 2;
            case TYPE_WEATHER: case TYPE_CLOCK: case TYPE_BT: case TYPE_STATUS: return 3;
            case TYPE_RECENT: case TYPE_QUICK: return 4;
            default: return 0;
        }
    }

    private WidgetSpec() {}
}

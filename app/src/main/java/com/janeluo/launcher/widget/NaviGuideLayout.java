package com.janeluo.launcher.widget;

/**
 * 导航卡左上引导胶囊（{@code NaviWidget} 的 guideBar）横向宽度分配策略（PRODUCT-30）。
 *
 * <p>背景：胶囊内一行依次是转向图标、距离/路名、ETA/剩余、车速 chip。原实现全部
 * {@code WRAP_CONTENT}，转向距离只靠 {@code maxWidth(170) + ellipsize} 兜底；ETA 文本一长
 * 或密度偏高，行内空间不足时距离会被压成 {@code 4…}。
 *
 * <p>这里把宽度分配收敛成确定性优先级：
 * <ol>
 *   <li><b>转向距离</b>（如 {@code 400m} / {@code 1.2km} / {@code 50m}）：按自然宽度整段保留，
 *       永不被压缩；</li>
 *   <li><b>车速 chip</b>：保留自然宽度（先为距离让出空间）；</li>
 *   <li><b>ETA 区</b>：优先给自然宽度，行宽不够时这一区先被压窄（TextView 单行省略）；</li>
 *   <li><b>路名</b>：最低优先级，吃掉前三者剩下的空间，不够就省略。</li>
 * </ol>
 *
 * <p>纯 Java，可在 JVM 单测覆盖；View 侧只负责按结果 {@code EXACTLY} 回测子 View。
 */
public final class NaviGuideLayout {

    public static final class Widths {
        /** 距离 + 路名竖排组的宽度（保证 ≥ 距离自然宽度） */
        public final int gtext;
        /** ETA 区宽度（不足时由 TextView 省略） */
        public final int eta;
        /** 车速 chip 宽度（0 = 隐藏） */
        public final int speed;
        /** 本次分配为距离保留的完整宽度（诊断 / 单测断言用） */
        public final int dist;

        Widths(int gtext, int eta, int speed, int dist) {
            this.gtext = gtext;
            this.eta = eta;
            this.speed = speed;
            this.dist = dist;
        }
    }

    /**
     * @param contentWidth 行内可用宽度（已扣除行左右 padding）
     * @param iconW        转向图标宽度（固定）
     * @param marginsW     可见子项左右 margin 之和
     * @param distW        转向距离文字自然宽度
     * @param roadW        路名自然宽度（已按上限截过）
     * @param etaW         ETA 区自然宽度（arrive / remain 两者较宽者）
     * @param speedW       车速 chip 自然宽度（0 = 不显示）
     */
    public static Widths allocate(int contentWidth, int iconW, int marginsW,
                                  int distW, int roadW, int etaW, int speedW) {
        int budget = Math.max(0, contentWidth - iconW - marginsW);
        // 1) 距离优先：先占满自己的自然宽度；车速只在距离之外还有空间时保留
        int dist = Math.max(0, distW);
        int speed = Math.min(Math.max(0, speedW), Math.max(0, budget - dist));
        // 2) ETA：能给自然宽度就给，不够就压缩这一区
        int etaRoom = Math.max(0, budget - dist - speed);
        int eta = Math.min(Math.max(0, etaW), etaRoom);
        // 3) 路名：最低优先级，用剩余空间扩展（竖排组宽度不低于距离宽度）
        int extraRoom = Math.max(0, etaRoom - eta);
        int roadExtra = Math.min(Math.max(0, roadW - dist), extraRoom);
        int gtext = dist + roadExtra;
        return new Widths(gtext, eta, speed, dist);
    }

    private NaviGuideLayout() {}
}

package com.janeluo.launcher.data;

/**
 * 车辆设置状态（2026-11-17）：方向盘力度 / 驾驶模式 / 座椅记忆。
 *
 * 数据源与原车车辆设置同源（AptivCarSettingFunction）：
 *  - 方向盘力度：function 58，0=舒适 1=运动 2=轻便；
 *  - 驾驶模式：function 57，0=标准 1=运动 6=经济（H6 燃油车三档）；
 *  - 座椅记忆：function 155（1/2/3=保存，4/5/6=切换），156=保存结果。
 *
 * pending 只表示「已下发、等待回读」，UI 必须按 0.6 置灰；
 * 超时/失败由 Bridge 清空并 toast，不用写入值假装成功。
 */
public class VehicleSettingState {
    public boolean available;          // Aptiv setting function 通路可用

    // 方向盘力度
    public boolean epsValid;
    public int epsMode = -1;           // 0/1/2，-1=未知

    // 座椅记忆
    public boolean chairSupported;
    public int chairActiveSlot;        // 本次会话最近一次保存/切换的位置 1..3，0=无
    public int chairResult;            // function 156 原始结果
    public boolean chairResultValid;
    public long chairResultAt;

    // 写入中（单槽，与原车一致；不同控件同时点击时后一次覆盖前一次）
    public String pending = "";
    public long pendingSinceMs;
    public int pendingTarget = -1;

    public void reset() {
        available = false;
        epsValid = false;
        epsMode = -1;
        chairSupported = false;
        chairActiveSlot = 0;
        chairResult = 0;
        chairResultValid = false;
        chairResultAt = 0;
        pending = "";
        pendingSinceMs = 0;
        pendingTarget = -1;
    }

    public boolean isPending(String key) {
        return key != null && key.equals(pending);
    }

    /** 方向盘力度文案（原车 vc_eps_sub_* 同序：轻便/舒适/运动）。 */
    public static String epsLabel(int mode) {
        switch (mode) {
            case 2: return "轻便";
            case 0: return "舒适";
            case 1: return "运动";
            default: return "—";
        }
    }

    /** 驾驶模式文案沿用 OffroadState，避免两套映射漂移。 */
    public static String driveModeLabel(int mode) {
        return OffroadState.driveModeLabel(mode);
    }
}

package com.janeluo.launcher.data;

/**
 * 越野状态模型（2026-11-10 重构）。
 *
 * 数据源：
 * - 姿态/方位：高德广播（KEY_TYPE 10065/10066，EXTRA_LOCATION_INFO），Settings.System 兜底；
 * - 海拔/气压/驾驶模式：AptivCarSettingFunction 轮询；
 * - 扭矩：4WD 轴扭矩（function 193/194）优先；不可用时发动机净扭矩（EMS_NET_ENGINE_TRQ），
 *   最后是估算扭矩（BCM_ESTIMATED_TORQUE）；
 * - 差速锁相关指标实车全部 NOT_EXIST，已从模型中移除。
 *
 * valid=false 表示该车不支持或当前不可用，UI 显示「—」而非 0。
 */
public class OffroadState {
    public static final int TORQUE_NONE = 0;
    public static final int TORQUE_ENGINE = 1;     // 发动机净扭矩 Nm
    public static final int TORQUE_ESTIMATED = 2;  // 整车估算扭矩 %
    public static final int TORQUE_AXLE = 3;       // 前/后轴扭矩 %

    public boolean hasData;
    public boolean available;          // Aptiv function 通路可用

    // 姿态（度）
    public boolean slopeValid, rollValid;
    public float slope, roll;

    // 方位角（度，0=北）
    public boolean bearingValid;
    public float bearing;

    // 海拔（m）/ 气压（hPa）
    public boolean altitudeValid;
    public int altitude;
    public boolean baroValid;
    public int baroHpa;

    // 驾驶模式
    public boolean drivingModeValid;
    public int drivingMode;
    public int drivingModeOption;      // 262：该车型可选模式数（探车 = 8）

    // 发动机扭矩 / 转速（VHAL float 属性，运行时探测）
    public boolean engineTorqueValid;
    public float engineTorqueNm;
    public boolean estimatedTorqueValid;
    public float estimatedTorquePct;
    public boolean engineRpmValid;
    public int engineRpm;

    // 轴扭矩（0-100%，仅 4WD 车型的 function 193/194 可用）
    public boolean frontAxleTorqueValid, rearAxleTorqueValid;
    public int frontAxleTorque, rearAxleTorque;

    // 统一后的扭矩展示值（Bridge 计算；UI 只读）
    public boolean torqueValid;
    public int torqueSource = TORQUE_NONE;
    public String torqueUnit = "Nm";
    public float torqueValue;
    public float torqueFraction;       // 0..1，用于进度条

    public void reset() {
        hasData = false; available = false;
        slopeValid = false; rollValid = false; slope = 0; roll = 0;
        bearingValid = false; bearing = 0;
        altitudeValid = false; altitude = 0;
        baroValid = false; baroHpa = 0;
        drivingModeValid = false; drivingMode = 0; drivingModeOption = 0;
        engineTorqueValid = false; engineTorqueNm = 0;
        estimatedTorqueValid = false; estimatedTorquePct = 0;
        engineRpmValid = false; engineRpm = 0;
        frontAxleTorqueValid = false; rearAxleTorqueValid = false;
        frontAxleTorque = 0; rearAxleTorque = 0;
        torqueValid = false; torqueSource = TORQUE_NONE;
        torqueUnit = "Nm"; torqueValue = 0; torqueFraction = 0;
    }

    /** 驾驶模式枚举 → 中文名（AptivCarSettingFunction.DRIVING_MODE_*） */
    public static String driveModeLabel(int mode) {
        switch (mode) {
            case 0: return "标准";
            case 1: return "运动";
            case 2: return "雪地";
            case 3: return "泥地";
            case 4: return "沙地";
            case 5: return "4L";
            case 6: return "经济";
            case 7: return "未知";
            case 9: return "运动+";
            case 10: return "越野";
            case 11: return "标准 2H";
            case 12: return "专家";
            case 13: return "标准 4H";
            case 14: return "故障";
            case 15: return "无效";
            case 16: return "雪地 4H";
            case 17: return "标准 4L";
            case 18: return "岩石 4L";
            case 19: return "坑洼 4L";
            case 20: return "泥沙 4L";
            case 21: return "山地 4L";
            case 23: return "赛道";
            case 24: return "草地/碎石";
            case 25: return "崎岖";
            case 32: return "雪地 TOD";
            case 33: return "自动";
            default: return "模式 " + mode;
        }
    }

    /** 扭矩来源说明（详情页数据源角标） */
    public static String torqueSourceLabel(OffroadState s) {
        switch (s.torqueSource) {
            case TORQUE_ENGINE: return "发动机";
            case TORQUE_ESTIMATED: return "估算";
            case TORQUE_AXLE: return "轴扭矩";
            default: return "—";
        }
    }
}

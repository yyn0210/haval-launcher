package com.janeluo.launcher.data;

/**
 * 事件码常量（沿用原包 EventConstant/EventConstantV3 协议，api-inventory 附录 A）。
 * 值与原包一致，不得改动语义。
 */
public final class EventConstant {
    // ---- 媒体卡内部事件 ----
    public static final int MEDIA_CARD_KEY_CHANGE_INFO = 520;
    public static final int MEDIA_CARD_CHANGE_STATE = 521;
    public static final int MEDIA_CARD_CHANGE_PROGRESS = 522;
    public static final int LAUNCHER_SCROLL = 523;

    // ---- 媒体数据（CenterManager type=1）----
    public static final int MEDIA_INFO = 20;          // onMediaChange(MediaBean)
    public static final int MEDIA_STATE = 21;         // onPlayStateChange
    public static final int MEDIA_MODE = 22;
    public static final int MEDIA_PROGRESS = 23;      // onProgressChange
    public static final int MEDIA_SOURCE_LIST = 26;   // onMediaSourceListCallback
    public static final int MEDIA_LRC = 28;           // onMediaLrcChange

    // ---- 导航（type=2）----
    public static final int NAVI_KEY_SCREEN = 66;
    public static final int NAVI_CHANGE_STATE = 70;
    public static final int NAVI_CHANGE_INFO = 72;    // TBTHmiData
    public static final int NAVI_ALTITUDE = 76;
    public static final int NAVI_CAMERA = 77;
    public static final int NAVI_TYPE = 78;
    public static final int NAVI_FORM_STATE = 80;
    public static final int NAVI_LIGHT_STATE = 81;
    public static final int NAVI_HOME_ADDRESS = 718;
    public static final int NAVI_COMPANY_ADDRESS = 719;
    public static final int VEHICLE_NAVI = 2022;

    // ---- 天气（type=3）----
    public static final int WEATHER_INFO = 2016;
    public static final int WEATHER_HOUR = 2017;
    public static final int WEATHER_RECENT = 2018;

    // ---- 连接态（type=6）----
    public static final int SETTING_BT_STATE = 310;
    public static final int SETTING_WLAN_STATE = 311;
    public static final int SETTING_HOTSPOT_STATE = 312;
    public static final int SETTING_USB_STATE = 313;
    public static final int SETTING_CHANGE_STATE = 2030;

    // ---- 车辆（type=4）----
    public static final int VEHICLE_CAR_SPEED = 2014;
    public static final int VEHICLE_CAR_STATE = 2013;
    public static final int VEHICLE_HVAC = 2011;
    public static final int VEHICLE_POWER_STATE = 2038;
    public static final int EVENT_OFFROAD_STATE = 2050;     // 越野数据（姿态/海拔/模式/扭矩）
    public static final int EVENT_VEHICLE_SETTING = 2051;   // 车辆设置（方向盘力度/驾驶模式/座椅记忆）

    // ---- 语音助手 ----
    public static final int VOICE_STATE = 2060;            // data=VoiceState 快照
    public static final int VOICE_LEVEL = 2061;            // data=Float 0..1（聆听振幅，高频）
    public static final int VOICE_VISIBLE = 2062;          // data=Boolean 显示/隐藏浮层
    /** 动效档位/自动降级设置变化：浮层重读配置，无需重启进程。 */
    public static final int VOICE_MOTION = 2063;

    // ---- 系统杂项 ----
    public static final int EVENT_WALLPAPER = 420;
    public static final int EVENT_THEME_CHANGE = 410;      // 深浅色 token 切换
    public static final int EVENT_TIRE_UNIT = 411;         // 胎压显示单位切换（kPa/bar/psi）
    public static final int EVENT_FLOAT_BALL_SETTINGS = 412; // 悬浮球开关/样式/位置变更（h6-floating-ball）
    public static final int EVENT_HOME_FOREGROUND = 413;     // 本桌面前后台：data=Boolean true=前台
    public static final int EVENT_DOCK_PULLUP_SETTINGS = 414; // 上滑呼出开关/时长变更（h6-dock-pullup）
    public static final int EVENT_ACCOUNT = 600;
    public static final int EVENT_TOAST = 601;             // data 层请求 UI 弹应用内 Toast（String）
    public static final int BIND_DATA_COMPLETE = 666666;   // 桥接绑定完成

    // ---- V3 空调（EventConstantV3，type=5 转发）----
    public static final int V3_HVAC_POWER = 10053;              // A/C 总开关
    public static final int V3_HVAC_FAN_SPEED = 10056;          // 风量 1-7
    public static final int V3_HVAC_FRONT_DEFROST = 10059;      // 前除霜
    public static final int V3_HVAC_REAR_DEFROST = 10060;       // 后除霜
    public static final int V3_HVAC_CYCLE = 10061;              // 内外循环
    public static final int V3_HVAC_AQS = 10062;                // AQS
    public static final int V3_HVAC_DRIVER_TEMP = 10063;        // 主驾温度（0.5 步进）
    public static final int V3_HVAC_PASS_TEMP = 10064;          // 副驾温度
    public static final int V3_HVAC_SEAT_HEAT = 10065;          // 座椅加热
    public static final int V3_HVAC_SEAT_VENT = 10066;          // 座椅通风
    public static final int V3_HVAC_SYNC = 10055;               // 双区同步

    private EventConstant() {}
}

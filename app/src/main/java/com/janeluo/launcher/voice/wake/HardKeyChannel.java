package com.janeluo.launcher.voice.wake;

import com.janeluo.launcher.voice.VoiceConfig;

/**
 * 六条唤醒通道的定义与开关（A4：每条可单独启停，实车确认后收敛）。
 *
 * 序号与设置页顺序一致，配置键为 {@code ch_<index>}；默认全开——
 * 通道之间是"或"关系，任何一条命中即唤醒，因此多开不会误触发，
 * 但单条通道在特定车型上可能不存在，实车确认后可关掉减少日志噪音。
 */
public final class HardKeyChannel {
    /** ① Dock 广播：com.gwm.voice.action.DOCK_CLICK / systemui DOCK_CLICK */
    public static final int DOCK_BROADCAST = 1;
    /** ② KeyEvent：KEYCODE_VOICE_ASSIST / HEADSETHOOK / MEDIA_PLAY_PAUSE */
    public static final int KEY_EVENT = 2;
    /** ③ adapter 键值：sys.other.keyevent_notify */
    public static final int ADAPTER_KEY = 3;
    /** ④ CarInput 方向盘键服务（com.aptiv.input.CarCustomerKeyService；旧车型回退 IHardKeyService 探测） */
    public static final int CAR_INPUT_KEY = 4;
    /** ⑤ 原车唤醒广播：com.iflytek.autofly.WAKEUP_PROPERTY */
    public static final int STOCK_WAKE_BROADCAST = 5;
    /** ⑥ MVW 唤醒适配器：com.iflytek.auto.speechclient.sdk.ivw.MvwAdapterService */
    public static final int MVW_ADAPTER = 6;

    public static final int COUNT = 6;

    private static final String[] NAMES = {
            "Dock 广播", "按键事件", "adapter 键值", "方向盘键服务", "原车唤醒广播", "MVW 唤醒适配器"
    };
    private static final String[] DETAILS = {
            "com.gwm.voice.action.DOCK_CLICK / systemui DOCK_CLICK",
            "KEYCODE_VOICE_ASSIST / HEADSETHOOK / MEDIA_PLAY_PAUSE",
            "adapter sys.other.keyevent_notify",
            "CarCustomerKeyService(aptiv.core) / IHardKeyService 探测",
            "com.iflytek.autofly.WAKEUP_PROPERTY / SSM VR 源状态",
            "MvwAdapterService.registerMvwSession"
    };

    public static String name(int index) {
        return index >= 1 && index <= COUNT ? NAMES[index - 1] : "未知通道";
    }

    public static String detail(int index) {
        return index >= 1 && index <= COUNT ? DETAILS[index - 1] : "";
    }

    public static boolean enabled(VoiceConfig cfg, int index) {
        return cfg != null && cfg.channel(index);
    }

    private HardKeyChannel() {}
}

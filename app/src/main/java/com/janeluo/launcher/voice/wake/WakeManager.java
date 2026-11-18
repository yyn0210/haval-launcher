package com.janeluo.launcher.voice.wake;

import android.os.SystemClock;

import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 唤醒事件聚合器：所有通道（屏幕、Dock 广播、方向盘键、adapter、原车唤醒）都收敛到这里，
 * 统一去重（500ms 窗口内重复事件只产生一次会话）并记录来源与原始信息。
 *
 * 去重是全局的而不是按通道的：方向盘按键常常同时触发 KeyEvent 与 adapter 事件，
 * 按通道去重会连开两个会话。
 */
public final class WakeManager {
    /** 屏幕 / Dock 语音入口 */
    public static final int SOURCE_SCREEN = 1;
    /** com.gwm.voice.action.DOCK_CLICK / com.android.systemui...DOCK_CLICK */
    public static final int SOURCE_DOCK_CLICK = 2;
    /** KeyEvent（KEYCODE_VOICE_ASSIST / HEADSETHOOK / MEDIA_PLAY_PAUSE） */
    public static final int SOURCE_KEY = 3;
    /** adapter 键值通道 sys.other.keyevent_notify */
    public static final int SOURCE_ADAPTER = 4;
    /** com.aptiv.input.CarCustomerKeyService（CarInput 方向盘键） */
    public static final int SOURCE_HARDKEY_SERVICE = 5;
    /** 原车讯飞唤醒引擎事件（WAKEUP_PROPERTY / MVW 适配器） */
    public static final int SOURCE_STOCK_WAKE = 6;
    /** 调试广播 / 设置页自检 */
    public static final int SOURCE_DEBUG = 7;

    public interface Listener {
        void onWake(int source, String detail);
    }

    private static final WakeManager INSTANCE = new WakeManager();
    public static WakeManager get() { return INSTANCE; }

    /** 500ms 去重窗口（A3）。 */
    private static final long DEDUPE_MS = 500L;

    private Listener listener;
    private long lastWakeAt;
    private int lastSource;
    private volatile String channelState = "未探测";

    private WakeManager() {}

    public void setListener(Listener l) { listener = l; }

    /**
     * 某通道命中。返回 true 表示已产生一次唤醒（未被去重）。
     * detail 会原样进入诊断日志：通道名 / 原始码值 / extras 摘要。
     */
    public synchronized boolean wake(int source, String detail) {
        long now = SystemClock.elapsedRealtime();
        boolean duplicate = now - lastWakeAt < DEDUPE_MS;
        VoiceProbe.channel(name(source), detail, duplicate ? "（去重窗口内，忽略）" : "");
        if (duplicate) return false;
        lastWakeAt = now;
        lastSource = source;
        VoiceProbe.markSessionStart();
        Listener l = listener;
        if (l != null) l.onWake(source, detail);
        return true;
    }

    public int lastSource() { return lastSource; }

    public static String name(int source) {
        switch (source) {
            case SOURCE_SCREEN: return "屏幕入口";
            case SOURCE_DOCK_CLICK: return "DOCK_CLICK";
            case SOURCE_KEY: return "KeyEvent";
            case SOURCE_ADAPTER: return "adapter";
            case SOURCE_HARDKEY_SERVICE: return "CarInputKey";
            case SOURCE_STOCK_WAKE: return "原车唤醒";
            case SOURCE_DEBUG: return "调试";
            default: return "未知(" + source + ")";
        }
    }

    /** 供设置页/诊断展示的通道可用性摘要（由 HardKeyProbe 更新）。 */
    public void setChannelState(String state) { channelState = state; }

    public String channelSummary() { return channelState; }
}

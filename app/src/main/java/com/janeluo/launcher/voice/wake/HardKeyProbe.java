package com.janeluo.launcher.voice.wake;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;

import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 方向盘硬键探测（A4/A11）：把六条通道都挂起来，任一命中即交给 {@link WakeManager}。
 *
 * 本类负责 ③adapter 键值、④CarInput 方向盘键（含旧车型 IHardKeyService 探测）；
 * ①Dock 广播由 {@code DockReceiver} 转发、②KeyEvent 由 {@code HomeActivity} 转发、
 * ⑤⑥原车唤醒由 {@link StockWakeBridge} 负责，全部在启动时登记到同一份通道状态里。
 *
 * 单通道失败只记录，不影响其他通道（每条通道独立 try/catch）。
 */
public final class HardKeyProbe {
    public static final String K_ADAPTER_KEY = "sys.other.keyevent_notify";

    private final Context ctx;
    private final VoiceConfig cfg;
    private CarInputKeyChannel carInput;
    private boolean adapterRegistered;
    private final StringBuilder state = new StringBuilder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Object oldHardKeyBinder;
    private boolean oldHardKeyBound;

    public HardKeyProbe(Context c, VoiceConfig config) {
        ctx = c.getApplicationContext();
        cfg = config;
    }

    public void start() {
        startAdapterChannel();
        startCarInputChannel();
        probeLegacyHardKeyService();
        publishState();
    }

    public void stop() {
        try {
            if (adapterRegistered) {
                GwmAdapterClient.getInstance().unregisterDataChangeListener(adapterListener);
                adapterRegistered = false;
            }
        } catch (Throwable t) {
            VoiceProbe.log("通道③ adapter", "注销失败: " + t);
        }
        try {
            if (oldHardKeyBound) ctx.unbindService(oldHardKeyConn);
        } catch (Throwable ignored) {}
        oldHardKeyBound = false;
        if (carInput != null) carInput.setSuppress(false);
    }

    /** 抑制原车语音开关变化：④ 的键归属 + ⑤⑥ 唤醒后关闭原车 UI（见 SuppressHelper）。 */
    public void applySuppress(boolean on) {
        pendingSuppress = on;
        if (carInput != null) carInput.setSuppress(on);
        VoiceProbe.log("抑制", on ? "已开启（VR 键归属本进程 + 关闭原车语音界面）" : "已关闭（还原原车）");
    }

    /** CarInput 连接后补应用抑制状态（开机时已开启的场景）。 */
    private volatile boolean pendingSuppress;

    /** ② KeyEvent 判定：方向盘语音键/耳机键/播放键都当作唤醒。 */
    public static boolean isWakeKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_VOICE_ASSIST
                || keyCode == KeyEvent.KEYCODE_HEADSETHOOK
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
    }

    public static String keyName(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_VOICE_ASSIST: return "VOICE_ASSIST";
            case KeyEvent.KEYCODE_HEADSETHOOK: return "HEADSETHOOK";
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return "MEDIA_PLAY_PAUSE";
            default: return String.valueOf(keyCode);
        }
    }

    // ---------------- ③ adapter 键值通道 ----------------
    private final GwmAdapterClient.DataChangeListener adapterListener =
            new GwmAdapterClient.DataChangeListener() {
                @Override public void onChanged(String key, String value) {
                    if (!K_ADAPTER_KEY.equals(key)) return;
                    if (!HardKeyChannel.enabled(cfg, HardKeyChannel.ADAPTER_KEY)) return;
                    VoiceProbe.channel("通道③ adapter", key + "=" + value, "");
                    WakeManager.get().wake(WakeManager.SOURCE_ADAPTER, key + "=" + value);
                }

                @Override public void onChanged(String key, String value, android.os.Bundle b) {
                    onChanged(key, value);
                }
            };

    private void startAdapterChannel() {
        if (!HardKeyChannel.enabled(cfg, HardKeyChannel.ADAPTER_KEY)) {
            return;
        }
        try {
            adapterRegistered = GwmAdapterClient.getInstance()
                    .registerDataChangeListener(new String[]{K_ADAPTER_KEY}, adapterListener);
            VoiceProbe.log("通道③ adapter", "订阅 " + K_ADAPTER_KEY + " -> " + adapterRegistered);
        } catch (Throwable t) {
            adapterRegistered = false;
            VoiceProbe.log("通道③ adapter", "订阅失败: " + t);
        }
    }

    // ---------------- ④ CarInput / 旧 IHardKeyService ----------------
    private void startCarInputChannel() {
        if (!HardKeyChannel.enabled(cfg, HardKeyChannel.CAR_INPUT_KEY)) return;
        try {
            carInput = new CarInputKeyChannel((keyCode, kind) -> {
                if (!HardKeyChannel.enabled(cfg, HardKeyChannel.CAR_INPUT_KEY)) return;
                WakeManager.get().wake(WakeManager.SOURCE_HARDKEY_SERVICE,
                        "carInput keyCode=" + keyCode + " " + kind);
            });
            carInput.start(ctx);
            carInput.setSuppress(cfg.suppressStock());
        } catch (Throwable t) {
            carInput = null;
            VoiceProbe.log("通道④ CarInput", "初始化失败: " + t);
        }
    }

    /** 旧车型兜底：com.gwm.app.hardkey.IHardKeyService 仅做绑定探测，不注册回调。 */
    private void probeLegacyHardKeyService() {
        if (!HardKeyChannel.enabled(cfg, HardKeyChannel.CAR_INPUT_KEY)) return;
        try {
            Intent i = new Intent("com.gwm.app.hardkey.IHardKeyService");
            i.setComponent(new ComponentName("com.gwm.app.hardkey",
                    "com.gwm.app.hardkey.IHardKeyService"));
            oldHardKeyBound = ctx.bindService(i, oldHardKeyConn, Context.BIND_AUTO_CREATE);
            VoiceProbe.log("通道④ IHardKeyService", "bindService -> " + oldHardKeyBound);
            if (!oldHardKeyBound) {
                main.postDelayed(() -> VoiceProbe.log("通道④ IHardKeyService",
                        "绑定失败（服务不存在或权限不足），不影响其他通道"), 300L);
            }
        } catch (Throwable t) {
            oldHardKeyBound = false;
            VoiceProbe.log("通道④ IHardKeyService", "探测异常: " + t);
        }
    }

    private final ServiceConnection oldHardKeyConn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            oldHardKeyBinder = service;
            VoiceProbe.log("通道④ IHardKeyService", "已连接 " + name.flattenToShortString()
                    + "（仅探测，不使用其私有事务）");
            publishState();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            oldHardKeyBinder = null;
            VoiceProbe.log("通道④ IHardKeyService", "断开");
        }
    };

    // ---------------- 状态摘要 ----------------
    private volatile String stockFlags = "";

    /** StockWakeBridge 启动/重连后回填真实状态（避免 /voice.txt 里硬编码 on）。 */
    public void setStockFlags(String flags) {
        stockFlags = flags == null ? "" : flags;
        publishState();
    }

    public void onStockWakeChannel(boolean ok, String detail) {
        VoiceProbe.log("通道⑤ 原车唤醒", (ok ? "可用 " : "不可用 ") + detail);
        publishState();
    }

    private String flagOf(int index) {
        String f = stockFlags;
        if (f.isEmpty()) return "?";
        String[] parts = f.split("/");
        return index < parts.length ? parts[index] : "?";
    }

    private void publishState() {
        state.setLength(0);
        state.append("①Dock=").append(HardKeyChannel.enabled(cfg, HardKeyChannel.DOCK_BROADCAST) ? "on" : "off")
                .append(" ②Key=").append(HardKeyChannel.enabled(cfg, HardKeyChannel.KEY_EVENT) ? "on" : "off")
                .append(" ③adapter=").append(adapterRegistered ? "ok" : "no")
                .append(" ④CarInput=").append(carInput == null ? "no"
                        : carInput.linkageFailed() ? "linkage-fail" : carInput.registered() ? "ok" : "binding")
                .append(" ⑤wakeBc=").append(flagOf(0))
                .append(" ⑥mvw=").append(flagOf(1));
        WakeManager.get().setChannelState(state.toString());
    }
}

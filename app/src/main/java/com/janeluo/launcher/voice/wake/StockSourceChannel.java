package com.janeluo.launcher.voice.wake;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.sds.PlatformClient;

import aptiv.car.AptivCar;
import aptiv.car.sourcemanager.AptivSourceManager;
import aptiv.car.sourcemanager.Source;

/**
 * 通道⑤ 原车唤醒的实车补充：Aptiv SSM 的 VR 源状态。
 *
 * 实车（GWM-V3）上原车讯飞 IVW 唤醒后走 SSM {@code requestPlay(sourceType=VR)}，
 * 系统依次回调 {@code status=enabled(front=foreground)} 与 {@code connected}；
 * {@code WAKEUP_PROPERTY} 广播与 MVW 适配器回调在这条路径上不产生事件，
 * 因此以 SSM 的 VR 源状态作为「原车已唤醒」的稳定信号（按键同样会触发，500ms 去重）。
 */
public final class StockSourceChannel {
    private static final String TAG = "通道⑤ 原车唤醒";
    private static final String TYPE_VR = "VR";
    private static final String STATUS_ENABLED = "enabled";

    private final Context ctx;
    private final VoiceConfig cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean started;
    private boolean registered;
    private AptivCar car;
    private AptivSourceManager manager;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            VoiceProbe.log(TAG, "SSM 服务已连接 " + (name == null ? "?" : name.flattenToShortString()));
            register(0);
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            registered = false;
            VoiceProbe.log(TAG, "SSM 服务断开");
            if (started) main.postDelayed(() -> { if (started) connect(); }, 3000L);
        }
    };

    private final AptivSourceManager.AptivSourceEventCallback callback =
            new AptivSourceManager.AptivSourceEventCallback() {
                @Override public void onSourceChanged(Source s) {
                    if (s == null) return;
                    String type = s.getSourceType();
                    String status = s.getSourceStatus();
                    String front = s.getSourceFront();
                    if (!TYPE_VR.equals(type)) return;
                    if (STATUS_ENABLED.equals(status)) {
                        VoiceProbe.channel(TAG, "SSM VR", "status=" + status + " front=" + front);
                        // 抑制开启时先抢 UI 焦点，尽量赶在原车 SpeechHMI 画浮层之前（实车差 ~60ms）
                        if (cfg.suppressStock()) {
                            PlatformClient.get().requestFocus();
                            VoiceProbe.log(TAG, "抑制开启，SSM 唤醒前抢占 UI 焦点");
                        }
                        WakeManager.get().wake(WakeManager.SOURCE_STOCK_WAKE,
                                "SSM VR enabled front=" + front);
                    } else {
                        VoiceProbe.log(TAG, "SSM VR status=" + status + " front=" + front);
                    }
                }
            };

    public StockSourceChannel(Context c, VoiceConfig config) {
        ctx = c.getApplicationContext();
        cfg = config;
    }

    public void start() {
        if (!HardKeyChannel.enabled(cfg, HardKeyChannel.STOCK_WAKE_BROADCAST)) return;
        started = true;
        connect();
    }

    private void connect() {
        try {
            car = AptivCar.createAptivCar(ctx, conn, main);
            car.connect();
            VoiceProbe.log(TAG, "SSM connect() 已发起");
        } catch (Throwable t) {
            VoiceProbe.log(TAG, "SSM 不可用: " + t);
        }
    }

    private void register(int attempt) {
        try {
            if (car == null) return;
            Object o = car.getAptivCarManager(AptivCar.SOURCE_MANAGER_SERVICE);
            if (!(o instanceof AptivSourceManager)) {
                VoiceProbe.log(TAG, "SSM source manager 不可用: " + o);
                return;
            }
            manager = (AptivSourceManager) o;
            manager.registerListener(TYPE_VR, callback);
            registered = true;
            VoiceProbe.log(TAG, "SSM VR 监听已注册");
        } catch (Throwable t) {
            if (started && attempt < 6) {
                main.postDelayed(() -> register(attempt + 1), 500L);
            } else {
                registered = false;
                VoiceProbe.log(TAG, "SSM VR 注册失败: " + t);
            }
        }
    }

    public void stop() {
        started = false;
        try { if (manager != null) manager.unregisterListener(TYPE_VR, callback); } catch (Throwable ignored) {}
        try { if (car != null) car.disconnect(); } catch (Throwable ignored) {}
        manager = null;
        car = null;
        registered = false;
    }

    /** 诊断汇总用：enabled 通道⑤ 是否已注册 SSM 监听。 */
    public String channelFlags() { return registered ? "ok" : "no"; }
}

package com.janeluo.launcher.voice.wake;

import android.content.Context;

import com.aptiv.input.AptivInputInterface;
import com.aptiv.input.AptivInputManager;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 方向盘键通道（通道④）：绑定 com.aptiv.input.CarCustomerKeyService，注册 CarInput 按键回调。
 *
 * 这条通道来自 aptiv.core（实车系统库）：
 *  - AptivInputInterface.connect() → bindServiceAsUser(com.aptiv.input/.CarCustomerKeyService,
 *    额外参数 input_type=aptiv_binder)；
 *  - 连接后 AptivInputManager.registerKeyPressCallback(cb, source)；
 *  - source=SOURCE_NATIVE_VR(16) 即原车语音键，SOURCE_TENCENT(22) 为腾讯语音键；
 *  - setActive(true, source) 才会把该来源的键"抢"给自己（抑制原车语音时才调用）。
 *
 * 类加载隔离：模拟器等无 aptiv.core 环境下 com.aptiv.* 不可解析，
 * 本类由 HardKeyProbe 在 try/catch(Throwable) 内实例化，链接失败只记录不崩溃。
 */
final class CarInputKeyChannel {
    interface Sink {
        void onCarInputKey(int keyCode, String pressKind);
    }

    private final Sink sink;
    private Object iface;          // AptivInputInterface
    private Object manager;        // AptivInputManager
    private boolean connected;
    private boolean registered;
    private boolean linkageFailed;
    /** 连接前收到的抑制请求（开机即开启抑制的场景）。 */
    private boolean wantSuppress;
    private String lastError = "";
    private final int[] sources = {AptivInputManager.SOURCE_NATIVE_VR, AptivInputManager.SOURCE_TENCENT};

    CarInputKeyChannel(Sink sink) { this.sink = sink; }

    boolean connected() { return connected; }

    boolean linkageFailed() { return linkageFailed; }

    String lastError() { return lastError; }

    void start(Context ctx) {
        try {
            AptivInputInterface i = new AptivInputInterface(ctx.getApplicationContext(),
                    new AptivInputInterface.ConnectionCallback() {
                        @Override public void onConncted() {
                            connected = true;
                            VoiceProbe.log("通道④ CarInput", "服务已连接");
                            register();
                        }

                        @Override public void onDisconnect() {
                            connected = false;
                            registered = false;
                            VoiceProbe.log("通道④ CarInput", "服务断开");
                        }
                    });
            iface = i;
            i.connect();
            VoiceProbe.log("通道④ CarInput", "connect() 已发起");
        } catch (Throwable t) {
            linkageFailed = true;
            lastError = String.valueOf(t);
            VoiceProbe.log("通道④ CarInput", "不可用（aptiv.core 缺失或接口不匹配）: " + t);
        }
    }

    private void register() {
        try {
            if (!(iface instanceof AptivInputInterface)) return;
            AptivInputManager m = ((AptivInputInterface) iface).getManager();
            if (m == null) {
                VoiceProbe.log("通道④ CarInput", "manager 为空，等待连接回调");
                return;
            }
            manager = m;
            for (int source : sources) {
                m.registerKeyPressCallback(new AptivInputManager.AptivKeyPressCallback() {
                    @Override public boolean onShortPress(int keyCode) {
                        dispatch(keyCode, "short");
                        return false; // false = 不吞掉，原车仍可收到（抑制开关另有 setActive）
                    }

                    @Override public boolean onLongPress(int keyCode) {
                        dispatch(keyCode, "long");
                        return false;
                    }

                    @Override public boolean onShortPressEvent(int keyCode, int action, long downMs, long upMs) {
                        dispatch(keyCode, "shortEvent(action=" + action + ",dur=" + (upMs - downMs) + "ms)");
                        return false;
                    }

                    @Override public boolean onLongPressEvent(int keyCode, int action, long downMs, long upMs) {
                        return false;
                    }
                }, source);
            }
            registered = true;
            VoiceProbe.log("通道④ CarInput", "已注册 keyPress 回调, sources=" + sources.length);
            // 连接前用户已开启抑制：这里补上，避免开机漏应用
            if (wantSuppress) {
                VoiceProbe.log("通道④ CarInput", "补应用抑制状态");
                setSuppress(true);
            }
        } catch (Throwable t) {
            lastError = String.valueOf(t);
            VoiceProbe.log("通道④ CarInput", "注册回调失败: " + t);
        }
    }

    /** 抑制原车语音：把 VR 键的归属切到本进程 / 还回原车。 */
    void setSuppress(boolean on) {
        wantSuppress = on;
        try {
            if (!(manager instanceof AptivInputManager)) {
                VoiceProbe.log("通道④ CarInput", "setActive 暂存，待连接后应用: " + on);
                return;
            }
            ((AptivInputManager) manager).setActive(on, AptivInputManager.SOURCE_NATIVE_VR);
            VoiceProbe.log("通道④ CarInput", "setActive(" + on + ", NATIVE_VR)");
        } catch (Throwable t) {
            VoiceProbe.log("通道④ CarInput", "setActive 失败: " + t);
        }
    }

    boolean registered() { return registered; }

    private void dispatch(int keyCode, String kind) {
        VoiceProbe.channel("通道④ CarInput", "keyCode=" + keyCode, kind);
        Sink s = sink;
        if (s != null) s.onCarInputKey(keyCode, kind);
    }
}

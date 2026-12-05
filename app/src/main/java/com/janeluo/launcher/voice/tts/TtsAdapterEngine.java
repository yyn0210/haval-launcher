package com.janeluo.launcher.voice.tts;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.media.AudioAttributes;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 原车讯飞 TTS（首选）——直接绑定 SpeechHMI 的 TtsAdapterService。
 *
 * 实现依据（2026-11-19 逆向「M键工具箱」解壳后的 dex 确认，与其 TtsServiceAgent 完全一致）：
 *   - 组件：com.iflytek.cutefly.speechclient.hmi /
 *           com.iflytek.auto.speechclient.sdk.tts.TtsAdapterService（exported，无 action）
 *   - 接口：com.iflytek.adapter.ttsservice.ITtsAidlService
 *       事务 1 = init(listener, AudioAttributes) -> int（非 0 成功）
 *       事务 4 = startSpeak(listener, text)    -> int（0 成功，errorCode）
 *       事务 7 = stop(listener)                -> int
 *   - 回调：com.iflytek.adapter.ttsservice.ITtsAgentAidlListener（无方法声明，按 code 分发）
 *       1 = onPlayBegin  2 = onPlayCompleted  3 = onPlayInterrupted
 *       4 = onProgress(int,int)  5 = 取 long  6 = onTtsInited(int)
 *
 * 系统 TTS 框架在这台车机上找不到引擎（SpeechHMI 没有 TTS_SERVICE 过滤器），
 * 所以只能按组件直连；服务是 exported 且无权限校验。
 */
public final class TtsAdapterEngine implements TtsEngine {
    private static final String PKG = "com.iflytek.cutefly.speechclient.hmi";
    private static final String SERVICE = "com.iflytek.auto.speechclient.sdk.tts.TtsAdapterService";
    private static final String DESC_SVC = "com.iflytek.adapter.ttsservice.ITtsAidlService";
    private static final String DESC_LSN = "com.iflytek.adapter.ttsservice.ITtsAgentAidlListener";

    private static final int TX_INIT = 1;
    private static final int TX_START = 4;
    private static final int TX_STOP = 7;

    private static final long SPEAK_TIMEOUT_MS = 25000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tts-adapter");
        t.setDaemon(true);
        return t;
    });

    private IBinder svc;
    private volatile boolean ready;
    private volatile boolean inited;
    private Callback pending;
    private Context app;
    private boolean bound;
    private long speakAt;

    private final Runnable timeout = () -> {
        Callback cb = pending;
        if (cb == null) return;
        pending = null;
        VoiceProbe.log("TTS", "adapter 超时未回调，放弃本句");
        cb.onError("TTS 超时");
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            svc = binder;
            ready = true;
            VoiceProbe.log("TTS", "adapter 已连接 " + name.flattenToShortString());
            io.execute(() -> initSession());
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            svc = null;
            ready = false;
            inited = false;
            VoiceProbe.log("TTS", "adapter 断开 " + name.flattenToShortString());
        }
    };

    /** ITtsAgentAidlListener：服务按 code 回调，转成引擎的完成/失败。 */
    private final Binder listener = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            switch (code) {
                case 1: // onPlayBegin
                    return true;
                case 2: // onPlayCompleted
                    main.post(TtsAdapterEngine.this::completed);
                    return true;
                case 3: // onPlayInterrupted
                    main.post(TtsAdapterEngine.this::completed);
                    return true;
                case 4: // onProgress(int,int)
                    if (data != null) { data.readInt(); data.readInt(); }
                    return true;
                case 6: { // onTtsInited(int state)
                    int state = data != null ? data.readInt() : 0;
                    VoiceProbe.log("TTS", "adapter onTtsInited state=" + state);
                    inited = state != 0;
                    return true;
                }
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }
    };

    @Override public String name() { return "adapter"; }

    @Override public void init(Context c) {
        app = c.getApplicationContext();
        io.execute(() -> {
            try {
                Intent i = new Intent();
                i.setClassName(PKG, SERVICE);
                bound = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
                VoiceProbe.log("TTS", "adapter bindService -> " + bound);
            } catch (Throwable t) {
                VoiceProbe.log("TTS", "adapter 绑定失败: " + t);
            }
        });
    }

    @Override public boolean ready() { return ready; }

    /** 服务连接后先 init 一次；不阻塞等待，startSpeak 前若未完成会再试。 */
    private void initSession() {
        if (svc == null || inited) return;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_SVC);
            data.writeStrongBinder(listener);
            data.writeInt(1);
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            attrs.writeToParcel(data, 0);
            svc.transact(TX_INIT, data, reply, 0);
            reply.readException();
            int ret = reply.readInt();
            VoiceProbe.log("TTS", "adapter init ret=" + ret);
            if (ret != 0) inited = true;
        } catch (Throwable t) {
            VoiceProbe.log("TTS", "adapter init 异常: " + t);
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    @Override public void speak(final String text, final Callback cb) {
        if (!ready || svc == null) {
            cb.onError("TTS 服务未连接");
            return;
        }
        pending = cb;
        speakAt = SystemClock.elapsedRealtime();
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, SPEAK_TIMEOUT_MS);
        io.execute(() -> {
            try {
                if (!inited) initSession();
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESC_SVC);
                    data.writeStrongBinder(listener);
                    data.writeString(text);
                    svc.transact(TX_START, data, reply, 0);
                    reply.readException();
                    int ret = reply.readInt();
                    if (ret != 0) fail("startSpeak errorCode=" + ret);
                    else VoiceProbe.log("TTS", "adapter 播报(" + (SystemClock.elapsedRealtime() - speakAt) + "ms): " + LogPrivacy.textHint("text", text));
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            } catch (Throwable t) {
                fail(String.valueOf(t));
            }
        });
    }

    private void completed() {
        main.removeCallbacks(timeout);
        Callback cb = pending;
        pending = null;
        if (cb != null) cb.onDone();
    }

    private void fail(final String message) {
        main.post(() -> {
            main.removeCallbacks(timeout);
            Callback cb = pending;
            pending = null;
            if (cb != null) cb.onError(message);
        });
    }

    @Override public void stop() {
        main.removeCallbacks(timeout);
        pending = null;
        io.execute(() -> {
            if (svc == null) return;
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESC_SVC);
                data.writeStrongBinder(listener);
                svc.transact(TX_STOP, data, reply, 0);
                reply.readException();
                int ret = reply.readInt();
                if (ret != 0) VoiceProbe.log("TTS", "adapter stop ret=" + ret);
            } catch (Throwable ignored) {
            } finally {
                reply.recycle();
                data.recycle();
            }
        });
    }

    @Override public void release() {
        stop();
        io.execute(() -> {
            if (app != null && bound) {
                try { app.unbindService(conn); } catch (Throwable ignored) {}
                bound = false;
            }
            ready = false;
            inited = false;
            svc = null;
        });
    }
}

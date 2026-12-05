package com.janeluo.launcher.voice.sds;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.media.AudioManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import com.iflytek.platform.aidl.PlatformAidlService;
import com.iflytek.platform.aidl.PlatformCallback;
import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 原车 SDS 语义执行通道（Spec §6 / A6）：bind {@code com.aptiv.sdsservice} 的
 * {@code com.iflytek.platformservice.PlatformService}（exported、无权限），
 * 用 {@link PlatformAidlService#onNLPResult(String)} 执行导航/点歌/车控。
 *
 * 这是原车语音真正的执行层（AptivSds），因此能拿到与原生语音同等的导航与点歌能力，
 * 而不是重新实现腾讯 TAES 路线规划或媒体库搜索。
 *
 * 健壮性：所有 binder 调用在后台线程执行并带看门狗；服务缺失/超时/死亡都返回失败，
 * 由技能层走本地兜底（禁止静默失败）。
 */
public final class PlatformClient {
    private static final String PKG = "com.aptiv.sdsservice";
    private static final String SERVICE = "com.iflytek.platformservice.PlatformService";
    private static final String ACTION = "com.iflytek.platformservice.PlatformService";

    public interface Result {
        void onResult(boolean ok, String message);
    }

    public interface PlayListListener {
        /** type 由平台定义，result 为列表 JSON。 */
        void onPlayList(int type, String result);
    }

    private static final PlatformClient INSTANCE = new PlatformClient();
    public static PlatformClient get() { return INSTANCE; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "voice-sds");
        t.setDaemon(true);
        return t;
    });

    private Context app;
    private volatile PlatformAidlService service;
    private volatile boolean binding;
    private volatile boolean bound;
    private long bindStartedMs;
    private PlayListListener playListListener;
    private String lastError = "";
    private long lastOkMs;

    private PlatformClient() {}

    public void attach(Context c) {
        if (app == null && c != null) app = c.getApplicationContext();
        ensureBound();
    }

    public boolean available() { return service != null; }

    public void setPlayListListener(PlayListListener l) { playListListener = l; }

    public void ensureBound() {
        if (app == null || service != null || binding) return;
        binding = true;
        bindStartedMs = SystemClock.elapsedRealtime();
        try {
            Intent i = new Intent(ACTION);
            i.setComponent(new ComponentName(PKG, SERVICE));
            boolean ok = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
            VoiceProbe.log("SDS", "bindService -> " + ok);
            if (!ok) {
                binding = false;
                lastError = "bindService 返回 false";
                Fail.mark(lastError);
            }
        } catch (Throwable t) {
            binding = false;
            lastError = String.valueOf(t);
            VoiceProbe.log("SDS", "bindService 异常: " + t);
            Fail.mark(lastError);
        }
    }

    /** 会话开始：向平台申请音频/UI 焦点（与原车语音一致，会让媒体让路）。 */
    public void requestFocus() {
        final PlatformAidlService s = service;
        if (s == null) return;
        io.execute(() -> {
            try {
                s.onRequestUIFocus(1);
                s.onRequestAudioFocus(AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, 1);
                VoiceProbe.log("SDS", "已申请 UI/音频焦点");
            } catch (Throwable t) {
                VoiceProbe.log("SDS", "申请焦点失败: " + t);
            }
        });
    }

    public void abandonFocus() {
        final PlatformAidlService s = service;
        if (s == null) return;
        io.execute(() -> {
            try {
                s.onAbandonAudioFocus();
                s.onAbandonUIFocus();
            } catch (Throwable ignored) {}
        });
    }

    /** 执行一条语义；回调在主线程，必定有一次结果（成功/失败/超时）。 */
    public void execute(final String semanticJson, final Result cb) {
        final PlatformAidlService s = service;
        if (s == null) {
            ensureBound();
            main.post(() -> cb.onResult(false, "SDS 不可用"));
            return;
        }
        final long start = SystemClock.elapsedRealtime();
        final boolean[] done = {false};
        main.postDelayed(() -> {
            if (!done[0]) {
                done[0] = true;
                VoiceProbe.log("SDS", "超时 2500ms: " + LogPrivacy.textHint("req", semanticJson));
                cb.onResult(false, "SDS 超时");
            }
        }, 2500L);
        io.execute(() -> {
            String resp;
            try {
                resp = s.onNLPResult(semanticJson);
            } catch (Throwable t) {
                resp = null;
                lastError = String.valueOf(t);
                VoiceProbe.log("SDS", "onNLPResult 异常: " + t);
            }
            final String r = resp;
            final long cost = SystemClock.elapsedRealtime() - start;
            main.post(() -> {
                if (done[0]) return;
                done[0] = true;
                boolean ok = false;
                String message = "SDS 无返回";
                if (r != null) {
                    try {
                        JSONObject o = new JSONObject(r);
                        ok = "success".equalsIgnoreCase(o.optString("status", ""));
                        message = o.optString("message", ok ? "" : "SDS 拒绝了该指令");
                    } catch (Throwable t) {
                        message = "SDS 返回非 JSON: " + r;
                    }
                } else {
                    message = "SDS 异常: " + lastError;
                }
                if (ok) lastOkMs = SystemClock.elapsedRealtime();
                VoiceProbe.log("SDS", "req=" + LogPrivacy.textHint("req", semanticJson) + " -> " + (ok ? "success" : "fail:" + message)
                        + " " + cost + "ms");
                cb.onResult(ok, message);
            });
        });
    }

    /** 点歌列表查询；返回 false 表示通道不可用（调用方走本地媒体库）。 */
    public boolean searchPlayList(String paramsJson) {
        final PlatformAidlService s = service;
        if (s == null) return false;
        try {
            boolean sent = s.searchPlayList(paramsJson);
            VoiceProbe.log("SDS", "searchPlayList " + LogPrivacy.textHint("params", paramsJson) + " -> " + sent);
            return sent;
        } catch (Throwable t) {
            VoiceProbe.log("SDS", "searchPlayList 异常: " + t);
            return false;
        }
    }

    public long lastOkMs() { return lastOkMs; }

    public String statusSummary() {
        if (service != null) return "已连接";
        if (binding) return "连接中";
        return "不可用" + (lastError.isEmpty() ? "" : "(" + lastError + ")");
    }

    private final PlatformCallback.Stub callback = new PlatformCallback.Stub() {
        @Override public void audioFocusChange(int audioFocusChange, int requestCode) {
            VoiceProbe.log("SDS", "audioFocusChange=" + audioFocusChange + " req=" + requestCode);
        }

        @Override public void uiFocusChange(int uiFocusChange, int requestCode) {
            VoiceProbe.log("SDS", "uiFocusChange=" + uiFocusChange + " req=" + requestCode);
        }

        @Override public void onLocationGet(String json) {
            VoiceProbe.log("SDS", "onLocationGet");
        }

        @Override public int uploadCustomData(int dataType, String[] customData) { return 0; }

        @Override public int phoneCallStateChange(String stateChangeJson) { return 0; }

        @Override public int systemStateChange(int stateChange) { return 0; }

        @Override public void onSearchPlayListResult(int type, String result) {
            VoiceProbe.log("SDS", "onSearchPlayListResult type=" + type
                    + " len=" + (result == null ? 0 : result.length()));
            final PlayListListener l = playListListener;
            if (l != null) {
                main.post(() -> l.onPlayList(type, result));
            }
        }

        @Override public void pushMessage(String jsonString) {
            VoiceProbe.log("SDS", "pushMessage: " + LogPrivacy.textHint("json", jsonString));
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            binding = false;
            bound = true;
            service = PlatformAidlService.Stub.asInterface(binder);
            VoiceProbe.log("SDS", "已连接 " + name.flattenToShortString());
            VoiceProbe.SdsStatus.set("已连接");
            io.execute(() -> {
                try {
                    service.setPlatformCallback(callback);
                    VoiceProbe.log("SDS", "PlatformCallback 已注册");
                } catch (Throwable t) {
                    VoiceProbe.log("SDS", "注册回调失败: " + t);
                }
            });
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            service = null;
            bound = false;
            VoiceProbe.log("SDS", "断开 " + name.flattenToShortString());
            VoiceProbe.SdsStatus.set("已断开");
        }
    };

    /** 失败原因缓存（诊断用）。 */
    static final class Fail {
        static void mark(String reason) { VoiceProbe.SdsStatus.set("不可用(" + reason + ")"); }
    }
}

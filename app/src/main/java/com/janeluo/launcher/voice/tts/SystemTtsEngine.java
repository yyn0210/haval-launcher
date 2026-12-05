package com.janeluo.launcher.voice.tts;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import com.janeluo.launcher.voice.VoiceProbe;

import java.util.Locale;
import java.util.UUID;

/**
 * 基于 {@link TextToSpeech} 的播报实现，可指定引擎包名。
 *
 * 三级降级共用一个实现，只是 enginePackage 不同：
 *  - {@link IflytekTtsEngine}：讯飞引擎（车机原厂，音色与原生一致）
 *  - {@link GwmTtsEngine}：GWM 自带引擎
 *  - {@link SystemTtsEngine}：系统默认引擎
 *
 * 之所以走系统 TTS 框架而不是直接 binder 到 TtsAdapterService：后者 AIDL 未随 APK 提供，
 * 盲发事务有影响原车语音的风险；系统 TTS 框架会把请求路由到同一个引擎进程，效果等价且稳定。
 */
public class SystemTtsEngine implements TtsEngine {
    private final String preferredPackage;
    private final String label;
    /** 子类构造函数里置位：引擎包未安装时直接判不可用，让降级链继续往下走。 */
    protected boolean unavailable;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private volatile boolean ready;
    private volatile boolean failed;
    private String lastError = "";
    private float rate = 1.0f;

    public SystemTtsEngine() { this(null, "system"); }

    protected SystemTtsEngine(String preferredPackage, String label) {
        this.preferredPackage = preferredPackage;
        this.label = label;
    }

    @Override public String name() { return label; }

    @Override public boolean ready() { return ready; }

    public void setRate(float r) { rate = Math.max(0.6f, Math.min(1.6f, r)); }

    @Override public void init(Context c) {
        if (unavailable) {
            failed = true;
            lastError = "引擎未安装";
            VoiceProbe.log("TTS", label + " 未安装，跳过");
            return;
        }
        try {
            if (preferredPackage != null) {
                tts = new TextToSpeech(c.getApplicationContext(), this::onInit, preferredPackage);
            } else {
                tts = new TextToSpeech(c.getApplicationContext(), this::onInit);
            }
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) { }

                @Override public void onRangeStart(String utteranceId, int start, int end, int frame) {
                    Callback cb;
                    synchronized (SystemTtsEngine.this) {
                        if (pendingId == null || !pendingId.equals(utteranceId)) return;
                        cb = pendingCb;
                    }
                    if (cb != null) cb.onRange(start, end);
                }

                @Override public void onDone(String utteranceId) { main.post(() -> finish(utteranceId, null)); }

                @Override public void onError(String utteranceId) {
                    main.post(() -> finish(utteranceId, "TTS 合成失败"));
                }
            });
            tts.setLanguage(Locale.CHINA);
            VoiceProbe.log("TTS", label + " 初始化中");
        } catch (Throwable t) {
            failed = true;
            lastError = String.valueOf(t);
            VoiceProbe.log("TTS", label + " 初始化异常: " + t);
        }
    }

    private void onInit(int status) {
        ready = status == TextToSpeech.SUCCESS;
        if (!ready) {
            failed = true;
            lastError = "init status=" + status;
        }
        if (ready && tts != null) {
            try {
                tts.setSpeechRate(rate);
                int r = tts.setLanguage(Locale.CHINA);
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    VoiceProbe.log("TTS", label + " 中文语音包缺失，降级");
                    ready = false;
                    failed = true;
                    lastError = "缺少中文语音包";
                }
            } catch (Throwable t) {
                VoiceProbe.log("TTS", label + " 设置语言失败: " + t);
            }
        }
        VoiceProbe.log("TTS", label + " init -> " + (ready ? "ready" : "failed " + lastError));
        if (ready) VoiceProbe.TtsStatus.set(label + " 就绪");
    }

    @Override public void speak(final String text, final Callback cb) {
        if (!ready || tts == null) {
            cb.onError("引擎未就绪");
            return;
        }
        final String id = "vs" + UUID.randomUUID().toString().substring(0, 8);
        synchronized (this) { pendingId = id; pendingCb = cb; }
        try {
            tts.setSpeechRate(rate);
            int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
            if (r != TextToSpeech.SUCCESS) {
                synchronized (this) { pendingCb = null; }
                cb.onError("speak 返回 " + r);
            }
        } catch (Throwable t) {
            synchronized (this) { pendingCb = null; }
            cb.onError(String.valueOf(t));
        }
    }

    private volatile String pendingId;
    private volatile Callback pendingCb;

    private void finish(String utteranceId, String error) {
        Callback cb;
        synchronized (this) {
            if (pendingId == null || !pendingId.equals(utteranceId)) return;
            cb = pendingCb;
            pendingCb = null;
            pendingId = null;
        }
        if (cb == null) return;
        if (error == null) cb.onDone();
        else cb.onError(error);
    }

    @Override public void stop() {
        Callback cb;
        synchronized (this) {
            cb = pendingCb;
            pendingCb = null;
            pendingId = null;
        }
        try { if (tts != null) tts.stop(); } catch (Throwable ignored) {}
        if (cb != null) cb.onDone();
    }

    @Override public void release() {
        ready = false;
        try { if (tts != null) { tts.stop(); tts.shutdown(); } } catch (Throwable ignored) {}
        tts = null;
    }
}

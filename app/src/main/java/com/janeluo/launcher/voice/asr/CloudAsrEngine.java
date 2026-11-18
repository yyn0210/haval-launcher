package com.janeluo.launcher.voice.asr;

import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.net.HttpLite;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 云识别：OpenAI 兼容 {@code POST {base}/audio/transcriptions}（multipart）。
 *
 * 字段：file / model / language=zh；解析返回 {@code text}。
 * 超时：连接 5s、读 20s；失败重试 1 次（弱网车机常见 TLS 首连超时）。
 */
public final class CloudAsrEngine implements AsrEngine {
    private final VoiceConfig cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "voice-asr");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean cancelled;

    public CloudAsrEngine(VoiceConfig c) { cfg = c; }

    @Override public String name() { return "cloud"; }

    @Override public void recognize(byte[] wav, Callback cb) {
        cancelled = false;
        if (wav == null || wav.length < 1024) {
            main.post(() -> cb.onError("没听清"));
            return;
        }
        if (!cfg.hasKey()) {
            main.post(() -> cb.onError("未配置识别服务"));
            return;
        }
        io.execute(() -> {
            String lastError = null;
            for (int attempt = 1; attempt <= 2 && !cancelled; attempt++) {
                try {
                    String text = once(wav);
                    if (cancelled) return;
                    final String t = text;
                    main.post(() -> cb.onResult(t));
                    return;
                } catch (Throwable e) {
                    lastError = String.valueOf(e);
                    VoiceProbe.log("ASR", "第 " + attempt + " 次失败: " + e);
                }
            }
            if (cancelled) return;
            final String msg = lastError == null ? "识别失败" : "识别失败：" + lastError;
            main.post(() -> cb.onError(msg));
        });
    }

    @Override public void cancel() { cancelled = true; }

    private String once(byte[] wav) throws Exception {
        String url = cfg.asrBase() + "/audio/transcriptions";
        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + cfg.key());
        String boundary = "----h6voice" + UUID.randomUUID().toString().replace("-", "");
        String resp = HttpLite.postMultipart(url, headers, boundary,
                new String[]{"model", "language"}, new String[]{cfg.asrModel(), "zh"},
                "file", "speech.wav", "audio/wav", wav, 5000, 20000);
        VoiceProbe.log("ASR", "返回 " + (resp == null ? 0 : resp.length()) + " 字节");
        JSONObject o = new JSONObject(resp == null ? "{}" : resp);
        String text = o.optString("text", "").trim();
        if (text.isEmpty()) {
            // 部分网关把结果放在 data.text
            JSONObject data = o.optJSONObject("data");
            if (data != null) text = data.optString("text", "").trim();
        }
        return text;
    }
}

package com.janeluo.launcher.voice.asr;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.net.WebSocketLite;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OpenAI Realtime 兼容转写适配器（流式字幕）。
 *
 * 协议（2026-11 主流 agent 的 WebSocket 流式做法）：
 *  - 连接 {@code ws(s)://…/realtime?intent=transcription}；
 *  - {@code session.update} 声明 transcription + audio/pcm 24k；
 *  - 录音 16k PCM16 在客户端线性重采样到 24k，按 ~100ms 作为
 *    {@code input_audio_buffer.append}（base64）发送；
 *  - 解析 {@code conversation.item.input_audio_transcription.delta/completed}；
 *  - 结束时 {@code input_audio_buffer.commit}，随后关闭 socket。
 *
 * 任一步失败只回调 onError，由 VoiceAssistant 回退整句 CloudAsrEngine。
 * 连接和读循环都在独立线程，回调统一 post 到主线程。
 */
public final class OpenAiRealtimeAsrEngine implements StreamingAsrEngine {
    private static final int IN_RATE = 16000;
    private static final int OUT_RATE = 24000;
    /** 100ms 的 24k PCM16 字节数。 */
    private static final int SEND_CHUNK_BYTES = OUT_RATE * 2 / 10;
    private static final int MAX_PENDING_BYTES = OUT_RATE * 2 * 3;

    private final String rawUrl;
    private final String model;
    private final String language;
    private final String key;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** 所有 socket 写操作都放到这里，避免 finish/cancel 在主线程触发 NetworkOnMainThread。 */
    private final java.util.concurrent.ExecutorService io =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "voice-realtime-io");
                t.setDaemon(true);
                return t;
            });
    private final Object lock = new Object();
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private final ByteArrayOutputStream early = new ByteArrayOutputStream();

    private WebSocketLite ws;
    private Callback callback;
    private volatile boolean started;
    private volatile boolean opened;
    private volatile boolean finishing;
    private volatile boolean completed;
    private volatile boolean cancelled;
    private StringBuilder partial = new StringBuilder();
    private String finalText;

    private final Runnable timeout = () -> {
        if (!completed && !cancelled) {
            fail("实时识别超时");
        }
    };

    public OpenAiRealtimeAsrEngine(String url, String model, String language, String key) {
        this.rawUrl = url == null ? "" : url.trim();
        this.model = model == null || model.trim().isEmpty() ? "gpt-4o-mini-transcribe" : model.trim();
        this.language = language == null || language.trim().isEmpty() ? "zh" : language.trim();
        this.key = key == null ? "" : key.trim();
    }

    @Override public String name() { return "openai-realtime"; }

    @Override public boolean isAvailable() {
        return !rawUrl.isEmpty();
    }

    @Override public void start(Callback cb) {
        synchronized (lock) {
            if (started) return;
            started = true;
            callback = cb;
            opened = false;
            finishing = false;
            completed = false;
            cancelled = false;
            partial = new StringBuilder();
            finalText = null;
            pending.reset();
            early.reset();
        }
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, 15000L);
        Thread t = new Thread(this::connectLoop, "voice-realtime-connect");
        t.setDaemon(true);
        t.start();
    }

    private void connectLoop() {
        String url = normalize(rawUrl);
        if (url == null) {
            fail("实时识别地址无效");
            return;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        if (!key.isEmpty()) headers.put("Authorization", "Bearer " + key);
        headers.put("OpenAI-Beta", "realtime=v1");
        VoiceProbe.log("实时识别", "连接 " + url + " model=" + model + " lang=" + language);
        WebSocketLite client = new WebSocketLite(url, headers, new WebSocketLite.Listener() {
            @Override public void onOpen() {
                opened = true;
                VoiceProbe.log("实时识别", "socket 已连接");
                sendSessionUpdate();
                flushEarly();
                // 录音可能比连接先结束：open 后再补发 commit
                if (finishing) sendText("{\"type\":\"input_audio_buffer.commit\"}");
            }

            @Override public void onText(String text) { handleEvent(text); }

            @Override public void onBinary(byte[] data) { }

            @Override public void onClosed(String reason) {
                if (!completed && !cancelled && finishing) {
                    fail("实时连接提前关闭: " + reason);
                } else if (!completed && !cancelled) {
                    VoiceProbe.log("实时识别", "socket 关闭: " + reason);
                }
            }

            @Override public void onError(String message) {
                if (!completed && !cancelled) fail(message);
            }
        });
        synchronized (lock) {
            if (cancelled) {
                try { client.close(); } catch (Throwable ignored) {}
                return;
            }
            ws = client;
        }
        try {
            client.connect();
        } catch (Throwable t) {
            fail("实时连接失败: " + t);
        }
    }

    private void sendSessionUpdate() {
        try {
            JSONObject session = new JSONObject();
            session.put("type", "transcription");
            JSONObject input = new JSONObject();
            input.put("format", new JSONObject().put("type", "audio/pcm").put("rate", OUT_RATE));
            input.put("transcription", new JSONObject()
                    .put("model", model)
                    .put("language", language));
            input.put("turn_detection", JSONObject.NULL);
            JSONObject audio = new JSONObject().put("input", input);
            session.put("audio", audio);
            JSONObject msg = new JSONObject().put("type", "session.update").put("session", session);
            sendText(msg.toString());
        } catch (Throwable t) {
            fail("构造实时会话失败: " + t);
        }
    }

    @Override public void push(byte[] pcm16le, int length) {
        if (pcm16le == null || length <= 0 || cancelled || completing()) return;
        byte[] up = upsample(pcm16le, length);
        if (up.length == 0) return;
        byte[] toSend;
        synchronized (lock) {
            if (!opened) {
                if (early.size() + up.length > MAX_PENDING_BYTES) {
                    // 连接迟迟未就绪：丢掉最老的音频，避免无限堆积
                    byte[] all = early.toByteArray();
                    early.reset();
                    early.write(all, Math.max(0, all.length - MAX_PENDING_BYTES / 2), all.length);
                }
                early.write(up, 0, up.length);
                return;
            }
            pending.write(up, 0, up.length);
            if (pending.size() < SEND_CHUNK_BYTES) return;
            toSend = pending.toByteArray();
            pending.reset();
        }
        sendAudio(toSend);
    }

    @Override public void finish() {
        if (cancelled) return;
        finishing = true;
        byte[] rest = null;
        synchronized (lock) {
            if (pending.size() > 0) {
                rest = pending.toByteArray();
                pending.reset();
            }
        }
        if (rest != null) sendAudio(rest);
        if (opened) sendText("{\"type\":\"input_audio_buffer.commit\"}");
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, 8000L);
    }

    @Override public void cancel() {
        cancelled = true;
        main.removeCallbacks(timeout);
        io.execute(this::closeQuietly);
        callback = null;
    }

    private boolean completing() {
        return finishing || completed || cancelled;
    }

    private void flushEarly() {
        byte[] all;
        synchronized (lock) {
            if (early.size() == 0) return;
            all = early.toByteArray();
            early.reset();
        }
        sendAudio(all);
    }

    private void sendAudio(byte[] pcm) {
        if (pcm == null || pcm.length == 0) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "input_audio_buffer.append");
            msg.put("audio", Base64.encodeToString(pcm, Base64.NO_WRAP));
            sendText(msg.toString());
        } catch (Throwable ignored) {}
    }

    private void sendText(final String text) {
        io.execute(() -> {
            WebSocketLite client;
            synchronized (lock) {
                client = ws;
            }
            if (client != null) client.sendText(text);
        });
    }

    private void handleEvent(String text) {
        if (text == null || text.isEmpty()) return;
        JSONObject o;
        try {
            o = new JSONObject(text);
        } catch (Throwable t) {
            return;
        }
        String type = o.optString("type", "");
        if ("conversation.item.input_audio_transcription.delta".equals(type)) {
            String delta = o.optString("delta", "");
            if (delta.isEmpty()) return;
            String soFar;
            synchronized (lock) {
                partial.append(delta);
                soFar = partial.toString();
            }
            final String s = soFar;
            main.post(() -> {
                Callback cb = callback;
                if (cb != null && !completed && !cancelled) cb.onPartial(s);
            });
        } else if ("conversation.item.input_audio_transcription.completed".equals(type)) {
            String transcript = o.optString("transcript", "");
            completed = true;
            finalText = transcript == null ? "" : transcript.trim();
            main.removeCallbacks(timeout);
            VoiceProbe.log("实时识别", "完成 " + finalText.length() + " 字");
            final String s = finalText;
            main.post(() -> {
                Callback cb = callback;
                if (cb != null && !cancelled) cb.onCompleted(s);
            });
            closeQuietly();
        } else if ("error".equals(type)) {
            String msg = "";
            JSONObject err = o.optJSONObject("error");
            if (err != null) msg = err.optString("message", "");
            if (msg.isEmpty()) msg = o.optString("message", "实时识别错误");
            fail(msg);
        } else if ("session.updated".equals(type)) {
            VoiceProbe.log("实时识别", "会话已就绪");
        }
    }

    private void fail(String message) {
        synchronized (lock) {
            if (completed || cancelled) return;
            completed = true;
        }
        main.removeCallbacks(timeout);
        VoiceProbe.log("实时识别", message);
        final String m = message;
        main.post(() -> {
            Callback cb = callback;
            if (cb != null && !cancelled) cb.onError(m);
        });
        io.execute(this::closeQuietly);
    }

    private void closeQuietly() {
        synchronized (lock) {
            if (ws != null) {
                try { ws.close(); } catch (Throwable ignored) {}
                ws = null;
            }
        }
    }

    /** 16k PCM16 → 24k PCM16（线性插值），输入输出都是小端字节。 */
    private static byte[] upsample(byte[] in, int length) {
        int samples = Math.min(length, in.length) / 2;
        if (samples <= 0) return new byte[0];
        int outSamples = samples * OUT_RATE / IN_RATE;
        byte[] out = new byte[outSamples * 2];
        double step = (double) IN_RATE / OUT_RATE;
        for (int i = 0; i < outSamples; i++) {
            double src = i * step;
            int i0 = (int) src;
            int i1 = Math.min(samples - 1, i0 + 1);
            double f = src - i0;
            int s0 = readShort(in, i0);
            int s1 = readShort(in, i1);
            int v = (int) Math.round(s0 + (s1 - s0) * f);
            if (v > 32767) v = 32767;
            if (v < -32768) v = -32768;
            out[i * 2] = (byte) (v & 0xFF);
            out[i * 2 + 1] = (byte) ((v >> 8) & 0xFF);
        }
        return out;
    }

    private static int readShort(byte[] b, int index) {
        int lo = b[index * 2] & 0xFF;
        int hi = b[index * 2 + 1];
        return (short) ((hi << 8) | lo);
    }

    /** 把 https://host/v1 补成 wss://host/v1/realtime?intent=transcription。 */
    static String normalize(String raw) {
        if (raw == null) return null;
        String u = raw.trim();
        if (u.isEmpty()) return null;
        if (u.startsWith("http://")) u = "ws://" + u.substring(7);
        else if (u.startsWith("https://")) u = "wss://" + u.substring(8);
        else if (!u.startsWith("ws://") && !u.startsWith("wss://")) u = "wss://" + u;
        int q = u.indexOf('?');
        String base = q >= 0 ? u.substring(0, q) : u;
        String query = q >= 0 ? u.substring(q + 1) : "";
        if (!base.endsWith("/realtime")) {
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            base += "/realtime";
        }
        if (query.isEmpty()) query = "intent=transcription";
        else if (!query.contains("intent=")) query += "&intent=transcription";
        return base + "?" + query;
    }

    /** 供设置页判断地址是否像 WebSocket 端点。 */
    public static boolean looksLikeWs(String s) {
        if (s == null) return false;
        String t = s.trim().toLowerCase();
        return t.startsWith("ws://") || t.startsWith("wss://") || t.startsWith("http://")
                || t.startsWith("https://");
    }
}

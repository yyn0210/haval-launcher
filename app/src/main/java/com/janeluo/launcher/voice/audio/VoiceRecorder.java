package com.janeluo.launcher.voice.audio;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.voice.VoiceProbe;

import java.io.ByteArrayOutputStream;

/**
 * 录音器：16kHz / 16bit / 单声道 + 能量 VAD。
 *
 * 端点规则（与 Spec 一致）：
 *  - 起录 6s 内无人声 → 结束并回调"没听清"；
 *  - 检测到人声后 800ms 静音结束；
 *  - 单次最长 15s 强制结束。
 *
 * 采集在独立线程，回调都在主线程；对外只暴露 PCM 与 WAV 两种形态。
 */
public final class VoiceRecorder {
    public static final int SAMPLE_RATE = 16000;
    private static final int FRAME_MS = 20;
    private static final int FRAME_SAMPLES = SAMPLE_RATE * FRAME_MS / 1000;

    public interface Listener {
        void onAmplitude(float level);
        void onSpeechDetected();
        void onFinished(byte[] wav, int durationMs, boolean hadSpeech);
        void onError(String message);

        /**
         * 录音中的 PCM16 小端分片（16k/单声道），仅 setPcmStreaming(true) 时回调。
         * 在录音线程调用，接收方自行切主线程/做线程同步。
         */
        default void onPcm(byte[] pcm16le, int length) { }
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioFocusHelper focus;

    private volatile boolean running;
    private AudioRecord record;
    private Thread thread;
    private Listener listener;

    private static final int NO_SPEECH_TIMEOUT_MS = 6000;
    private static final int SILENCE_ENDPOINT_MS = 800;
    private static final int MAX_RECORD_MS = 15000;
    /** 本次录音的"无人声"超时（连续对话的追加聆听用 10s）。 */
    private int noSpeechTimeoutMs = NO_SPEECH_TIMEOUT_MS;
    /** 是否把 PCM 分片转发给流式识别（实时字幕）。 */
    private volatile boolean pcmStreaming;

    public void setPcmStreaming(boolean on) { pcmStreaming = on; }

    public VoiceRecorder(Context c, AudioFocusHelper focusHelper) {
        ctx = c.getApplicationContext();
        focus = focusHelper;
    }

    public static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isRunning() { return running; }

    public void start(Listener l) {
        start(l, NO_SPEECH_TIMEOUT_MS);
    }

    /** 连续对话的追加聆听用更长的无人声窗口（10s），其余行为与普通聆听一致。 */
    public void start(Listener l, int noSpeechTimeout) {
        if (running) {
            VoiceProbe.log("录音", "已在录音，忽略重复 start");
            return;
        }
        listener = l;
        noSpeechTimeoutMs = Math.max(2000, noSpeechTimeout);
        if (!hasPermission(ctx)) {
            VoiceProbe.log("录音", "缺少 RECORD_AUDIO");
            postError("需要麦克风权限");
            return;
        }
        // 焦点申请走后台：车机 AudioService 可能同步阻塞数秒，不能卡住主线程/录音起点
        focus.requestRecordFocusAsync();
        running = true;
        thread = new Thread(this::loop, "voice-recorder");
        thread.setDaemon(true);
        thread.start();
    }

    /** 主动结束（用户再次按键/取消）：仍会回调 onFinished，便于统一收尾。 */
    public void stop() {
        running = false;
    }

    private void loop() {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = FRAME_SAMPLES * 2 * 4;
        try {
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, FRAME_SAMPLES * 2 * 4));
        } catch (Throwable t) {
            VoiceProbe.log("录音", "AudioRecord 创建失败: " + t);
            finish(null, 0, false);
            postError("无法打开麦克风");
            return;
        }
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            VoiceProbe.log("录音", "AudioRecord 未初始化（被占用？）");
            try { record.release(); } catch (Throwable ignored) {}
            record = null;
            finish(null, 0, false);
            postError("麦克风不可用");
            return;
        }

        ByteArrayOutputStream pcm = new ByteArrayOutputStream(MAX_RECORD_MS * 32);
        short[] buf = new short[FRAME_SAMPLES];
        long startMs = System.currentTimeMillis();
        long lastVoiceMs = 0L;
        boolean hadSpeech = false;
        double noiseFloor = 300.0;

        try {
            record.startRecording();
        } catch (Throwable t) {
            VoiceProbe.log("录音", "startRecording 失败: " + t);
            try { record.release(); } catch (Throwable ignored) {}
            record = null;
            finish(null, 0, false);
            postError("无法开始录音");
            return;
        }
        VoiceProbe.log("录音", "开始");

        while (running) {
            int n = 0;
            try {
                n = record.read(buf, 0, buf.length);
            } catch (Throwable t) {
                VoiceProbe.log("录音", "read 异常: " + t);
                break;
            }
            if (n <= 0) continue;

            double sum = 0;
            for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
            double rms = Math.sqrt(sum / n);
            long now = System.currentTimeMillis();
            long elapsed = now - startMs;

            // 前端自适应：静音期跟踪噪声底，人声判定阈值 = max(600, 底噪×3)
            boolean loud = rms > Math.max(600.0, noiseFloor * 3.0);
            if (!loud && !hadSpeech) {
                noiseFloor = noiseFloor * 0.95 + rms * 0.05;
            }
            if (loud) {
                if (!hadSpeech) {
                    hadSpeech = true;
                    postSpeech();
                    VoiceProbe.log("录音", "检测到人声 @" + elapsed + "ms rms=" + (int) rms);
                }
                lastVoiceMs = now;
            }

            byte[] chunk = new byte[n * 2];
            for (int i = 0; i < n; i++) {
                chunk[i * 2] = (byte) (buf[i] & 0xFF);
                chunk[i * 2 + 1] = (byte) ((buf[i] >> 8) & 0xFF);
            }
            pcm.write(chunk, 0, chunk.length);
            if (pcmStreaming) {
                final Listener l = listener;
                if (l != null) {
                    try { l.onPcm(chunk, chunk.length); } catch (Throwable ignored) {}
                }
            }

            final float level = (float) Math.min(1.0, rms / 6000.0);
            main.post(() -> {
                Listener l = listener;
                if (l != null) l.onAmplitude(level);
            });

            if (!hadSpeech && elapsed > noSpeechTimeoutMs) {
                VoiceProbe.log("录音", (noSpeechTimeoutMs / 1000) + "s 无人声，结束");
                break;
            }
            if (hadSpeech && now - lastVoiceMs > SILENCE_ENDPOINT_MS) {
                VoiceProbe.log("录音", "静音 800ms，端点结束");
                break;
            }
            if (elapsed > MAX_RECORD_MS) {
                VoiceProbe.log("录音", "达到 15s 上限，强制结束");
                break;
            }
        }

        running = false;
        try { record.stop(); } catch (Throwable ignored) {}
        try { record.release(); } catch (Throwable ignored) {}
        record = null;
        int durationMs = (int) (System.currentTimeMillis() - startMs);
        byte[] data = pcm.toByteArray();
        VoiceProbe.log("录音", "结束 " + durationMs + "ms bytes=" + data.length + " speech=" + hadSpeech);
        finish(data.length == 0 ? null : wav(data), durationMs, hadSpeech);
    }

    private void finish(byte[] wav, int durationMs, boolean hadSpeech) {
        focus.releaseRecordFocus();
        final Listener l = listener;
        if (l != null) {
            main.post(() -> l.onFinished(wav, durationMs, hadSpeech));
        }
    }

    private void postError(String msg) {
        final Listener l = listener;
        if (l != null) main.post(() -> l.onError(msg));
    }

    private void postSpeech() {
        final Listener l = listener;
        if (l != null) main.post(l::onSpeechDetected);
    }

    /** PCM16 → 44 字节头 WAV（16k/mono/16bit）。 */
    public static byte[] wav(byte[] pcm) {
        int dataLen = pcm.length;
        byte[] out = new byte[44 + dataLen];
        writeAscii(out, 0, "RIFF");
        writeInt(out, 4, 36 + dataLen);
        writeAscii(out, 8, "WAVE");
        writeAscii(out, 12, "fmt ");
        writeInt(out, 16, 16);
        writeShort(out, 20, 1);
        writeShort(out, 22, 1);
        writeInt(out, 24, SAMPLE_RATE);
        writeInt(out, 28, SAMPLE_RATE * 2);
        writeShort(out, 32, 2);
        writeShort(out, 34, 16);
        writeAscii(out, 36, "data");
        writeInt(out, 40, dataLen);
        System.arraycopy(pcm, 0, out, 44, dataLen);
        return out;
    }

    private static void writeAscii(byte[] b, int off, String s) {
        for (int i = 0; i < s.length(); i++) b[off + i] = (byte) s.charAt(i);
    }

    private static void writeInt(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }

    private static void writeShort(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }
}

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
import java.util.ArrayDeque;

/**
 * 录音器：16kHz / 16bit / 单声道 PCM16LE + 能量/过零率 VAD（ASR 契约 v1.0 §3/§9）。
 *
 * 采集：
 *  - AudioRecord 优先请求立体声，拿到后由本类下混为单声道（不依赖服务端）；
 *  - 20ms 一片，录音前请求原车 record focus，结束归还；
 *  - 不重采样、不升 24k。
 *
 * VAD：
 *  - 300ms 预滚，起点连续 2 帧确认（防爆音），端点静音 800ms，最长 15s 强制端点；
 *  - 只有确认人声之后的音频才写入 WAV，避免把 6s 静音上传给 ASR。
 *
 * 回调都在主线程；{@link Listener#onListeningStarted()} 在首帧写入成功后触发，
 * 供状态机执行 WAKING → LISTENING。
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

        /** 首帧 PCM 已成功写入（状态机 WAKING → LISTENING 的切点）。 */
        default void onListeningStarted() { }

        /** 结构化失败原因；默认转成旧的字符串回调，兼容旧调用。 */
        default void onFailure(RecorderFailure failure) {
            onError(failure == null ? "录音失败" : failure.name());
        }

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
    private Thread thread;
    private Listener listener;
    private int channels = 1;
    /** 录音代际闸门：cancel 换代丢弃，stopForSubmit 不换代正常提交。 */
    private final RecorderGate gate = new RecorderGate();
    /** 焦点归属：只允许当前代释放自己申请的 record focus。 */
    private final FocusOwnership focusOwner = new FocusOwnership();

    private static final int NO_SPEECH_TIMEOUT_MS = 6000;
    private static final int PREROLL_MS = 300;
    private static final int PREROLL_FRAMES = PREROLL_MS / FRAME_MS;
    private static final int ONSET_FRAMES = 2;
    private static final int SILENCE_ENDPOINT_MS = 800;
    private static final int MAX_RECORD_MS = 15000;
    /** 过零率上限：浊音/人声通常低于 0.35，宽带噪声更高。 */
    private static final float ZCR_MAX = 0.35f;
    /** 录音线程兜底上限，避免异常情况下无限占用麦克风。 */
    private static final int HARD_CAP_MS = 30000;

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
        final int gen = gate.start();
        listener = l;
        noSpeechTimeoutMs = Math.max(2000, noSpeechTimeout);
        if (!hasPermission(ctx)) {
            VoiceProbe.log("录音", "缺少 RECORD_AUDIO");
            postFailure(gen, RecorderFailure.NO_PERMISSION);
            return;
        }
        // 焦点申请走后台：车机 AudioService 可能同步阻塞数秒，不能卡住主线程/录音起点
        focusOwner.acquire(gen);
        focus.requestRecordFocusAsync();
        running = true;
        thread = new Thread(() -> loop(gen), "voice-recorder");
        thread.setDaemon(true);
        thread.start();
    }

    /** 取消本轮：换代丢弃，旧 onFinished/onFailure 一律作废；释放本代 focus（幂等）。 */
    public void cancel() {
        final int old = gate.current();
        gate.cancel();
        releaseFocusFor(old);
        running = false;
    }

    /**
     * 提交识别（第二次按键）：不换代，正常结束并产生 onFinished。
     * 与 {@link #cancel()} 语义不同，故拆成两个方法。
     */
    public void stopForSubmit() {
        gate.submit();
        running = false;
    }

    /** 优先立体声，失败回落单声道；返回 null 表示设备不可用。 */
    private AudioRecord createRecord() {
        int[] masks = {AudioFormat.CHANNEL_IN_STEREO, AudioFormat.CHANNEL_IN_MONO};
        int[] counts = {2, 1};
        for (int i = 0; i < masks.length; i++) {
            int ch = counts[i];
            try {
                int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, masks[i],
                        AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) continue;
                AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        SAMPLE_RATE, masks[i], AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(min, FRAME_SAMPLES * 2 * ch * 4));
                if (r.getState() == AudioRecord.STATE_INITIALIZED) {
                    channels = ch;
                    if (ch == 2) VoiceProbe.log("录音", "输入为立体声，下混为单声道");
                    return r;
                }
                try { r.release(); } catch (Throwable ignored) {}
            } catch (Throwable t) {
                VoiceProbe.log("录音", (ch == 2 ? "立体声" : "单声道") + " AudioRecord 不可用: " + t);
            }
        }
        return null;
    }

    private void loop(int gen) {
        AudioRecord record = createRecord();
        if (record == null) {
            VoiceProbe.log("录音", "AudioRecord 创建失败");
            if (gate.accepts(gen)) running = false;
            releaseFocusFor(gen);
            postFailure(gen, RecorderFailure.MIC_UNAVAILABLE);
            return;
        }

        ByteArrayOutputStream pcm = new ByteArrayOutputStream(MAX_RECORD_MS * 32);
        short[] buf = new short[FRAME_SAMPLES * Math.max(1, channels)];
        short[] mono = new short[FRAME_SAMPLES];
        ArrayDeque<byte[]> preRoll = new ArrayDeque<>();
        long startMs = System.currentTimeMillis();
        long speechStartMs = 0L;
        long lastVoiceMs = 0L;
        boolean hadSpeech = false;
        boolean listeningStarted = false;
        boolean truncated = false;
        int onset = 0;
        double noiseFloor = 300.0;

        try {
            record.startRecording();
        } catch (Throwable t) {
            VoiceProbe.log("录音", "startRecording 失败: " + t);
            try { record.release(); } catch (Throwable ignored) {}
            if (gate.accepts(gen)) running = false;
            releaseFocusFor(gen);
            postFailure(gen, RecorderFailure.START_FAILED);
            return;
        }
        VoiceProbe.log("录音", "开始 channels=" + channels);

        while (running && gate.accepts(gen)) {
            int n = 0;
            try {
                n = record.read(buf, 0, buf.length);
            } catch (Throwable t) {
                VoiceProbe.log("录音", "read 异常: " + t);
                break;
            }
            if (n <= 0) continue;
            int frames = n / channels;
            if (frames <= 0) continue;

            // 下混：立体声取左右平均；单声道直接拷贝
            if (channels == 2) {
                for (int i = 0; i < frames; i++) {
                    mono[i] = (short) ((buf[i * 2] + buf[i * 2 + 1]) / 2);
                }
            } else {
                System.arraycopy(buf, 0, mono, 0, frames);
            }

            long now = System.currentTimeMillis();
            long elapsed = now - startMs;

            if (!listeningStarted) {
                listeningStarted = true;
                postListeningStarted(gen);
            }

            double sum = 0;
            int crossings = 0;
            int prev = mono[0];
            for (int i = 0; i < frames; i++) {
                int v = mono[i];
                sum += (double) v * v;
                if ((v >= 0) != (prev >= 0) && v != 0) crossings++;
                prev = v;
            }
            double rms = Math.sqrt(sum / frames);
            float zcr = frames > 1 ? crossings / (float) (frames - 1) : 0f;

            // 自适应噪声底 + 能量/过零率双条件；能量特别高时忽略过零率（爆破音）
            double threshold = Math.max(500.0, noiseFloor * 2.6);
            boolean voice = rms > threshold && (zcr < ZCR_MAX || rms > threshold * 2.2);
            if (!voice && !hadSpeech) noiseFloor = noiseFloor * 0.95 + rms * 0.05;

            byte[] chunk = pcm16le(mono, frames);
            if (!hadSpeech) {
                preRoll.addLast(chunk);
                while (preRoll.size() > PREROLL_FRAMES) preRoll.pollFirst();
                onset = voice ? onset + 1 : 0;
                if (onset >= ONSET_FRAMES) {
                    hadSpeech = true;
                    // 15s 从实际音频首帧算（含 300ms 预滚），避免总时长超契约
                    speechStartMs = now - preRoll.size() * FRAME_MS;
                    lastVoiceMs = now;
                    postSpeech(gen);
                    VoiceProbe.log("录音", "人声起点 @" + elapsed + "ms rms=" + (int) rms
                            + " zcr=" + String.format("%.2f", zcr)
                            + " 预滚=" + preRoll.size() * FRAME_MS + "ms");
                    for (byte[] c : preRoll) {
                        pcm.write(c, 0, c.length);
                        feedStreaming(c, gen);
                    }
                    preRoll.clear();
                }
            } else {
                pcm.write(chunk, 0, chunk.length);
                feedStreaming(chunk, gen);
                if (voice) lastVoiceMs = now;
            }

            final float level = (float) Math.min(1.0, rms / 6000.0);
            main.post(() -> {
                if (!gate.accepts(gen)) return;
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
            if (hadSpeech && now - speechStartMs > MAX_RECORD_MS) {
                truncated = true;
                VoiceProbe.log("录音", "达到 15s 上限，强制端点（truncated）");
                break;
            }
            if (elapsed > HARD_CAP_MS) {
                truncated = true;
                VoiceProbe.log("录音", "硬上限 30s，强制结束");
                break;
            }
        }

        try { record.stop(); } catch (Throwable ignored) {}
        try { record.release(); } catch (Throwable ignored) {}
        int durationMs = (int) (System.currentTimeMillis() - startMs);
        if (truncated) VoiceProbe.log("录音", "truncated=true duration=" + durationMs + "ms");
        byte[] data = pcm.toByteArray();
        if (!gate.accepts(gen)) {
            VoiceProbe.log("录音", "旧代录音结束，丢弃回调 gen=" + gen);
            releaseFocusFor(gen); // 只释放自己的焦点，不碰新会话
            return;
        }
        running = false;
        VoiceProbe.log("录音", "结束 " + durationMs + "ms bytes=" + data.length + " speech=" + hadSpeech);
        finish(gen, data.length == 0 ? null : wav(data), durationMs, hadSpeech);
    }

    private void feedStreaming(byte[] chunk, int gen) {
        if (!pcmStreaming || !gate.accepts(gen)) return;
        final Listener l = listener;
        if (l != null) {
            try { l.onPcm(chunk, chunk.length); } catch (Throwable ignored) {}
        }
    }

    private static byte[] pcm16le(short[] samples, int frames) {
        byte[] out = new byte[frames * 2];
        for (int i = 0; i < frames; i++) {
            out[i * 2] = (byte) (samples[i] & 0xFF);
            out[i * 2 + 1] = (byte) ((samples[i] >> 8) & 0xFF);
        }
        return out;
    }

    /** 只释放属于该代的 record focus；重复调用/代际不符都是 no-op。 */
    private void releaseFocusFor(int gen) {
        if (focusOwner.releaseIfOwned(gen)) {
            focus.releaseRecordFocus();
        }
    }

    private void finish(int gen, byte[] wav, int durationMs, boolean hadSpeech) {
        if (!gate.accepts(gen)) {
            releaseFocusFor(gen); // 旧代：只释放自己的焦点、不回调
            return;
        }
        releaseFocusFor(gen);
        final Listener l = listener;
        if (l != null) {
            main.post(() -> {
                if (!gate.accepts(gen)) return;
                l.onFinished(wav, durationMs, hadSpeech);
            });
        }
    }

    private void postFailure(int gen, RecorderFailure reason) {
        final Listener l = listener;
        if (l != null) main.post(() -> {
            if (!gate.accepts(gen)) return;
            l.onFailure(reason);
        });
    }

    private void postSpeech(int gen) {
        final Listener l = listener;
        if (l != null) main.post(() -> {
            if (!gate.accepts(gen)) return;
            l.onSpeechDetected();
        });
    }

    private void postListeningStarted(int gen) {
        final Listener l = listener;
        if (l != null) main.post(() -> {
            if (!gate.accepts(gen)) return;
            l.onListeningStarted();
        });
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

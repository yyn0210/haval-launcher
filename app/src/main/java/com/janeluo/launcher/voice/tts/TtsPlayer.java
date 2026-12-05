package com.janeluo.launcher.voice.tts;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.audio.AudioFocusHelper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 播报调度：句级切分 + 排队 + 三级引擎降级 + 打断（A7）。
 *
 * 切句用 {@code 。！？；!?;\n}；同时把超长句在逗号处二次切分，保证首句尽快出声
 * （LLM 流式输出时，第一个分句一完成就开始播，不必等整段回答）。
 *
 * 引擎顺序：TtsAdapter（原车讯飞）→ 系统 TTS 框架 → GWM → 系统默认；单个引擎报错只影响当前句，换下一个引擎重试；
 * 三者都不可用时通知调用方降级为纯文字气泡。
 */
public final class TtsPlayer {
    public interface Listener {
        void onSpeakStart(String sentence);
        /**
         * 句内播放进度（契约 §9 前端扩展）：charIndex 为当前句已播到的字符下标。
         * 优先来自系统 TTS 的 onRangeStart；不支持时用时长估算兜底。
         */
        default void onSentenceProgress(String sentence, int charIndex) { }
        void onAllDone();
        /** 全部引擎不可用（调用方应只显示文字）。 */
        void onUnavailable(String reason);
    }

    private static final long READY_WAIT_MS = 1600L;
    private static final int MAX_SENTENCE_CHARS = 42;

    private final AudioFocusHelper focus;
    private final List<TtsEngine> engines = new ArrayList<>();
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    private Listener listener;
    private boolean speaking;
    private boolean textOnly;
    private boolean stopped;
    /** 有句子因所有引擎失败被跳过（播报不完整，需要提示用户）。 */
    private boolean degraded;
    private long initAt;
    private int consumed;
    private float rate = 1.0f;
    /** 命令序号：跨线程投递的 feed/finish 在 stop/reset 之后不得再生效。 */
    private final java.util.concurrent.atomic.AtomicInteger commandSeq =
            new java.util.concurrent.atomic.AtomicInteger();

    public TtsPlayer(Context c, AudioFocusHelper focusHelper, float rate) {
        focus = focusHelper;
        this.rate = rate;
        // 实车原厂 TTS 走 SpeechHMI 的 TtsAdapterService（与 M键工具箱同一套 AIDL）
        engines.add(new TtsAdapterEngine());
        engines.add(new IflytekTtsEngine(c));
        engines.add(new GwmTtsEngine(c));
        engines.add(new SystemTtsEngine());
    }

    /** listener 代际：后调用的 setListener 永远覆盖先调用者，跨线程投递不会乱序。 */
    private final java.util.concurrent.atomic.AtomicInteger listenerSeq =
            new java.util.concurrent.atomic.AtomicInteger();

    public void setListener(Listener l) {
        final int v = listenerSeq.incrementAndGet();
        runOnMain(() -> {
            if (v == listenerSeq.get()) listener = l;
        });
    }

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else main.post(r);
    }

    public void setRate(float r) {
        rate = r;
        for (TtsEngine e : engines) {
            if (e instanceof SystemTtsEngine) ((SystemTtsEngine) e).setRate(r);
        }
    }

    public void init(Context c) {
        initAt = SystemClock.elapsedRealtime();
        for (TtsEngine e : engines) e.init(c);
    }

    public void release() {
        for (TtsEngine e : engines) e.release();
    }

    /** 是否有可用引擎（诊断/降级提示用）。 */
    public boolean anyReady() {
        for (TtsEngine e : engines) if (e.ready()) return true;
        return false;
    }

    public String engineSummary() {
        StringBuilder sb = new StringBuilder();
        for (TtsEngine e : engines) {
            if (sb.length() > 0) sb.append('/');
            sb.append(e.name()).append(e.ready() ? "✓" : "×");
        }
        return sb.toString();
    }

    /** 喂入"累计"的回答文本；线程无关，内部统一主线程执行。 */
    public void feed(String accumulated) {
        final int seq = commandSeq.get();
        runOnMain(() -> {
            if (seq != commandSeq.get()) return; // 已被 stop/reset 换代
            feedInternal(accumulated);
        });
    }

    private void feedInternal(String accumulated) {
        if (accumulated == null) return;
        if (textOnly) { consumed = accumulated.length(); return; }
        int len = accumulated.length();
        while (consumed < len) {
            int end = findSentenceEnd(accumulated, consumed);
            if (end < 0) return;
            String s = accumulated.substring(consumed, end + 1).trim();
            consumed = end + 1;
            enqueue(s);
        }
    }

    /** 回答结束：把剩余文本作为最后一句。 */
    public void finish(String accumulated) {
        final int seq = commandSeq.get();
        runOnMain(() -> {
            if (seq != commandSeq.get()) return;
            finishInternal(accumulated);
        });
    }

    private void finishInternal(String accumulated) {
        if (textOnly) { finishTextOnly(); return; }
        if (accumulated != null) {
            if (accumulated.length() > consumed) {
                enqueue(accumulated.substring(consumed).trim());
                consumed = accumulated.length();
            }
        }
        if (!speaking && queue.isEmpty()) notifyDone();
    }

    public void stop() {
        final int seq = commandSeq.incrementAndGet();
        runOnMain(() -> {
            if (seq != commandSeq.get()) return;
            stopInternal();
        });
    }

    private void stopInternal() {
        generation++; // 旧一代的 onDone/onError/onRange 一律作废
        stopped = true;
        queue.clear();
        stopProgress();
        for (TtsEngine e : engines) e.stop();
        speaking = false;
        focus.releaseTtsFocus();
        VoiceProbe.log("TTS", "已打断");
    }

    public void reset() {
        final int seq = commandSeq.incrementAndGet();
        runOnMain(() -> {
            if (seq != commandSeq.get()) return;
            resetInternal();
        });
    }

    private void resetInternal() {
        generation++; // 重置同样换代：上一轮迟到的回调不得进入新会话
        stopped = false;
        textOnly = false;
        degraded = false;
        consumed = 0;
        queue.clear();
        stopProgress();
    }

    /** 播报代际：每次 speak/stop/reset 递增，回调只接受当前代。 */
    private int generation;

    // ---------------- 内部 ----------------
    private void enqueue(String s) {
        if (s == null) return;
        String clean = s.replace("\n", " ").trim();
        if (clean.isEmpty()) return;
        while (clean.length() > MAX_SENTENCE_CHARS) {
            int cut = Math.max(clean.lastIndexOf('，', MAX_SENTENCE_CHARS),
                    clean.lastIndexOf(',', MAX_SENTENCE_CHARS));
            if (cut <= 4) cut = MAX_SENTENCE_CHARS - 1;
            queue.addLast(clean.substring(0, cut + 1));
            clean = clean.substring(cut + 1).trim();
        }
        if (!clean.isEmpty()) queue.addLast(clean);
        pump();
    }

    /** 找句末位置（支持中英文标点）。 */
    private static int findSentenceEnd(String text, int from) {
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '；' || c == '!' || c == '?'
                    || c == ';' || c == '\n') {
                return i;
            }
        }
        return -1;
    }

    private void pump() {
        if (stopped || speaking || queue.isEmpty()) return;
        final String sentence = queue.pollFirst();
        final List<TtsEngine> candidates = readyEngines();
        if (candidates.isEmpty()) {
            // 引擎可能还在初始化：等一小会儿，超时则整段降级为文字
            if (SystemClock.elapsedRealtime() - initAt < READY_WAIT_MS) {
                main.postDelayed(this::pump, 250L);
                return;
            }
            textOnly = true;
            queue.clear();
            VoiceProbe.log("TTS", "无可用引擎 -> 纯文字");
            notifyUnavailable("TTS 引擎不可用");
            return;
        }
        speaking = true;
        focus.requestTtsFocus();
        final int gen = ++generation;
        Listener l = listener;
        if (l != null) l.onSpeakStart(sentence);
        VoiceProbe.log("TTS", "播报 " + LogPrivacy.textHint("sentence", sentence));
        startProgress(sentence);

        speakWith(candidates, 0, sentence, gen);
    }

    private void speakWith(final List<TtsEngine> candidates, final int index,
                           final String sentence, final int gen) {
        if (stopped || gen != generation) { if (gen == generation) speaking = false; return; }
        if (index >= candidates.size()) {
            // 所有引擎都失败：跳过这句继续后面的，并在整段结束时提示"已降级为文字"
            VoiceProbe.log("TTS", "本句所有引擎失败，跳过（标记降级）");
            degraded = true;
            speaking = false;
            if (queue.isEmpty()) notifyDone();
            else pump();
            return;
        }
        final TtsEngine engine = candidates.get(index);
        engine.speak(sentence, new TtsEngine.Callback() {
            @Override public void onDone() {
                main.post(() -> {
                    if (stopped || gen != generation) return;
                    speaking = false;
                    stopProgress();
                    focus.releaseTtsFocus();
                    if (queue.isEmpty()) notifyDone();
                    else pump();
                });
            }

            @Override public void onError(String message) {
                main.post(() -> {
                    if (stopped || gen != generation) return;
                    VoiceProbe.log("TTS", engine.name() + " 失败: " + message);
                    speakWith(candidates, index + 1, sentence, gen);
                });
            }

            @Override public void onRange(int charStart, int charEnd) {
                main.post(() -> onRealRange(gen, charStart));
            }
        });
    }

    private List<TtsEngine> readyEngines() {
        List<TtsEngine> out = new ArrayList<>();
        for (TtsEngine e : engines) if (e.ready()) out.add(e);
        return out;
    }

    // ---------------- 句内进度（契约 §9：TTS 逐句高亮） ----------------

    private String progressSentence = "";
    private long progressStartMs;
    private int progressChar = -1;
    private boolean progressReal;

    private final Runnable progressTick = new Runnable() {
        @Override public void run() {
            if (!speaking || progressReal || progressSentence.isEmpty()) return;
            long elapsed = SystemClock.elapsedRealtime() - progressStartMs;
            // 中文约 5.2 字/秒（rate=1）；只是兜底估算，支持 onRangeStart 的引擎会覆盖它
            float msPerChar = 190f / Math.max(0.6f, rate);
            int idx = Math.min(progressSentence.length(), (int) (elapsed / msPerChar));
            emitProgress(idx);
            if (idx < progressSentence.length()) main.postDelayed(this, 90L);
        }
    };

    private void startProgress(String sentence) {
        main.removeCallbacks(progressTick);
        progressSentence = sentence == null ? "" : sentence;
        progressStartMs = SystemClock.elapsedRealtime();
        progressChar = -1;
        progressReal = false;
        emitProgress(0);
        if (!progressSentence.isEmpty()) main.postDelayed(progressTick, 90L);
    }

    private void onRealRange(int gen, int charStart) {
        if (gen != generation || !speaking || progressSentence.isEmpty()) return;
        progressReal = true;
        main.removeCallbacks(progressTick);
        emitProgress(Math.max(0, Math.min(progressSentence.length(), charStart)));
    }

    private void emitProgress(int index) {
        index = Math.max(progressChar, index); // 单调：迟到的低进度不许回退
        if (index == progressChar) return;
        progressChar = index;
        Listener l = listener;
        if (l == null || progressSentence.isEmpty()) return;
        l.onSentenceProgress(progressSentence, index);
    }

    private void stopProgress() {
        main.removeCallbacks(progressTick);
        progressSentence = "";
        progressChar = -1;
        progressReal = false;
    }

    private void notifyDone() {
        focus.releaseTtsFocus();
        Listener l = listener;
        if (l == null) return;
        if (degraded) l.onUnavailable("TTS 合成失败，已改为文字显示");
        else l.onAllDone();
    }

    private void notifyUnavailable(String reason) {
        focus.releaseTtsFocus();
        Listener l = listener;
        if (l != null) l.onUnavailable(reason);
    }

    private void finishTextOnly() {
        queue.clear();
        Listener l = listener;
        if (l != null) l.onAllDone();
    }
}

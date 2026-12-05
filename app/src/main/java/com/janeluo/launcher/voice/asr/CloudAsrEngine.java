package com.janeluo.launcher.voice.asr;

import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 云识别（L1 整句）：{@code POST {base}/audio/transcriptions}（multipart）。
 *
 * 只发 {@code model} + {@code file}（契约 v1.0 §2），解析 {@code text}/{@code data.text}。
 * 超时、重试、错误分类、单飞取消都在纯 Java 的 {@link AsrPipeline} 里，本类只负责：
 *  - 该识别任务独占的后台线程（避免与录音/LLM 抢线程）；
 *  - 回调切主线程；
 *  - 取消时丢弃排队中的任务（generation），避免会话结束后又发一次请求。
 */
public final class CloudAsrEngine implements AsrEngine {

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "voice-asr");
        t.setDaemon(true);
        return t;
    });
    private final AsrPipeline pipeline;
    /** 取消/新会话递增；排队中的旧任务据此直接退出。 */
    private volatile int generation;

    public CloudAsrEngine(final VoiceConfig cfg) {
        pipeline = new AsrPipeline(
                HttpAsrTransport::new,
                new AsrPipeline.Endpoint() {
                    @Override public String url() {
                        return cfg == null ? "" : cfg.asrBase() + "/audio/transcriptions";
                    }

                    @Override public String apiKey() {
                        return cfg == null ? "" : cfg.key();
                    }

                    @Override public String model() {
                        return cfg == null ? "" : cfg.asrModel();
                    }
                },
                new AsrRetryPolicy(),
                Thread::sleep,
                cmd -> main.post(cmd),
                VoiceProbe::log);
    }

    @Override public String name() { return "cloud"; }

    @Override public void recognize(byte[] wav, Callback cb) {
        // 新会话先中止旧请求，避免它在单线程队列里继续占着并排队
        generation++;
        pipeline.cancel();
        final int gen = generation;
        io.execute(() -> {
            if (gen != generation) return;
            pipeline.recognize(wav, cb);
        });
    }

    @Override public void cancel() {
        generation++;
        pipeline.cancel();
    }

    /** 诊断：当前是否有在途请求。 */
    public boolean isBusy() {
        return pipeline.isBusy();
    }
}

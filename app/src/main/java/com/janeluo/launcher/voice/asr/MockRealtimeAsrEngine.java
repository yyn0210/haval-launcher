package com.janeluo.launcher.voice.asr;

import com.janeluo.launcher.voice.net.MockRealtimeServer;

/**
 * 演示/自检用流式识别：复用 {@link OpenAiRealtimeAsrEngine} 的完整协议实现，
 * 只把地址指向本机 {@link MockRealtimeServer}，无需密钥与麦克风。
 */
public final class MockRealtimeAsrEngine implements StreamingAsrEngine {
    private final MockRealtimeServer server;
    private final OpenAiRealtimeAsrEngine delegate;

    public MockRealtimeAsrEngine(MockRealtimeServer server) {
        this.server = server;
        this.delegate = new OpenAiRealtimeAsrEngine(
                server == null ? "" : server.url(), "mock-transcribe", "zh", "");
    }

    @Override public String name() { return "mock-realtime"; }

    @Override public boolean isAvailable() {
        return server != null && server.running();
    }

    @Override public void start(Callback cb) { delegate.start(cb); }

    @Override public void push(byte[] pcm16le, int length) { delegate.push(pcm16le, length); }

    @Override public void finish() { delegate.finish(); }

    @Override public void cancel() { delegate.cancel(); }
}

package com.janeluo.launcher.voice.audio;

/**
 * record focus 的请求代际（F9 pending-grant）。
 *
 * AudioService 可能阻塞数秒才返回 grant；期间用户关闭/打断，必须在 grant 返回时
 * 发现请求已失效并立即放弃，而不是把焦点留在手里。纯 Java，便于单测。
 */
public final class RecordFocusGate {
    private final java.util.concurrent.atomic.AtomicInteger seq =
            new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean held;

    /** 发起一次异步/阻塞申请，返回本次请求号。 */
    public int begin() {
        held = false;
        return seq.incrementAndGet();
    }

    /**
     * grant 返回时调用：请求已失效（被 cancel / 新请求取代）返回 false，
     * 调用方必须立刻 abandon，不能置 held。
     */
    public boolean grant(int request) {
        synchronized (this) {
            if (request != seq.get()) return false;
            held = true;
            return true;
        }
    }

    /** 取消/释放：让在途 grant 失效，并清 held（幂等）。 */
    public void cancel() {
        seq.incrementAndGet();
        held = false;
    }

    public boolean holds() {
        return held;
    }
}

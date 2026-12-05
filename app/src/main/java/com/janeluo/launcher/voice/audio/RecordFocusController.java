package com.janeluo.launcher.voice.audio;

/**
 * record focus 的原子状态机（F9 交错窗口）。
 *
 * 把「grant 生效 + 记录持有」与「cancel + 释放」放进同一把锁：
 * grant 与 cancel 任意交错，都不存在「grant 已通过但 cancel 判定无归属」的窗口。
 * 纯 Java，便于用 latch 构造交错用例。
 */
public final class RecordFocusController {

    public interface Abandoner {
        void abandon();
    }

    public enum GrantResult {
        /** 当前请求拿到焦点。 */
        HELD,
        /** 当前请求被拒绝。 */
        DENIED,
        /** 请求已被 cancel/新请求取代；迟到的 grant 已 abandon，不得改动当前持有状态。 */
        STALE
    }

    private int seq;
    private boolean held;

    /** 发起一次申请，返回请求号。 */
    public synchronized int begin() {
        held = false;
        return ++seq;
    }

    /**
     * grant 返回时调用（与 {@link #release(Abandoner)} 同一把锁）：
     * 请求已失效则 abandon 本次 grant，并**保持当前持有状态不变**（不能清掉新请求的焦点）。
     */
    public synchronized GrantResult onGrant(int request, boolean granted, Abandoner abandoner) {
        if (request != seq) {
            if (granted && abandoner != null) abandoner.abandon();
            return GrantResult.STALE;
        }
        held = granted;
        return granted ? GrantResult.HELD : GrantResult.DENIED;
    }

    /** 取消/释放：让在途 grant 失效，并在仍持有时 abandon（幂等）。 */
    public synchronized boolean release(Abandoner abandoner) {
        seq++;
        boolean was = held;
        held = false;
        if (was && abandoner != null) abandoner.abandon();
        return was;
    }

    public synchronized boolean holds() {
        return held;
    }

    /** 该请求是否仍是当前请求（未被 cancel/新请求取代）。 */
    public synchronized boolean isCurrent(int request) {
        return request == seq;
    }
}

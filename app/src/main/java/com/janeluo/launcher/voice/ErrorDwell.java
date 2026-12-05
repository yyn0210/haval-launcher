package com.janeluo.launcher.voice;

/**
 * 错误态自动收起倒计时（设计基线 §7.5）。
 *
 * 规则：错误块默认停留 5s，但这是"无人操作"的上限，不是锁屏时间。
 * 任何唤醒 / 关闭 / 新指令 / 重试都必须立即调用 {@link #cancel()}，
 * 让错误态不阻塞下一次语音。纯 Java，便于单测。
 */
public final class ErrorDwell {
    /** 设计基线：错误块停留 5s。 */
    public static final long DURATION_MS = 5000L;

    private long shownAt;
    private boolean active;

    /** 错误态展示时调用（可重复调用，刷新起点）。 */
    public void start(long nowMs) {
        shownAt = nowMs;
        active = true;
    }

    /** 用户动作打断：倒计时作废，之后到点也不会再自动收起。 */
    public void cancel() {
        active = false;
    }

    public boolean active() {
        return active;
    }

    public long shownAt() {
        return shownAt;
    }

    /** 只有仍处于活动状态且满 5s，才允许自动收起。 */
    public boolean shouldDismiss(long nowMs) {
        return active && nowMs - shownAt >= DURATION_MS;
    }
}

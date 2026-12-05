package com.janeluo.launcher.voice.audio;

/**
 * 录音焦点归属（F9）：只允许当前代释放自己申请的 record focus。
 *
 * cancel / 旧线程退出 / 新会话启动会交错；用归属代际避免旧线程误释放新会话的焦点。
 * 纯 Java，便于单测。
 */
public final class FocusOwnership {
    private volatile int owner;

    public void acquire(int gen) {
        owner = gen;
    }

    /** 仅当焦点仍属于该代时释放并返回 true；重复释放或代际不符返回 false。 */
    public boolean releaseIfOwned(int gen) {
        if (owner == 0 || owner != gen) return false;
        owner = 0;
        return true;
    }

    public boolean ownedBy(int gen) {
        return owner == gen && owner != 0;
    }

    public int owner() {
        return owner;
    }
}

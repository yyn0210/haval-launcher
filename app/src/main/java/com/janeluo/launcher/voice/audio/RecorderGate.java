package com.janeluo.launcher.voice.audio;

/**
 * 录音代际闸门（E1）：区分「取消」与「提交」两种停止语义。
 *
 * - start() 开新一轮并递增代际；
 * - cancel() 递增代际，旧线程的 onFinished/onFailure 全部作废；
 * - submit()（stopForSubmit）不递增，允许当前代正常产出 onFinished 去识别；
 * - accepts(gen) 是旧线程回调唯一放行条件。
 *
 * 纯 Java，便于单测；线程之间用 volatile 保证可见性。
 */
public final class RecorderGate {
    private volatile int generation;

    /** 开新一轮，返回本轮代号。 */
    public int start() {
        return ++generation;
    }

    /** 取消：当前轮及更早的回调全部作废。 */
    public void cancel() {
        generation++;
    }

    /**
     * 提交识别：不换代，当前代的 onFinished 仍然有效。
     * 语义上与 cancel 不同，故单独成方法而不是参数开关。
     */
    public void submit() {
        // intentionally no generation change
    }

    public boolean accepts(int gen) {
        return gen == generation;
    }

    public int current() {
        return generation;
    }
}

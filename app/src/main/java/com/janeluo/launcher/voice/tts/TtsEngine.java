package com.janeluo.launcher.voice.tts;

import android.content.Context;

/** 播报引擎接口：一次一句，回调在主线程。 */
public interface TtsEngine {
    interface Callback {
        void onDone();
        void onError(String message);

        /**
         * 句内播放进度（可选）：charStart 为当前句中的字符下标。
         * 只有支持 {@code UtteranceProgressListener#onRangeStart} 的引擎会回调；
         * 其它引擎由 {@link TtsPlayer} 用估算进度兜底。
         */
        default void onRange(int charStart, int charEnd) { }
    }

    /** 引擎名（诊断显示）。 */
    String name();

    /** 初始化（异步）；ready() 变为 true 后可用。 */
    void init(Context c);

    boolean ready();

    void speak(String text, Callback cb);

    void stop();

    void release();
}

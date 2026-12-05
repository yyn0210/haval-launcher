package com.janeluo.launcher.voice.asr;

import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 演示/自检识别（A5）：不访问网络与麦克风，按预设文本返回，用于无 key / 无麦克风环境跑通链路。
 *
 * 预设可由设置页或调试广播 {@code com.janeluo.launcher.action.VOICE_MOCK_TEXT} 指定；
 * 未指定时在一组高频指令里轮换，保证连续演示不会重复同一句。
 */
public final class MockAsrEngine implements AsrEngine {
    private static final String[] ROTATION = {
            "打开空调", "下一首", "回家", "胎压多少", "今天天气怎么样", "导航去天安门"
    };
    private static volatile String sPreset = "";
    private static int sIndex = 0;

    private final Handler main = new Handler(Looper.getMainLooper());

    public static void setPreset(String text) {
        sPreset = text == null ? "" : text.trim();
        VoiceProbe.log("ASR", "演示预设 " + LogPrivacy.textHint("text", sPreset));
    }

    public static String preset() { return sPreset; }

    @Override public String name() { return "mock"; }

    @Override public void recognize(byte[] wav, Callback cb) {
        String text = sPreset;
        if (text.isEmpty()) {
            text = ROTATION[Math.abs(sIndex++) % ROTATION.length];
        }
        final String t = text;
        main.postDelayed(() -> {
            VoiceProbe.log("ASR", "演示识别结果 " + LogPrivacy.textHint("text", t));
            cb.onResult(t);
        }, 500L);
    }

    @Override public void cancel() { }
}

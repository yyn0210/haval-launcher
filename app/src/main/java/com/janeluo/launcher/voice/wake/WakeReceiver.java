package com.janeluo.launcher.voice.wake;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import com.janeluo.launcher.voice.VoiceAssistant;
import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 原车唤醒广播的清单接收器（通道⑤）：进程已存在但 LauncherService 尚未跑起来时也能收到唤醒。
 *
 * 同时承载调试入口（A3/A4 的可脚本化证据）：
 *  - {@code com.janeluo.launcher.action.VOICE_WAKE} 模拟任意通道唤醒（extra: source）
 *  - {@code com.janeluo.launcher.action.VOICE_MOCK_TEXT} 设置演示识别文本
 */
public final class WakeReceiver extends BroadcastReceiver {
    public static final String ACTION_WAKE = "com.janeluo.launcher.action.VOICE_WAKE";
    public static final String ACTION_MOCK_TEXT = "com.janeluo.launcher.action.VOICE_MOCK_TEXT";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        VoiceAssistant va = VoiceAssistant.get();
        va.init(context);
        va.start();

        if (ACTION_MOCK_TEXT.equals(action)) {
            String text = intent.getStringExtra("text");
            com.janeluo.launcher.voice.asr.MockAsrEngine.setPreset(text);
            return;
        }
        if (ACTION_WAKE.equals(action)) {
            int source = intent.getIntExtra("source", WakeManager.SOURCE_DEBUG);
            String detail = intent.getStringExtra("detail");
            VoiceProbe.log("调试", "模拟唤醒 source=" + source + " detail=" + detail);
            WakeManager.get().wake(source, detail == null ? "debug broadcast" : detail);
            return;
        }
        if (StockWakeBridge.ACTION_WAKEUP.equals(action)) {
            // 通道开关关闭时清单接收器也必须忽略（A4：六条通道可单独启停）
            if (!HardKeyChannel.enabled(new com.janeluo.launcher.voice.VoiceConfig(context),
                    HardKeyChannel.STOCK_WAKE_BROADCAST)) {
                VoiceProbe.log("通道⑤ 原车唤醒", "通道已关闭，忽略广播");
                return;
            }
            Bundle b = intent.getExtras();
            String extras = b == null ? "extras=null" : b.keySet().toString();
            VoiceProbe.channel("通道⑤ WAKEUP_PROPERTY", extras, "清单接收器");
            WakeManager.get().wake(WakeManager.SOURCE_STOCK_WAKE, "清单接收器 " + extras);
        }
    }
}

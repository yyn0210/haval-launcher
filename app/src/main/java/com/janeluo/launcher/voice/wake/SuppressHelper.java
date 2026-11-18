package com.janeluo.launcher.voice.wake;

import android.content.Context;
import android.content.Intent;

import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 「抑制原车语音」的落地点：用户显式开启后，接管方向盘 VR 键归属（④），
 * 并在原车唤醒事件（⑤⑥）到达时尽力关闭原车语音自己的界面。
 *
 * 边界说明（诚实实现）：原车 SpeechHMI 的浮层由它自己的服务管理，
 * 我们无法从进程外强制停止它；这里只发送系统级"关闭自定义浮层/系统对话框"广播
 * （原车桌面与语音都监听这两个 action），并把结果写进诊断。默认关闭，随时可回滚。
 */
public final class SuppressHelper {
    private SuppressHelper() {}

    public static void dismissStockUi(Context ctx) {
        if (ctx == null) return;
        try {
            ctx.sendBroadcast(new Intent("com.gwm.intent.action.CLOSE_CUSTOM_VIEW")
                    .setPackage("com.iflytek.cutefly.speechclient.hmi"));
            VoiceProbe.log("抑制", "已请求关闭原车语音浮层（CLOSE_CUSTOM_VIEW）");
        } catch (Throwable t) {
            VoiceProbe.log("抑制", "关闭原车语音浮层失败: " + t);
        }
        try {
            ctx.sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
        } catch (Throwable ignored) {}
    }
}

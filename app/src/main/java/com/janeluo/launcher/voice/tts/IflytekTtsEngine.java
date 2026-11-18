package com.janeluo.launcher.voice.tts;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.speech.tts.TextToSpeech;

import java.util.List;

/**
 * 讯飞播报引擎（首选）：车机原厂 TTS 就是讯飞，音色与原车语音一致。
 *
 * 通过系统 TTS 框架按包名路由（action=android.intent.action.TTS_SERVICE），
 * 未安装讯飞引擎时本引擎直接判不可用，降级到 GWM / 系统默认。
 */
public final class IflytekTtsEngine extends SystemTtsEngine {
    public IflytekTtsEngine(Context c) {
        super(findEngine(c, "iflytek"), "iflytek");
        if (findEngine(c, "iflytek") == null) unavailable = true;
    }

    private static String findEngine(Context c, String keyword) {
        try {
            Intent i = new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE);
            List<ResolveInfo> list = c.getPackageManager().queryIntentServices(i, 0);
            if (list == null) return null;
            for (ResolveInfo ri : list) {
                if (ri.serviceInfo == null || ri.serviceInfo.packageName == null) continue;
                String pkg = ri.serviceInfo.packageName.toLowerCase();
                if (pkg.contains(keyword)) return ri.serviceInfo.packageName;
            }
        } catch (Throwable ignored) {}
        return null;
    }
}

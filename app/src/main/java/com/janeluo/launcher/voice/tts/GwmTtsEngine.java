package com.janeluo.launcher.voice.tts;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.speech.tts.TextToSpeech;

import java.util.List;

/**
 * GWM 自带播报引擎（次选）：部分批次车机的 TTS 由 com.gwm.* 提供，
 * 讯飞引擎缺失时用它，仍保持原厂音色。
 */
public final class GwmTtsEngine extends SystemTtsEngine {
    public GwmTtsEngine(Context c) {
        super(findEngine(c), "gwm");
        if (findEngine(c) == null) unavailable = true;
    }

    private static String findEngine(Context c) {
        try {
            Intent i = new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE);
            List<ResolveInfo> list = c.getPackageManager().queryIntentServices(i, 0);
            if (list == null) return null;
            for (ResolveInfo ri : list) {
                if (ri.serviceInfo == null || ri.serviceInfo.packageName == null) continue;
                String pkg = ri.serviceInfo.packageName.toLowerCase();
                if (pkg.contains("iflytek")) continue;
                if (pkg.startsWith("com.gwm") || pkg.contains(".gdc.")) return ri.serviceInfo.packageName;
            }
        } catch (Throwable ignored) {}
        return null;
    }
}

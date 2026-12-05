package com.janeluo.launcher.voice.wake;

import android.content.Context;
import android.provider.Settings;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 唤醒词设置（A12）：以 {@link Settings.System} 为唯一权威存储，只做读写代理，不另存副本。
 *
 * 键名来自 GwmSetting（com.gwmv3.setting）反编译实证：
 *  - {@code def_vr_custom_wake_up_word}  String，自定义唤醒词（Settings.System.putString）
 *  - {@code def_vr_hello_wakeup_enable}  Int，"你好，哈弗" 预置开关
 *  - {@code def_vr_one_shot_enable}      Int，一句话唤醒
 *  - {@code def_vr_keep_awake_duration}  Int，唤醒后保持时长
 *  - {@code def_vr_owner_name_customize} String，称呼自定义
 * 原车语音设置页与本页读写同一份数据，因此双向一致；不写副本避免两处打架。
 */
public final class WakeWordSettings {
    public static final String K_CUSTOM_WORD = "def_vr_custom_wake_up_word";
    public static final String K_HELLO_ENABLE = "def_vr_hello_wakeup_enable";
    public static final String K_ONE_SHOT = "def_vr_one_shot_enable";
    public static final String K_KEEP_AWAKE = "def_vr_keep_awake_duration";
    public static final String K_OWNER_NAME = "def_vr_owner_name_customize";
    public static final String K_SPEAKER_POSITION = "def_vr_speaker_position_mode";

    /** 预置唤醒词（原车 IVW 引擎内置词表；没有独立键，统一落到自定义词 + hello 开关）。 */
    public static final String[] PRESETS = {"你好，哈弗", "大狗大狗", "坦克坦克", "腾讯唤醒词"};
    public static final String DEFAULT_HELLO = "你好，哈弗";

    private final Context ctx;

    public WakeWordSettings(Context c) { ctx = c.getApplicationContext(); }

    /** 当前生效的唤醒词：hello 预置开关优先，否则取自定义词。 */
    public String currentWord() {
        try {
            int hello = Settings.System.getInt(ctx.getContentResolver(), K_HELLO_ENABLE, 0);
            if (hello == 1) {
                String custom = Settings.System.getString(ctx.getContentResolver(), K_CUSTOM_WORD);
                // hello 打开时若自定义词仍是非默认词，界面按自定义词展示更符合用户预期
                if (custom != null && !custom.trim().isEmpty() && !DEFAULT_HELLO.equals(custom.trim())) {
                    return custom.trim();
                }
                return DEFAULT_HELLO;
            }
            String custom = Settings.System.getString(ctx.getContentResolver(), K_CUSTOM_WORD);
            if (custom != null && !custom.trim().isEmpty()) return custom.trim();
        } catch (Throwable t) {
            VoiceProbe.log("唤醒词", "读取失败: " + t);
        }
        return DEFAULT_HELLO;
    }

    public boolean helloEnabled() {
        try {
            return Settings.System.getInt(ctx.getContentResolver(), K_HELLO_ENABLE, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean oneShotEnabled() {
        try {
            return Settings.System.getInt(ctx.getContentResolver(), K_ONE_SHOT, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 保存唤醒词。写入后立即回读校验，不一致即视为失败并返回 false（调用方提示用户）。
     * hello 预置命中默认词时同时把 hello 开关置 1，保证原车设置页显示同一状态。
     */
    public boolean save(String word) {
        if (word == null || word.trim().isEmpty()) return false;
        String w = word.trim();
        // 先记录原值：任一键写失败时回滚，避免只改了一半（A12：不改坏原值）
        String oldCustom = readCustomRaw();
        int oldHello = safeGetInt(K_HELLO_ENABLE);

        boolean okCustom = putString(K_CUSTOM_WORD, w);
        boolean okHello = putInt(K_HELLO_ENABLE, DEFAULT_HELLO.equals(w) ? 1 : 0);
        boolean readBack = w.equals(readCustomRaw());
        boolean ok = okCustom && okHello && readBack;
        if (!ok) {
            putString(K_CUSTOM_WORD, oldCustom);
            putInt(K_HELLO_ENABLE, oldHello < 0 ? 0 : oldHello);
            VoiceProbe.log("唤醒词", "保存失败，已回滚原值 " + LogPrivacy.textHint("custom", oldCustom)
                    + " hello=" + oldHello);
        }
        VoiceProbe.log("唤醒词", "保存 " + LogPrivacy.textHint("text", w) + " ok=" + ok
                + " (custom=" + okCustom + " hello=" + okHello + " readBack=" + readBack + ")");
        return ok;
    }

    /** 直接写 hello 预置（切换"你好，哈弗"预设）。 */
    public boolean enableHelloPreset(boolean on) {
        boolean ok = putInt(K_HELLO_ENABLE, on ? 1 : 0);
        if (on) putString(K_CUSTOM_WORD, "");
        VoiceProbe.log("唤醒词", "hello 预置 =" + on + " ok=" + ok);
        return ok;
    }

    public boolean setOneShot(boolean on) { return putInt(K_ONE_SHOT, on ? 1 : 0); }

    public boolean setKeepAwakeSeconds(int seconds) {
        return putInt(K_KEEP_AWAKE, Math.max(0, seconds));
    }

    /** 自定义称呼（"叫我老王"这类），原车设置页同键。 */
    public boolean setOwnerName(String name) {
        return putString(K_OWNER_NAME, name == null ? "" : name.trim());
    }

    public String ownerName() {
        try {
            String s = Settings.System.getString(ctx.getContentResolver(), K_OWNER_NAME);
            return s == null ? "" : s;
        } catch (Throwable t) {
            return "";
        }
    }

    public int keepAwakeSeconds() {
        try {
            return Settings.System.getInt(ctx.getContentResolver(), K_KEEP_AWAKE, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 供诊断展示的全部键值。 */
    public String describe() {
        return "custom=" + safeGetString(K_CUSTOM_WORD)
                + " hello=" + safeGetInt(K_HELLO_ENABLE)
                + " oneShot=" + safeGetInt(K_ONE_SHOT)
                + " keepAwake=" + safeGetInt(K_KEEP_AWAKE)
                + " owner=" + safeGetString(K_OWNER_NAME)
                + " speakerPos=" + safeGetInt(K_SPEAKER_POSITION);
    }

    private String readCustomRaw() {
        try {
            String s = Settings.System.getString(ctx.getContentResolver(), K_CUSTOM_WORD);
            return s == null ? "" : s.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private boolean putString(String key, String value) {
        try {
            return Settings.System.putString(ctx.getContentResolver(), key, value == null ? "" : value);
        } catch (Throwable t) {
            VoiceProbe.log("唤醒词", "putString " + key + " 失败: " + t);
            return false;
        }
    }

    private boolean putInt(String key, int value) {
        try {
            return Settings.System.putInt(ctx.getContentResolver(), key, value);
        } catch (Throwable t) {
            VoiceProbe.log("唤醒词", "putInt " + key + " 失败: " + t);
            return false;
        }
    }

    private String safeGetString(String key) {
        try {
            String s = Settings.System.getString(ctx.getContentResolver(), key);
            return s == null ? "" : s;
        } catch (Throwable t) {
            return "?";
        }
    }

    private int safeGetInt(String key) {
        try {
            return Settings.System.getInt(ctx.getContentResolver(), key, 0);
        } catch (Throwable t) {
            return -1;
        }
    }
}

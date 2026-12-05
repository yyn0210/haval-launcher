package com.janeluo.launcher.voice.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;

import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 音频焦点：录音独占、播报瞬时并让媒体 duck。
 *
 * 录音前先拿焦点（对照原车 AudioRecognition 的 RECORDFOCUS_GAIN/LOSS 语义）：
 * 拿不到也继续录音，但把争抢风险写进诊断；会话结束必须释放。
 */
public final class AudioFocusHelper {
    private final AudioManager am;
    private AudioFocusRequest ttsRequest;
    private AudioManager.OnAudioFocusChangeListener focusListener;
    private volatile boolean recordFocus;
    private boolean ttsFocus;
    /** record focus 的原子状态机：grant 与 cancel 同一把锁，杜绝 check-then-act 窗口。 */
    private final RecordFocusController recordCtl = new RecordFocusController();
    private final RecordFocusController.Abandoner recordAbandoner;

    public AudioFocusHelper(Context c) {
        am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        recordAbandoner = () -> {
            try { if (am != null) am.abandonAudioFocus(focusListener()); } catch (Throwable ignored) {}
        };
    }

    /** 录音焦点：EXCLUSIVE + TRANSIENT，避免与原车语音同时抓麦。 */
    /**
     * 实车（GWM-V3）的 AudioService 在 VR 场景下会同步等待车机策略约 6s 才返回"未授予"：
     * 放在主线程会冻结 UI、放在录音线程会让麦克风晚 6s 才开。这里改为后台并行申请，
     * 录音立即开始——仍然"先申请"，只是不阻塞（失败照旧记录争抢风险）。
     */
    public void requestRecordFocusAsync() {
        if (am == null) return;
        java.util.concurrent.Executors.newSingleThreadExecutor().execute(this::requestRecordFocus);
    }

    public boolean requestRecordFocus() {
        if (am == null) return false;
        final int req = recordCtl.begin();
        boolean granted = false;
        try {
            int r = am.requestAudioFocus(focusListener(), AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE);
            granted = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Throwable t) {
            VoiceProbe.log("音频焦点", "申请录音焦点异常: " + t);
        }
        // grant-生效与 cancel 在同一把锁内完成：不存在「grant 已通过但 cancel 判定无归属」的窗口
        synchronized (recordCtl) {
            boolean held = recordCtl.onGrant(req, granted, recordAbandoner);
            recordFocus = held;
            if (!held) {
                if (!recordCtl.isCurrent(req)) {
                    VoiceProbe.log("音频焦点", "录音焦点请求已失效，grant 后立即放弃");
                } else {
                    VoiceProbe.log("音频焦点", "录音焦点未授予（存在争抢风险，继续录音）");
                }
                return false;
            }
        }
        return true;
    }

    public void releaseRecordFocus() {
        synchronized (recordCtl) {
            recordCtl.release(am == null ? null : recordAbandoner);
            recordFocus = recordCtl.holds();
        }
    }

    /** 播报焦点：TRANSIENT_MAY_DUCK，媒体自动降音量，播报结束恢复。 */
    public boolean requestTtsFocus() {
        if (am == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build();
                ttsRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener(focusListener())
                        .setWillPauseWhenDucked(false)
                        .build();
                ttsFocus = am.requestAudioFocus(ttsRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            } else {
                ttsFocus = am.requestAudioFocus(focusListener(), AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
        } catch (Throwable t) {
            ttsFocus = false;
            VoiceProbe.log("音频焦点", "申请播报焦点异常: " + t);
        }
        return ttsFocus;
    }

    public void releaseTtsFocus() {
        if (am == null || !ttsFocus) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && ttsRequest != null) {
                am.abandonAudioFocusRequest(ttsRequest);
            } else {
                am.abandonAudioFocus(focusListener());
            }
        } catch (Throwable ignored) {}
        ttsFocus = false;
    }

    private AudioManager.OnAudioFocusChangeListener focusListener() {
        if (focusListener == null) {
            focusListener = change -> VoiceProbe.log("音频焦点", "change=" + change);
        }
        return focusListener;
    }
}

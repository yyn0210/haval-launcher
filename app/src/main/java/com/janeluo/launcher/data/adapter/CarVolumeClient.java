package com.janeluo.launcher.data.adapter;

import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;

import com.janeluo.launcher.util.L;

/**
 * 控制中心音量通道（2026-11-17）。
 *
 * 实车（v3aptiv）的媒体音量由 CarAudioService 的音量组管理：库存
 * VehicleV3Actor.getGroupVolume/setGroupVolume → AptivCarAudio → CarAudioManager。
 * 普通 AudioManager.setStreamVolume(STREAM_MUSIC) 只改软件流音量，功放不跟随，
 * 表现为「滑杆动了但声音没变」，因此优先走音量组，无 aptiv/无 CarAudioManager
 * （模拟器、其他车机）时才回退到 STREAM_MUSIC。
 */
public final class CarVolumeClient {
    private static final long RANGE_CACHE_MS = 10000;

    private final AudioManager am;
    private final AptivFunctionClient aptiv = AptivFunctionClient.get();

    /** 音量组读/写抛过异常（权限/未连接）后本进程内不再尝试 */
    private boolean groupBroken;
    /** 音量组范围缓存（binder 调用不便宜，拖动时不要每步都查） */
    private int cachedMin, cachedMax = -1;
    private long rangeAt;
    /** 最近一次下发的索引，拖动时避免同一档位重复写 */
    private int lastIndex = Integer.MIN_VALUE;
    /** 最近一次读到的百分比：音量组瞬时读失败时不要串到流音量 */
    private int lastPct = -1;
    private boolean loggedGroup;
    private boolean loggedFallback;

    public CarVolumeClient(Context c) {
        am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    }

    /** 是否正在使用车机音量组（true=真实功放音量）。 */
    public boolean groupChannel() {
        if (groupBroken) return false;
        if (cachedMax > 0 && SystemClock.uptimeMillis() - rangeAt < RANGE_CACHE_MS) {
            return true;
        }
        if (!aptiv.carVolumeAvailable()) return false;
        int max = aptiv.carVolumeMax();
        int min = Math.max(0, aptiv.carVolumeMin());
        if (max <= 0 || max <= min) return false;
        cachedMax = max;
        cachedMin = min;
        rangeAt = SystemClock.uptimeMillis();
        return true;
    }

    public int readPct() {
        if (groupChannel()) {
            int idx = aptiv.carVolumeIndex();
            if (idx != Integer.MIN_VALUE && idx >= 0 && idx <= cachedMax) {
                if (!loggedGroup) {
                    loggedGroup = true;
                    L.i("cc volume: car audio group, index 0.." + cachedMax);
                }
                lastIndex = idx;
                lastPct = pctOf(idx, cachedMin, cachedMax);
                return lastPct;
            }
            // 音量组瞬时读失败：用最近一次值，别把流音量（可能恒为 0）当车机音量
            if (lastPct >= 0) return lastPct;
        }
        if (!loggedFallback) {
            loggedFallback = true;
            L.i("cc volume: AudioManager STREAM_MUSIC fallback");
        }
        lastPct = streamPct(readStream());
        return lastPct;
    }

    public void writePct(int pct) {
        int p = Math.max(0, Math.min(100, pct));
        if (groupChannel()) {
            int idx = indexOf(p, cachedMin, cachedMax);
            if (idx == lastIndex) return;
            if (aptiv.setCarVolumeIndex(idx)) {
                lastIndex = idx;
                return;
            }
            groupBroken = true;
            L.w("cc volume: car audio group write failed, fall back to stream");
        }
        lastIndex = Integer.MIN_VALUE;
        writeStream(streamIndexOf(p));
    }

    // ---------------- 流音量兜底 ----------------

    private int readStream() {
        if (am == null) return 0;
        try {
            return am.getStreamVolume(AudioManager.STREAM_MUSIC);
        } catch (Throwable t) {
            return 0;
        }
    }

    private int streamMax() {
        if (am == null) return 0;
        try {
            return Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        } catch (Throwable t) {
            return 0;
        }
    }

    private int streamPct(int index) {
        int max = streamMax();
        return max > 0 ? Math.max(0, Math.min(100, Math.round(index * 100f / max))) : 0;
    }

    private int streamIndexOf(int pct) {
        int max = streamMax();
        return max > 0 ? Math.round(pct * max / 100f) : 0;
    }

    private void writeStream(int index) {
        if (am == null) return;
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0);
        } catch (Throwable t) {
            L.w("cc volume: stream write failed: " + t);
        }
    }

    // ---------------- 百分比换算 ----------------

    private static int pctOf(int index, int min, int max) {
        if (max <= min) return 0;
        return Math.max(0, Math.min(100,
                Math.round((index - min) * 100f / (max - min))));
    }

    private static int indexOf(int pct, int min, int max) {
        if (max <= min) return min;
        return min + Math.round(pct * (max - min) / 100f);
    }
}

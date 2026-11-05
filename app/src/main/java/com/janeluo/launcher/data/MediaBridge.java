package com.janeluo.launcher.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.util.L;

import java.util.ArrayList;
import java.util.List;

/**
 * 媒体桥：WidgetMediaManager 语义（type=1，MED-02~05）。
 * 真实路径：MultiMediaManager 反射探测（uses-library aptiv.core 缺席时跳过）→
 * MediaSessionManager 兜底（MEDIA_CONTENT_CONTROL）→ 演示数据源。
 * 控制 setValue 语义：5 play / 6 pause / 7 pre / 8 next / 10 setProgress / 17 setMediaSource / 0 startMediaApp。
 * 数据回调 key：20 媒体信息 / 21 播放态 / 23 进度 / 26 音源列表 / 28 歌词。
 */
public class MediaBridge {
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    protected volatile boolean demo;
    private volatile boolean started;
    /** MultiMediaManager 反射实例（真实车机可用时） */
    protected Object mmManager;
    protected MediaSessionFallback sessionFallback;

    // 演示曲目
    private static final String[][] DEMO_TRACKS = {
            {"起风了", "买辣椒也用券", "起风了"},
            {"成都", "赵雷", "无法长大"},
            {"光年之外", "G.E.M. 邓紫棋", "光年之外"},
            {"平凡之路", "朴树", "猎户星座"},
    };
    private int trackIdx;
    private final long demoDuration = 252_000L;
    private boolean demoTickOn;

    public MediaBridge(Context c) {
        ctx = c.getApplicationContext();
        sessionFallback = new MediaSessionFallback();
    }

    public void start() {
        if (started) return;
        started = true;
        probeMultiMediaManager();
        sessionFallback.init(ctx, this::applySessionState);
    }

    /** 反射探测 com.gwmv3.multimedia.MultiMediaManager（MED-11） */
    private void probeMultiMediaManager() {
        try {
            Class<?> cls = Class.forName("com.gwmv3.multimedia.MultiMediaManager");
            Object inst = cls.getMethod("getInstance").invoke(null);
            mmManager = inst;
            L.i("MultiMediaManager present — APTIV media path");
        } catch (Throwable t) {
            mmManager = null;
            L.i("MultiMediaManager absent — fallback MediaSession/demo");
        }
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) fillDemo();
    }

    public boolean realAvailable() { return mmManager != null || sessionFallback.hasActiveSession(); }

    // ================= 演示路径 =================

    private void fillDemo() {
        MediaState s = DataHub.get().media;
        s.hasData = true;
        s.playing = true;
        s.name = DEMO_TRACKS[trackIdx][0];
        s.singer = DEMO_TRACKS[trackIdx][1];
        s.album = DEMO_TRACKS[trackIdx][2];
        s.sourceType = 3; // BT 音乐
        s.sourceName = "蓝牙音乐";
        s.sourcePkg = "com.android.bluetooth";
        s.duration = demoDuration;
        s.progress = 61_000L;
        s.lrcLine = "我曾难自拔于世界之大";
        s.isRadio = false;
        s.sources.clear();
        String[][] srcs = {{"USB 音乐", "0"}, {"FM 收音机", "1"}, {"蓝牙音乐", "3"}, {"在线电台", "4"}, {"QQ音乐", "9"}};
        for (String[] x : srcs) {
            MediaState.MediaSource ms = new MediaState.MediaSource();
            ms.name = x[0]; ms.mediaType = Integer.parseInt(x[1]); ms.pkg = "demo";
            s.sources.add(ms);
        }
        startTick();
        push(20, null);
    }

    private void startTick() {
        if (demoTickOn) return;
        demoTickOn = true;
        main.postDelayed(new Runnable() {
            @Override public void run() {
                MediaState s = DataHub.get().media;
                if (!demoTickOn || !demo) { demoTickOn = false; return; }
                if (s.playing) {
                    s.progress += 1000;
                    if (s.progress >= s.duration) next();
                    else push(23, null);
                }
                main.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void push(int mediaKey, Object data) { EventCenter.sendEvent(mediaKey, data); }

    // ================= 控制面（setValue 语义） =================

    public void play() {
        MediaState s = DataHub.get().media;
        if (demo) { s.playing = true; push(21, null); return; }
        sessionFallback.play();
        invokeMM("play");
    }

    public void pause() {
        MediaState s = DataHub.get().media;
        if (demo) { s.playing = false; push(21, null); return; }
        sessionFallback.pause();
        invokeMM("pause");
    }

    public void toggle() { if (DataHub.get().media.playing) pause(); else play(); }

    public void next() {
        if (demo) { trackIdx = (trackIdx + 1) % DEMO_TRACKS.length; fillDemo(); push(21, null); return; }
        sessionFallback.next();
        invokeMM("next");
    }

    public void previous() {
        if (demo) { trackIdx = (trackIdx + DEMO_TRACKS.length - 1) % DEMO_TRACKS.length; fillDemo(); push(21, null); return; }
        sessionFallback.previous();
        invokeMM("previous");
    }

    /** 进度拖动（setValue(1,10,progress)） */
    public void seekTo(long ms) {
        MediaState s = DataHub.get().media;
        s.progress = Math.max(0, Math.min(s.duration, ms));
        push(23, null);
        if (demo) return;
        sessionFallback.seekTo(ms);
        try { if (mmManager != null) mmManager.getClass().getMethod("seekTo", long.class).invoke(mmManager, ms); } catch (Throwable ignored) {}
    }

    /** 切换音源（setValue(1,17,Pair)） */
    public void setSource(int index) {
        MediaState s = DataHub.get().media;
        if (index < 0 || index >= s.sources.size()) return;
        MediaState.MediaSource ms = s.sources.get(index);
        s.sourceType = ms.mediaType;
        s.sourceName = ms.name;
        s.sourcePkg = ms.pkg;
        push(26, null);
        if (!demo) {
            // MED-17 直接拉起音源语义
            try {
                if (mmManager != null) mmManager.getClass().getMethod("play", int.class).invoke(mmManager, ms.mediaType);
            } catch (Throwable ignored) {}
        }
    }

    /** 点封面拉起音乐 App（setValue(1,0) startMediaApp） */
    public void startMediaApp(Context host) {
        try {
            IntentShim.launchPackage(host, "com.gwm.android.media", "音乐");
        } catch (Throwable t) {
            L.e("startMediaApp", t);
        }
    }

    public void requestSourceList() {
        if (demo) { push(26, null); return; }
        try {
            if (mmManager != null) {
                Object list = mmManager.getClass().getMethod("getSourceList").invoke(mmManager);
                List<MediaState.MediaSource> out = new ArrayList<>();
                if (list instanceof List) {
                    for (Object o : (List<?>) list) {
                        MediaState.MediaSource ms = new MediaState.MediaSource();
                        ms.name = String.valueOf(o);
                        out.add(ms);
                    }
                }
                DataHub.get().media.sources = out;
                push(26, null);
            }
        } catch (Throwable t) {
            L.e("getSourceList", t);
        }
    }

    private void invokeMM(String method) {
        if (mmManager == null) return;
        try {
            mmManager.getClass().getMethod(method).invoke(mmManager);
        } catch (Throwable ignored) {}
    }

    /** MediaSession 兜底状态回调（onActiveSessionsChanged） */
    private void applySessionState(String title, String artist, long duration, long position, boolean playing) {
        if (demo || mmManager != null) return; // 真实链路优先
        MediaState s = DataHub.get().media;
        s.hasData = true;
        s.name = title != null ? title : "";
        s.singer = artist != null ? artist : "";
        s.duration = duration;
        s.progress = position;
        if (s.playing != playing) { s.playing = playing; push(21, null); }
        push(20, null);
        push(23, null);
    }

    private static final class IntentShim {
        static void launchPackage(Context host, String pkg, String label) {
            try {
                android.content.Intent it = host.getPackageManager().getLaunchIntentForPackage(pkg);
                if (it != null) { it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); host.startActivity(it); return; }
            } catch (Throwable ignored) {}
            try {
                android.content.Intent it = new android.content.Intent("com.gwm.intent.action.MEDIA_APP");
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                host.startActivity(it);
            } catch (Throwable t) {
                android.widget.Toast.makeText(host, label + " 未安装", android.widget.Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** MediaSession 兜底控制器（MED-14/11 降级路径） */
    static class MediaSessionFallback {
        private android.media.session.MediaController active;
        private android.media.session.MediaSessionManager msm;
        private MediaCallback cb;

        interface MediaCallback { void onState(String title, String artist, long dur, long pos, boolean playing); }

        void init(Context ctx, MediaCallback callback) {
            this.cb = callback;
            try {
                msm = (android.media.session.MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
                if (msm == null) return;
                android.content.ComponentName ln = new android.content.ComponentName(ctx, "com.janeluo.launcher.service.LauncherService");
                msm.addOnActiveSessionsChangedListener(
                        controllers -> {
                            if (controllers != null && !controllers.isEmpty()) {
                                active = controllers.get(0);
                                active.registerCallback(mSessionCb);
                                report();
                            }
                        }, ln, null);
            } catch (Throwable t) {
                L.w("MediaSession fallback init: " + t.getMessage());
            }
        }

        private final android.media.session.MediaController.Callback mSessionCb = new android.media.session.MediaController.Callback() {
            @Override public void onPlaybackStateChanged(android.media.session.PlaybackState state) { report(); }
            @Override public void onMetadataChanged(android.media.MediaMetadata meta) { report(); }
        };

        void report() {
            if (active == null || cb == null) return;
            try {
                android.media.session.PlaybackState ps = active.getPlaybackState();
                android.media.MediaMetadata md = active.getMetadata();
                long dur = md != null ? md.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) : 0;
                long pos = ps != null ? ps.getPosition() : 0;
                boolean playing = ps != null && ps.getState() == android.media.session.PlaybackState.STATE_PLAYING;
                String title = md != null ? md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) : "";
                String artist = md != null ? md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) : "";
                cb.onState(title, artist, dur, pos, playing);
            } catch (Throwable ignored) {}
        }

        boolean hasActiveSession() { return active != null; }
        void play() { if (active != null) active.getTransportControls().play(); }
        void pause() { if (active != null) active.getTransportControls().pause(); }
        void next() { if (active != null) active.getTransportControls().skipToNext(); }
        void previous() { if (active != null) active.getTransportControls().skipToPrevious(); }
        void seekTo(long ms) { if (active != null) active.getTransportControls().seekTo(ms); }
    }
}

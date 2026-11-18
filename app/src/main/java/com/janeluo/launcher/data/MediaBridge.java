package com.janeluo.launcher.data;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;

import com.janeluo.launcher.data.adapter.MediaSessionClient;
import com.janeluo.launcher.util.L;

import java.util.ArrayList;

/**
 * 媒体桥：第三方 MediaSession 为主通道，原生 MultiMediaManager 为可选增强，演示数据兜底。
 *
 * 与灵控球 v8 一致的分层：
 * - 数据：MediaSessionManager 活跃会话（QQ 音乐车机版 / 酷我 / 网易云 / 原生媒体…），
 *   控制器回调 + 每秒轮询，进度按 playbackSpeed 外推；
 * - 控制：优先 MediaController.TransportControls，原生通道反射可用时再走原生；
 * - 封面：ALBUM_ART/ART 位图 → ART_URI/ALBUM_ART_URI → 应用图标三级兜底；
 * - 音源：活跃会话 + 已安装的已知媒体应用（点选直接拉起对应 App，与灵控球注入音源一致）。
 *
 * 事件码沿用 EventConstant：20 媒体信息 / 21 播放态 / 23 进度 / 26 音源列表。
 */
public class MediaBridge {
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    protected volatile boolean demo;
    private volatile boolean started;
    /** MultiMediaManager 反射实例（若 ROM 在 classpath 暴露；本车通常为空） */
    protected Object mmManager;
    private MediaSessionClient session;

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
        session = new MediaSessionClient(ctx);
    }

    public void start() {
        if (started) return;
        started = true;
        probeMultiMediaManager();
        session.start(new MediaSessionClient.Callback() {
            @Override public void onSnapshot(MediaSessionClient.Snapshot s) {
                applySnapshot(s);
            }

            @Override public void onNoSession() {
                clearReal();
            }

            @Override public void onAccessDenied() {
                L.w("media: 无会话访问权限（platform 签名缺失时请在系统设置开启本桌面“通知使用权”）");
                onAccessLost();
            }

            @Override public void onAccessReady() {
                // 启动早期权限/通知使用权尚未就绪时可能误进演示态；就绪后重估数据源
                L.i("media: 会话通道就绪，重估数据源");
                DataHub.get().applySourceMode();
            }
        });
    }

    /** 反射探测 com.gwmv3.multimedia.MultiMediaManager（MED-11；仅当 ROM 把它放进 classpath 时可用） */
    private void probeMultiMediaManager() {
        try {
            Class<?> cls = Class.forName("com.gwmv3.multimedia.MultiMediaManager");
            Object inst = cls.getMethod("getInstance").invoke(null);
            mmManager = inst;
            L.i("MultiMediaManager present — native media path available");
        } catch (Throwable t) {
            mmManager = null;
            L.i("MultiMediaManager absent — MediaSession path only");
        }
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            fillDemo();
        } else {
            session.requestRefresh();
        }
    }

    /**
     * 是否存在可控制的媒体会话。
     *
     * 与 {@link #realAvailable()} 的区别：后者只表示"有权限读取会话"，即使当前没有任何
     * Session（getActiveSessions 返回空列表）也为 true；语音播报"已切歌"必须用本方法，
     * 否则会对用户假报成功（验收 A6 的失败根因）。
     */
    public boolean hasControllableSession() {
        return session != null && session.hasSession() && DataHub.get().media.hasData;
    }

    public boolean realAvailable() {
        return mmManager != null || session.hasSession() || session.canAccess();
    }

    /** 数据探针：媒体会话访问通道（platform / 通知使用权 / denied）。 */
    public String accessMode() { return session == null ? "uninitialized" : session.accessMode(); }

    // ================= 真实会话 → MediaState =================

    private void applySnapshot(MediaSessionClient.Snapshot s) {
        if (demo || s == null) return;
        MediaState ms = DataHub.get().media;
        boolean infoChanged = !ms.hasData
                || !eq(ms.name, s.title)
                || !eq(ms.singer, s.artist)
                || !eq(ms.album, s.album)
                || !eq(ms.lrcLine, s.lyric)
                || !eq(ms.coverKey, s.coverKey)
                || !eq(ms.sourcePkg, s.pkg)
                || ms.seekable != s.seekable
                || ms.duration != s.duration
                || ms.palette != s.palette
                || ms.appIcon != s.appIcon
                || ms.canPlay != s.canPlay
                || ms.canPause != s.canPause
                || ms.canPrev != s.canPrev
                || ms.canNext != s.canNext
                || ms.sessions.size() != session.sessions().size();
        boolean stateChanged = !ms.hasData || ms.playing != s.playing
                || ms.buffering != s.buffering || ms.error != s.error;
        long oldProgress = ms.progress;
        long oldBuffered = ms.buffered;

        ms.hasData = true;
        ms.name = s.title;
        ms.singer = s.artist;
        ms.album = s.album;
        ms.duration = s.duration;
        ms.progress = s.position;
        ms.buffered = s.buffered;
        ms.playing = s.playing;
        ms.buffering = s.buffering;
        ms.error = s.error;
        ms.errorMessage = s.errorMessage == null ? "" : s.errorMessage;
        ms.seekable = s.seekable;
        ms.canPlay = s.canPlay;
        ms.canPause = s.canPause;
        ms.canPrev = s.canPrev;
        ms.canNext = s.canNext;
        ms.cover = s.cover;
        ms.coverIsIcon = s.coverIsIcon;
        ms.coverKey = s.coverKey;
        ms.appIcon = s.appIcon;
        ms.palette = s.palette;
        ms.sourcePkg = s.pkg;
        ms.sourceName = TextUtils.isEmpty(s.appName) ? s.pkg : s.appName;
        ms.sourceType = -1;
        ms.isRadio = false;
        ms.collected = false;
        // 蓝牙车载歌词：TITLE 已被还原成当前歌词行，其它应用为空
        ms.lrcLine = s.lyric == null ? "" : s.lyric;
        ms.accessDenied = false;
        ms.sessions = new ArrayList<>(session.sessions());

        if (infoChanged) push(EventConstant.MEDIA_INFO, null);
        if (stateChanged) push(EventConstant.MEDIA_STATE, null);
        if (infoChanged || s.position != oldProgress || s.buffered != oldBuffered) {
            push(EventConstant.MEDIA_PROGRESS, null);
        }
    }

    private void clearReal() {
        if (demo) return;
        MediaState ms = DataHub.get().media;
        boolean had = ms.hasData;
        ms.reset();
        ms.accessDenied = session.accessDenied();
        ms.sessions = new ArrayList<>(session.sessions());
        if (!had && ms.sessions.isEmpty()) return;
        push(EventConstant.MEDIA_INFO, null);
        push(EventConstant.MEDIA_STATE, null);
        push(EventConstant.MEDIA_PROGRESS, null);
    }

    /** 会话访问在运行期失效：清掉已展示的曲目，改为权限引导态，避免留下不可控的旧数据。 */
    private void onAccessLost() {
        if (demo) return;
        MediaState ms = DataHub.get().media;
        if (ms.accessDenied) return;
        ms.reset();
        ms.accessDenied = true;
        push(EventConstant.MEDIA_INFO, null);
        push(EventConstant.MEDIA_STATE, null);
        push(EventConstant.MEDIA_PROGRESS, null);
        // 权限态仍允许「打开应用」，重新拉一份已安装媒体应用列表给空态 chip
        requestSourceList();
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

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
        s.buffered = 151_000L;
        s.seekable = true;
        s.lrcLine = "我曾难自拔于世界之大";
        s.isRadio = false;
        s.cover = null;
        s.coverIsIcon = false;
        s.coverKey = "demo|" + trackIdx;
        s.buffering = false;
        s.error = false;
        s.errorMessage = "";
        s.canPlay = true;
        s.canPause = true;
        s.canPrev = true;
        s.canNext = true;
        s.appIcon = null;
        s.palette = 0;
        s.accessDenied = false;
        s.sources.clear();
        String[][] srcs = {{"USB 音乐", "0"}, {"FM 收音机", "1"}, {"蓝牙音乐", "3"}, {"在线电台", "4"}, {"QQ音乐", "9"}};
        for (String[] x : srcs) {
            MediaState.MediaSource ms = new MediaState.MediaSource();
            ms.name = x[0]; ms.mediaType = Integer.parseInt(x[1]); ms.pkg = "demo";
            s.sources.add(ms);
        }
        s.sessions.clear();
        MediaState.SessionInfo si = new MediaState.SessionInfo();
        si.pkg = "com.android.bluetooth";
        si.appName = "蓝牙音乐";
        si.title = s.name;
        si.artist = s.singer;
        si.playing = true;
        si.current = true;
        s.sessions.add(si);
        startTick();
        push(EventConstant.MEDIA_INFO, null);
        push(EventConstant.MEDIA_STATE, null);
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
                    else {
                        s.buffered = Math.min(s.duration, Math.max(s.buffered, s.progress + 90_000L));
                        push(EventConstant.MEDIA_PROGRESS, null);
                    }
                }
                main.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void push(int eventId, Object data) { EventCenter.sendEvent(eventId, data); }

    // ================= 控制面 =================

    public void play() {
        MediaState s = DataHub.get().media;
        if (demo) { s.playing = true; s.error = false; push(EventConstant.MEDIA_STATE, null); return; }
        if (!s.canPlay) return;
        boolean ok = session.play();
        if (!ok) invokeMM("play");
    }

    public void pause() {
        MediaState s = DataHub.get().media;
        if (demo) { s.playing = false; push(EventConstant.MEDIA_STATE, null); return; }
        if (!s.canPause) return;
        boolean ok = session.pause();
        if (!ok) invokeMM("pause");
    }

    public void toggle() {
        if (DataHub.get().media.playing) pause(); else play();
    }

    /** 播放错误后的重试（与播放等价，但语义上保留独立入口）。 */
    public void retry() {
        MediaState s = DataHub.get().media;
        s.error = false;
        if (demo) { play(); return; }
        session.play();
    }

    public void next() {
        if (demo) { trackIdx = (trackIdx + 1) % DEMO_TRACKS.length; fillDemo(); push(EventConstant.MEDIA_STATE, null); return; }
        if (!DataHub.get().media.canNext) return;
        boolean ok = session.next();
        if (!ok) invokeMM("next");
    }

    public void previous() {
        if (demo) { trackIdx = (trackIdx + DEMO_TRACKS.length - 1) % DEMO_TRACKS.length; fillDemo(); push(EventConstant.MEDIA_STATE, null); return; }
        if (!DataHub.get().media.canPrev) return;
        boolean ok = session.previous();
        if (!ok) invokeMM("previous");
    }

    /** 进度拖动（0x0A） */
    public void seekTo(long ms) {
        MediaState s = DataHub.get().media;
        if (s.duration <= 0 || !s.seekable) return;
        s.progress = Math.max(0, Math.min(s.duration, ms));
        push(EventConstant.MEDIA_PROGRESS, null);
        if (demo) return;
        if (!session.seekTo(ms)) {
            try { if (mmManager != null) mmManager.getClass().getMethod("seekTo", long.class).invoke(mmManager, ms); } catch (Throwable ignored) {}
        }
    }

    /**
     * 切换音源：第三方应用没有原生音源页，直接拉起对应 App（灵控球 handleSourceClick 语义）；
     * 原生音源（若反射实例存在）保留 play(mediaType) 通道。
     */
    public void setSource(int index) {
        MediaState s = DataHub.get().media;
        if (index < 0 || index >= s.sources.size()) return;
        MediaState.MediaSource ms = s.sources.get(index);
        if (demo || "demo".equals(ms.pkg)) {
            s.sourceType = ms.mediaType;
            s.sourceName = ms.name;
            s.sourcePkg = ms.pkg;
            push(EventConstant.MEDIA_SOURCE_LIST, null);
            return;
        }
        // 第三方音源：直接拉起应用，并让它的会话优先展示（等其 MediaSession 接管卡片）
        if (session.launchPackage(ctx, ms.pkg)) {
            session.preferPackage(ms.pkg);
            L.i("media: open source " + ms.pkg);
            return;
        }
        // 原生音源（若有）走 play(mediaType)
        try {
            if (mmManager != null) {
                mmManager.getClass().getMethod("play", int.class).invoke(mmManager, ms.mediaType);
                s.sourceType = ms.mediaType;
                s.sourceName = ms.name;
                s.sourcePkg = ms.pkg;
                push(EventConstant.MEDIA_SOURCE_LIST, null);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 音源面板直接切换一个活跃会话（不拉起 App）。 */
    public void selectSession(String pkg) {
        if (TextUtils.isEmpty(pkg)) return;
        if (demo) {
            for (MediaState.MediaSource src : DataHub.get().media.sources) {
                if (pkg.equals(src.pkg)) {
                    DataHub.get().media.sourceName = src.name;
                    push(EventConstant.MEDIA_INFO, null);
                    return;
                }
            }
            return;
        }
        session.pinSession(pkg);
        push(EventConstant.MEDIA_INFO, null);
    }

    /** 打开指定音源应用（音源面板的「打开应用」区）。 */
    public void openApp(Context host, String pkg) {
        if (session.launchPackage(host, pkg)) {
            session.preferPackage(pkg);
            L.i("media: open app " + pkg);
        }
    }

    /** 点封面/空态按钮拉起音乐 App（当前会话 → 上次使用 → 任一已安装媒体应用 → 原生兜底） */
    public void startMediaApp(Context host) {
        try {
            if (session.startMediaApp(host)) return;
            IntentShim.launchPackage(host, "com.gwm.android.media", "音乐");
        } catch (Throwable t) {
            L.e("startMediaApp", t);
        }
    }

    /** 无访问权限时的引导：打开系统「通知使用权」列表。 */
    public void openAccessSettings(Context host) {
        try {
            Intent list = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            list.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(list);
        } catch (Throwable t) {
            android.widget.Toast.makeText(host, "请到系统设置开启本桌面通知使用权",
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    public void requestSourceList() {
        MediaState s = DataHub.get().media;
        if (!demo) {
            s.sources = session.buildSourceList();
            s.sessions = new ArrayList<>(session.sessions());
        }
        push(EventConstant.MEDIA_SOURCE_LIST, null);
    }

    private void invokeMM(String method) {
        if (mmManager == null) return;
        try {
            mmManager.getClass().getMethod(method).invoke(mmManager);
        } catch (Throwable ignored) {}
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
}

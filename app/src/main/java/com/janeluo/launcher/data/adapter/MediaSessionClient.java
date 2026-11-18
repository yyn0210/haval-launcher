package com.janeluo.launcher.data.adapter;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.service.MediaNotificationListener;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.widget.media.MediaPalette;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 第三方媒体会话接入（对齐灵控球 v8 的 MediaSessionFallback，但去掉原生 MediaBean 通道依赖）。
 *
 * 链路：MediaSessionManager 活跃会话 → 选中「正在播放 / 上次使用」的会话 →
 * 读取标题、歌手、专辑、时长、进度、封面（位图或 URI）→ 回调给 MediaBridge 分发事件。
 *
 * 两个访问通道：
 * 1) MEDIA_CONTENT_CONTROL（platform 签名自动授予）→ getActiveSessions(null)；
 * 2) 通知使用权（{@link MediaNotificationListener} 被用户启用）→ getActiveSessions(component)。
 * 两者都没有时只记录日志，不崩溃 —— 卡片维持空态/演示态。
 *
 * 2026-11-10 媒体卡重构：
 * - 选中会话后注册 MediaController.Callback，元数据/播放态变化即时刷新，1s 轮询只做进度外推与兜底；
 * - 快照补齐缓冲位置、缓冲/错误态、可执行动作、应用图标、封面主色；
 * - 维护活跃会话列表，供音源面板直接切换（不必拉起 App）。
 */
public final class MediaSessionClient {
    private static final String TAG = "media session";
    private static final long POLL_MS = 1000L;
    private static final long PAUSE_CONFIRM_MS = 1200L;
    private static final long MAX_EXTRAPOLATE_MS = 10 * 60_000L;
    private static final int EMPTY_POLLS_BEFORE_CLEAR = 5;
    private static final int COVER_MAX_PX = 360;
    private static final int ICON_PX = 192;
    private static final int SMALL_ICON_PX = 72;
    private static final String PREFS = "media_session";
    private static final String KEY_PKG = "remembered_pkg";

    /** 车机常见媒体应用（含第三方）；仅在已安装且可启动时出现在音源列表。 */
    private static final String[][] KNOWN_SOURCES = {
            {"com.tencent.qqmusiccar", "QQ音乐"},
            {"cn.kuwo.kwmusiccar", "酷我音乐"},
            {"cn.kuwo.kwmusiccar.cw", "酷我音乐"},
            {"com.netease.cloudmusic.iot", "网易云音乐"},
            {"com.tencent.wecarflow", "腾讯随行"},
            {"com.kugou.android.auto", "酷狗音乐"},
            {"com.kugou.android.car", "酷狗音乐"},
            {"com.gwm.android.media", "本地音乐"},
            {"com.gwmv3.media", "本地音乐"},
            {"com.gwm.android.radio", "收音机"},
            {"com.gwmv3.radio", "收音机"},
    };

    public interface Callback {
        /** 主线程回调：一条可展示的媒体快照 */
        void onSnapshot(Snapshot s);

        /** 主线程回调：连续多次轮询不到会话，清理卡片 */
        void onNoSession();

        /** 主线程回调：无会话访问权限（platform 权限/通知使用权均缺失） */
        void onAccessDenied();

        /** 主线程回调：会话访问从不可用变为可用（供上层重估数据源，如退出演示模式） */
        void onAccessReady();
    }

    /** 一条媒体快照（不可变，跨线程传递）。 */
    public static final class Snapshot {
        public final String pkg;
        public final String appName;
        public final String title;
        public final String artist;
        public final String album;
        /** 当前歌词行（蓝牙车载歌词从 TITLE 还原；其它应用为空）。 */
        public final String lyric;
        public final int duration;
        public final int position;
        public final int buffered;
        public final boolean playing;
        public final boolean buffering;
        public final boolean error;
        public final String errorMessage;
        public final boolean seekable;
        public final boolean canPlay;
        public final boolean canPause;
        public final boolean canPrev;
        public final boolean canNext;
        public final String trackKey;
        public final String coverKey;
        public final Bitmap cover;
        public final boolean coverIsIcon;
        public final Bitmap appIcon;
        public final int palette;
        public final int state;

        Snapshot(String pkg, String appName, String title, String artist, String album,
                 String lyric, int duration, int position, int buffered, boolean playing,
                 boolean buffering, boolean error, String errorMessage, boolean seekable,
                 boolean canPlay, boolean canPause, boolean canPrev, boolean canNext,
                 String trackKey, String coverKey, Bitmap cover, boolean coverIsIcon,
                 Bitmap appIcon, int palette, int state) {
            this.pkg = pkg;
            this.appName = appName;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.lyric = lyric;
            this.duration = duration;
            this.position = position;
            this.buffered = buffered;
            this.playing = playing;
            this.buffering = buffering;
            this.error = error;
            this.errorMessage = errorMessage;
            this.seekable = seekable;
            this.canPlay = canPlay;
            this.canPause = canPause;
            this.canPrev = canPrev;
            this.canNext = canNext;
            this.trackKey = trackKey;
            this.coverKey = coverKey;
            this.cover = cover;
            this.coverIsIcon = coverIsIcon;
            this.appIcon = appIcon;
            this.palette = palette;
            this.state = state;
        }
    }

    private final Context ctx;
    private final PackageManager pm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final Map<String, String> appNameCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Bitmap> smallIconCache = new java.util.concurrent.ConcurrentHashMap<>();

    private HandlerThread workerThread;
    private Handler worker;
    private MediaSessionManager manager;
    private Callback callback;
    private volatile ComponentName accessor;
    private volatile boolean accessDenied;
    private volatile boolean accessOk;
    private volatile String accessMode = "unknown";
    private volatile boolean started;

    private volatile MediaController chosen;
    private volatile boolean hasSession;
    private volatile String rememberedPkg = "";
    private volatile List<MediaState.SessionInfo> lastSessions = Collections.emptyList();

    /** 仅工作线程访问 */
    private MediaController bound;
    private int emptyPolls;
    private Snapshot lastPublished;
    private long pausePendingAt;
    private String lastCoverKey = "";
    private Bitmap lastCover;
    private boolean lastCoverIsIcon;
    private int lastPalette;
    private volatile String pinnedPkg = "";

    /**
     * 选中会话的实时回调：车机应用（QQ 音乐/酷我）在按下按钮后通常立刻更新 PlaybackState，
     * 有了它卡片不必等下一次 1s 轮询，按钮反馈是即时的。
     */
    private final MediaController.Callback controllerCb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { refresh(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { refresh(); }
        @Override public void onSessionDestroyed() {
            bindController(null);
            refresh();
        }
    };

    public MediaSessionClient(Context c) {
        ctx = c.getApplicationContext();
        pm = ctx.getPackageManager();
        SharedPreferences sp = null;
        try {
            sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            rememberedPkg = sp.getString(KEY_PKG, "");
        } catch (Throwable ignored) {
        }
        prefs = sp;
    }

    // ==================== 生命周期 ====================

    public void start(Callback cb) {
        if (started) {
            callback = cb;
            requestRefresh();
            return;
        }
        started = true;
        callback = cb;
        workerThread = new HandlerThread("h6-media-session");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());

        try {
            manager = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        } catch (Throwable t) {
            L.w(TAG + " MediaSessionManager unavailable: " + t);
        }
        if (manager == null) {
            accessDenied = true;
            L.w(TAG + " MediaSessionManager null");
            return;
        }

        // 访问通道：有 platform 签名权限时用 null 组件（首选）；否则探测通知使用权组件
        ComponentName nls = new ComponentName(ctx, MediaNotificationListener.class);
        ComponentName candidate = null;
        boolean hasControl = ctx.checkSelfPermission(android.Manifest.permission.MEDIA_CONTENT_CONTROL)
                == PackageManager.PERMISSION_GRANTED;
        if (hasControl) {
            L.i(TAG + " access=MEDIA_CONTENT_CONTROL");
        } else {
            try {
                manager.getActiveSessions(nls);
                candidate = nls;
                L.i(TAG + " access=notification-listener");
            } catch (Throwable t) {
                L.w(TAG + " no media session access (platform signature or notification access required): "
                        + t.getClass().getSimpleName());
            }
        }
        accessor = candidate;
        accessMode = hasControl ? "MEDIA_CONTENT_CONTROL"
                : candidate != null ? "notification-listener" : "none";

        try {
            manager.addOnActiveSessionsChangedListener(this::onSessionsChanged, accessor, main);
        } catch (Throwable t) {
            // accessor 不可用时退回 null（有 platform 权限时可用）
            try {
                accessor = null;
                manager.addOnActiveSessionsChangedListener(this::onSessionsChanged, null, main);
            } catch (Throwable t2) {
                L.w(TAG + " add session listener failed: " + t2.getClass().getSimpleName());
            }
        }

        worker.postDelayed(new Runnable() {
            @Override public void run() {
                refresh();
                if (worker != null) worker.postDelayed(this, POLL_MS);
            }
        }, 0);
        L.i(TAG + " client started, remembered=" + rememberedPkg);
    }

    public void requestRefresh() {
        Handler w = worker;
        if (w != null) w.post(this::refresh);
    }

    private void onSessionsChanged(List<MediaController> controllers) {
        Handler w = worker;
        if (w != null) w.post(this::refresh);
    }

    /** 选中会话变化时迁移实时回调（工作线程）。 */
    private void bindController(MediaController c) {
        if (bound == c) return;
        MediaController old = bound;
        bound = c;
        if (old != null) {
            try { old.unregisterCallback(controllerCb); } catch (Throwable ignored) {}
        }
        if (c != null) {
            try {
                c.registerCallback(controllerCb, worker);
            } catch (Throwable t) {
                L.w(TAG + " register controller callback failed: " + t.getClass().getSimpleName());
            }
        }
    }

    // ==================== 会话读取 ====================

    private void refresh() {
        if (manager == null) return;
        List<MediaController> sessions;
        try {
            sessions = activeSessions();
            boolean firstReady = !accessOk;
            accessOk = true;
            accessDenied = false;
            if (firstReady) {
                L.i(TAG + " session access ready");
                main.post(() -> { if (callback != null) callback.onAccessReady(); });
            }
        } catch (Throwable t) {
            if (!accessDenied) {
                accessDenied = true;
                L.w(TAG + " getActiveSessions failed: " + t.getClass().getSimpleName());
                lastSessions = Collections.emptyList();
                main.post(() -> { if (callback != null) callback.onAccessDenied(); });
            }
            return;
        }

        MediaController c = choose(sessions);
        bindController(c);
        lastSessions = buildSessionList(sessions, c);
        if (c == null) {
            // 只有「一个会话都没有」才累计清空；会话在但元数据还没准备好时保留上一张卡
            if (hasAnyOtherSession(sessions)) {
                emptyPolls = 0;
            } else {
                emptyPolls++;
                if (emptyPolls >= EMPTY_POLLS_BEFORE_CLEAR && hasSession) {
                    hasSession = false;
                    chosen = null;
                    lastPublished = null;
                    L.i(TAG + " no active session, clear card");
                    main.post(() -> { if (callback != null) callback.onNoSession(); });
                }
            }
            return;
        }
        emptyPolls = 0;
        chosen = c;
        hasSession = true;

        Snapshot s;
        try {
            s = build(c);
        } catch (Throwable t) {
            L.w(TAG + " build snapshot failed: " + t);
            return;
        }
        if (s == null) return; // 没有标题的会话（如电话）不展示

        if (deferPause(s)) return;
        pausePendingAt = 0;
        remember(s.pkg);
        if (lastPublished == null || !s.trackKey.equals(lastPublished.trackKey)
                || s.playing != lastPublished.playing) {
            L.i(TAG + " publish " + s.pkg + " [" + s.title + " - " + s.artist + "] state="
                    + s.state + " pos=" + s.position + "/" + s.duration + " cover="
                    + (s.cover == null ? "none" : (s.coverIsIcon ? "icon" : "art"))
                    + " palette=" + Integer.toHexString(s.palette)
                    + (s.lyric.isEmpty() ? "" : " lrc=" + s.lyric));
        }
        lastPublished = s;
        main.post(() -> { if (callback != null) callback.onSnapshot(s); });
    }

    private List<MediaController> activeSessions() {
        ComponentName a = accessor;
        if (a != null) {
            try {
                return manager.getActiveSessions(a);
            } catch (SecurityException se) {
                // 通知使用权被收回：退回权限通道再试一次
                accessor = null;
                L.w(TAG + " notification listener revoked, retry with platform permission");
            }
        }
        try {
            List<MediaController> list = manager.getActiveSessions(null);
            accessMode = "MEDIA_CONTENT_CONTROL";
            return list;
        } catch (SecurityException se) {
            // 运行期才开启通知使用权：自动恢复（无需重启桌面）
            ComponentName nls = new ComponentName(ctx, MediaNotificationListener.class);
            List<MediaController> list = manager.getActiveSessions(nls);
            accessor = nls;
            accessMode = "notification-listener(recovered)";
            try {
                manager.addOnActiveSessionsChangedListener(this::onSessionsChanged, nls, main);
            } catch (Throwable ignored) {
            }
            L.i(TAG + " access=notification-listener (recovered)");
            return list;
        }
    }

    /** 播放中的会话优先；显式切换的会话有 30s 决定权；再次上次展示的包；最后第一个有标题的会话。 */
    private MediaController choose(List<MediaController> sessions) {
        if (sessions == null || sessions.isEmpty()) return null;
        if (!TextUtils.isEmpty(pinnedPkg)) {
            for (MediaController c : sessions) {
                if (c != null && pinnedPkg.equals(c.getPackageName()) && isUseful(c)) return c;
            }
            // 被选中的会话已经消失：释放选择权，回到「播放中优先」
            pinnedPkg = "";
        }
        MediaController first = null;
        MediaController preferred = null;
        MediaController last = null;
        String lastPkg = chosen != null ? chosen.getPackageName() : "";
        for (MediaController c : sessions) {
            if (c == null || !isUseful(c)) continue;
            if (isPlaying(c)) return c;
            if (first == null) first = c;
            String pkg = c.getPackageName();
            if (!TextUtils.isEmpty(rememberedPkg) && rememberedPkg.equals(pkg)) preferred = c;
            if (!TextUtils.isEmpty(lastPkg) && lastPkg.equals(pkg)) last = c;
        }
        if (preferred != null) return preferred;
        return last != null ? last : first;
    }

    private boolean isUseful(MediaController c) {
        String pkg = c.getPackageName();
        if (TextUtils.isEmpty(pkg) || ctx.getPackageName().equals(pkg)) return false;
        return title(c.getMetadata()) != null;
    }

    private boolean hasAnyOtherSession(List<MediaController> sessions) {
        if (sessions == null) return false;
        for (MediaController c : sessions) {
            if (c != null && !TextUtils.isEmpty(c.getPackageName())
                    && !ctx.getPackageName().equals(c.getPackageName())) return true;
        }
        return false;
    }

    private boolean isPlaying(MediaController c) {
        PlaybackState ps = c.getPlaybackState();
        if (ps == null) return false;
        int st = ps.getState();
        return st == PlaybackState.STATE_PLAYING
                || st == PlaybackState.STATE_BUFFERING
                || st == PlaybackState.STATE_CONNECTING;
    }

    /** 当前活跃会话列表（含暂停会话），按包名去重；同一包多个会话时播放中的优先。 */
    private List<MediaState.SessionInfo> buildSessionList(List<MediaController> sessions,
                                                         MediaController current) {
        if (sessions == null || sessions.isEmpty()) return Collections.emptyList();
        Map<String, MediaController> perPkg = new LinkedHashMap<>();
        for (MediaController c : sessions) {
            if (c == null) continue;
            String pkg = c.getPackageName();
            if (TextUtils.isEmpty(pkg) || ctx.getPackageName().equals(pkg)) continue;
            MediaController old = perPkg.get(pkg);
            if (old == null || (!isPlaying(old) && isPlaying(c))) perPkg.put(pkg, c);
        }
        if (perPkg.isEmpty()) return Collections.emptyList();
        List<MediaState.SessionInfo> out = new ArrayList<>(perPkg.size());
        for (Map.Entry<String, MediaController> e : perPkg.entrySet()) {
            MediaController c = e.getValue();
            MediaState.SessionInfo si = new MediaState.SessionInfo();
            si.pkg = e.getKey();
            si.appName = appName(si.pkg);
            MediaMetadata md = c.getMetadata();
            String t = title(md);
            String ar = artist(md);
            // 音源面板也要显示歌名/歌手，不能把蓝牙滚动歌词当成曲目标题
            if (isBluetoothSession(si.pkg)) {
                BluetoothLyric bt = BluetoothLyric.parse(t, ar);
                if (bt != null) { t = bt.song; ar = bt.artist; }
            }
            si.title = t == null ? "" : t;
            si.artist = ar;
            si.playing = isPlaying(c);
            si.current = current != null && si.pkg.equals(current.getPackageName());
            si.icon = smallAppIcon(si.pkg);
            out.add(si);
        }
        return Collections.unmodifiableList(out);
    }

    private Snapshot build(MediaController c) {
        MediaMetadata md = c.getMetadata();
        String title = title(md);
        if (title == null) return null;
        String pkg = c.getPackageName();
        String artist = artist(md);
        String album = text(md, MediaMetadata.METADATA_KEY_ALBUM);
        // 蓝牙车载歌词：TITLE 是滚动歌词、ARTIST 是「歌名 - 歌手」，
        // 还成 song/artist/lyric 三个字段，卡片才不会把歌词显示在歌名上
        String lyric = "";
        if (isBluetoothSession(pkg)) {
            BluetoothLyric bt = BluetoothLyric.parse(title, artist);
            if (bt != null) {
                title = bt.song;
                artist = bt.artist;
                lyric = bt.lyric;
            }
        }
        int duration = clampDuration(md != null
                ? md.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0L);
        PlaybackState ps = c.getPlaybackState();
        int state = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
        int position = progress(ps, duration);
        boolean playing = state == PlaybackState.STATE_PLAYING
                || state == PlaybackState.STATE_BUFFERING
                || state == PlaybackState.STATE_CONNECTING;
        boolean buffering = state == PlaybackState.STATE_BUFFERING
                || state == PlaybackState.STATE_CONNECTING;
        boolean error = state == PlaybackState.STATE_ERROR;
        String errorMessage = "";
        if (error && ps != null && ps.getErrorMessage() != null) {
            errorMessage = ps.getErrorMessage().toString();
        }
        boolean seekable = ps != null
                && (ps.getActions() & PlaybackState.ACTION_SEEK_TO) != 0;
        long actions = ps != null ? ps.getActions() : 0L;
        boolean unknownActions = actions == 0L;
        // 有些车机应用只声明部分动作，但播放/暂停仍可用；当前态下的主操作不要误禁用
        boolean canPlay = unknownActions || !playing
                || (actions & (PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE)) != 0;
        boolean canPause = unknownActions || playing
                || (actions & (PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)) != 0;
        boolean canPrev = unknownActions || (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0;
        boolean canNext = unknownActions || (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0;
        int buffered = buffered(ps, position, duration);
        String appName = appName(pkg);
        String trackKey = pkg + "|" + title + "|" + artist + "|" + album + "|" + duration;

        Bitmap art = artworkBitmap(md);
        int coverHash = art != null ? coverHash(art) : 0;
        String coverKey = trackKey + "|" + coverHash;
        if (!coverKey.equals(lastCoverKey) || lastCover == null) {
            Bitmap scaled = scaleArt(art);
            boolean isIcon = false;
            if (scaled == null) {
                scaled = uriArtwork(md);
            }
            if (scaled == null) {
                scaled = appIcon(pkg);
                isIcon = scaled != null;
            }
            lastCover = scaled;
            lastCoverIsIcon = isIcon;
            lastCoverKey = coverKey;
            lastPalette = scaled != null ? MediaPalette.dominant(scaled) : 0;
        }
        Bitmap appIcon = smallAppIcon(pkg);
        return new Snapshot(pkg, appName, title, artist, album, lyric, duration, position, buffered,
                playing, buffering, error, errorMessage, seekable,
                canPlay, canPause, canPrev, canNext, trackKey, lastCoverKey,
                lastCover, lastCoverIsIcon, appIcon, lastPalette, state);
    }

    /** AVRCP 车载歌词只在蓝牙会话上出现（包名 com.android.bluetooth）。 */
    private static boolean isBluetoothSession(String pkg) {
        return "com.android.bluetooth".equals(pkg)
                || (pkg != null && pkg.startsWith("com.android.bluetooth."));
    }

    /**
     * 切歌瞬间部分应用会先报 PAUSED 再报新的 PLAYING，直接展示会让卡片闪一下暂停。
     * 与灵控球一致：元数据变化 + PAUSED 时延迟 1.2s 再确认。
     */
    private boolean deferPause(Snapshot s) {
        boolean transientPause = s.state == PlaybackState.STATE_PAUSED
                && lastPublished != null && lastPublished.playing
                && !s.trackKey.equals(lastPublished.trackKey);
        if (!transientPause) return false;
        long now = SystemClock.elapsedRealtime();
        if (pausePendingAt == 0) {
            pausePendingAt = now;
            Handler w = worker;
            if (w != null) w.postDelayed(this::refresh, PAUSE_CONFIRM_MS + 60);
            L.i(TAG + " defer transient pause on track change");
            return true;
        }
        return now - pausePendingAt < PAUSE_CONFIRM_MS;
    }

    private void remember(String pkg) {
        if (TextUtils.isEmpty(pkg) || pkg.equals(rememberedPkg)) return;
        rememberedPkg = pkg;
        try {
            if (prefs != null) prefs.edit().putString(KEY_PKG, pkg).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 音源弹窗显式选择后调用：即使目标应用暂停，也优先展示它的会话。 */
    public void preferPackage(String pkg) {
        if (TextUtils.isEmpty(pkg)) return;
        // 主动拉起某个应用时，让「当前应用」接管卡片，退出之前手动切换的会话
        if (!pkg.equals(pinnedPkg)) pinnedPkg = "";
        remember(pkg);
        requestRefresh();
    }

    /**
     * 音源面板里显式切换活跃会话：保持展示该会话，直到它消失或用户再次切换。
     * 这比「一段时间后自动跳回正在播放的应用」更可预期——车机上用户刚选过的音源不应自己跳走。
     */
    public void pinSession(String pkg) {
        if (TextUtils.isEmpty(pkg)) return;
        pinnedPkg = pkg;
        remember(pkg);
        requestRefresh();
    }

    /** 当前活跃会话（暂停中的也算），供音源面板展示。 */
    public List<MediaState.SessionInfo> sessions() {
        return lastSessions;
    }

    public boolean accessDenied() { return accessDenied; }

    /** 数据探针：当前媒体会话访问通道（platform / 通知使用权 / denied）。 */
    public String accessMode() { return accessDenied ? "denied" : accessMode; }

    // ==================== 控制面 ====================

    public boolean play() { return control("play", 0); }
    public boolean pause() { return control("pause", 0); }
    public boolean next() { return control("next", 0); }
    public boolean previous() { return control("previous", 0); }
    public boolean seekTo(long ms) { return control("seek", ms); }

    private boolean control(String op, long seekMs) {
        MediaController c = currentController();
        if (c == null) return false;
        try {
            MediaController.TransportControls t = c.getTransportControls();
            if (t == null) return false;
            switch (op) {
                case "play": t.play(); break;
                case "pause": t.pause(); break;
                case "next": t.skipToNext(); break;
                case "previous": t.skipToPrevious(); break;
                case "seek": t.seekTo(Math.max(0L, seekMs)); break;
                default: return false;
            }
            L.i(TAG + " control " + op + " " + c.getPackageName());
            // 部分车机应用不回 PlaybackState，补一次短延迟刷新，避免依赖 1s 轮询
            Handler w = worker;
            if (w != null) w.postDelayed(this::refresh, 120);
            return true;
        } catch (Throwable t) {
            L.w(TAG + " control " + op + " failed: " + t);
            return false;
        }
    }

    private MediaController currentController() {
        MediaController c = chosen;
        if (c != null) return c;
        if (manager == null) return null;
        try {
            for (MediaController x : activeSessions()) {
                if (x != null && !TextUtils.isEmpty(rememberedPkg)
                        && rememberedPkg.equals(x.getPackageName())) return x;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ==================== 音源列表 / 拉起应用 ====================

    /** 当前会话包名（无会话时返回上次使用的包名）。 */
    public String currentPackage() {
        MediaController c = chosen;
        if (c != null) return c.getPackageName();
        return rememberedPkg;
    }

    public boolean hasSession() { return hasSession; }

    public boolean canAccess() { return accessOk; }

    public boolean launchPackage(Context host, String pkg) {
        if (TextUtils.isEmpty(pkg)) return false;
        try {
            Intent it = pm.getLaunchIntentForPackage(pkg);
            if (it == null) return false;
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(it);
            remember(pkg);
            return true;
        } catch (Throwable t) {
            L.w(TAG + " launch " + pkg + " failed: " + t);
            return false;
        }
    }

    /** 点封面/空态按钮：优先拉起当前会话应用，其次上次应用，最后任一已知媒体应用。 */
    public boolean startMediaApp(Context host) {
        String pkg = currentPackage();
        if (!TextUtils.isEmpty(pkg) && launchPackage(host, pkg)) return true;
        for (String[] k : KNOWN_SOURCES) {
            if (isLaunchable(k[0]) && launchPackage(host, k[0])) return true;
        }
        return false;
    }

    /** 音源列表：当前会话 + 活跃会话 + 已安装可启动的已知媒体应用（带图标）。 */
    public List<MediaState.MediaSource> buildSourceList() {
        Map<String, MediaState.MediaSource> out = new LinkedHashMap<>();
        for (MediaState.SessionInfo si : lastSessions) {
            if (!TextUtils.isEmpty(si.pkg)) addSource(out, si.pkg, si.appName);
        }
        String cur = currentPackage();
        if (!TextUtils.isEmpty(cur)) addSource(out, cur, null);
        for (String[] k : KNOWN_SOURCES) {
            if (isLaunchable(k[0])) addSource(out, k[0], k[1]);
        }
        return new ArrayList<>(out.values());
    }

    private void addSource(Map<String, MediaState.MediaSource> out, String pkg, String fallback) {
        if (TextUtils.isEmpty(pkg) || out.containsKey(pkg)) return;
        MediaState.MediaSource ms = new MediaState.MediaSource();
        ms.pkg = pkg;
        ms.mediaType = -1;
        String name = appName(pkg);
        if (TextUtils.isEmpty(name) || name.equals(pkg)) name = fallback;
        ms.name = TextUtils.isEmpty(name) ? pkg : name;
        ms.icon = smallAppIcon(pkg);
        out.put(pkg, ms);
    }

    private boolean isLaunchable(String pkg) {
        try {
            return pm.getLaunchIntentForPackage(pkg) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    // ==================== 元数据解析 ====================

    private String title(MediaMetadata md) {
        String t = firstText(md, MediaMetadata.METADATA_KEY_TITLE,
                MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_ALBUM);
        if (t != null) return t;
        try {
            MediaDescription d = md != null ? md.getDescription() : null;
            if (d != null && d.getTitle() != null) {
                String s = d.getTitle().toString().trim();
                if (!s.isEmpty()) return s;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private String artist(MediaMetadata md) {
        String a = firstText(md, MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (a != null) return a;
        try {
            MediaDescription d = md != null ? md.getDescription() : null;
            if (d != null && d.getSubtitle() != null) {
                String s = d.getSubtitle().toString().trim();
                if (!s.isEmpty()) return s;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private String firstText(MediaMetadata md, String... keys) {
        for (String k : keys) {
            String v = text(md, k);
            if (v != null) return v;
        }
        return null;
    }

    private String text(MediaMetadata md, String key) {
        if (md == null) return null;
        try {
            CharSequence cs = md.getText(key);
            if (cs == null) return null;
            String s = cs.toString().trim();
            return s.isEmpty() ? null : s;
        } catch (Throwable t) {
            return null;
        }
    }

    private String appName(String pkg) {
        if (TextUtils.isEmpty(pkg)) return "";
        String cached = appNameCache.get(pkg);
        if (cached != null) return cached;
        String name = pkg;
        try {
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            if (label != null) name = label.toString();
        } catch (Throwable ignored) {
        }
        appNameCache.put(pkg, name);
        return name;
    }

    private static int clampDuration(long ms) {
        if (ms <= 0) return 0;
        return ms > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) ms;
    }

    /** position 外推：Hook 只上报「最后一次状态更新时的位置」，播放中需按 speed 补时间。 */
    private static int progress(PlaybackState ps, int duration) {
        if (ps == null) return 0;
        long pos = ps.getPosition();
        if (pos < 0) return 0;
        int st = ps.getState();
        if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
                || st == PlaybackState.STATE_CONNECTING) {
            long updated = ps.getLastPositionUpdateTime();
            if (updated > 0) {
                long delta = SystemClock.elapsedRealtime() - updated;
                if (delta > 0 && delta < MAX_EXTRAPOLATE_MS) {
                    pos += (long) (delta * Math.max(0f, ps.getPlaybackSpeed()));
                }
            }
        }
        if (duration > 0 && pos > duration) pos = duration;
        return (int) Math.min(pos, Integer.MAX_VALUE);
    }

    /** 缓冲位置：不早于当前进度、不晚于总时长；未知时等于进度。 */
    private static int buffered(PlaybackState ps, int position, int duration) {
        long bp = ps != null ? ps.getBufferedPosition() : 0L;
        if (bp < position) bp = position;
        if (duration > 0 && bp > duration) bp = duration;
        return (int) Math.min(bp, Integer.MAX_VALUE);
    }

    // ==================== 封面 ====================

    private Bitmap artworkBitmap(MediaMetadata md) {
        if (md == null) return null;
        Bitmap b = bitmap(md, MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = bitmap(md, MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = bitmap(md, MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        return b;
    }

    private static Bitmap bitmap(MediaMetadata md, String key) {
        try {
            Bitmap b = md.getBitmap(key);
            if (b != null && !b.isRecycled()) return b;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** QQ 音乐车机版等只给 URI 不给位图，按 ART_URI → ALBUM_ART_URI → DISPLAY_ICON_URI 读取。 */
    private Bitmap uriArtwork(MediaMetadata md) {
        if (md == null) return null;
        String[] keys = {
                MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        };
        for (String key : keys) {
            String uri = text(md, key);
            if (TextUtils.isEmpty(uri)) continue;
            Bitmap b = decodeUri(uri);
            if (b != null) {
                L.i(TAG + " cover from uri " + key);
                return scaleArt(b);
            }
        }
        return null;
    }

    private Bitmap decodeUri(String uri) {
        InputStream in = null;
        try {
            Uri u = Uri.parse(uri);
            if ("file".equals(u.getScheme())) {
                return BitmapFactory.decodeFile(u.getPath());
            }
            if ("content".equals(u.getScheme()) || "android.resource".equals(u.getScheme())) {
                in = ctx.getContentResolver().openInputStream(u);
                return in != null ? BitmapFactory.decodeStream(in) : null;
            }
        } catch (Throwable t) {
            L.w(TAG + " cover uri failed " + uri + " : " + t.getClass().getSimpleName());
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private Bitmap scaleArt(Bitmap src) {
        if (src == null || src.isRecycled()) return null;
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            int max = Math.max(w, h);
            if (max <= COVER_MAX_PX) {
                // 复制一份：MediaMetadata 里的位图归应用所有，应用可能在切歌后回收
                try {
                    return src.copy(Bitmap.Config.ARGB_8888, false);
                } catch (Throwable t) {
                    return src;
                }
            }
            float s = COVER_MAX_PX / (float) max;
            int nw = Math.max(1, Math.round(w * s));
            int nh = Math.max(1, Math.round(h * s));
            return Bitmap.createScaledBitmap(src, nw, nh, true);
        } catch (Throwable t) {
            try {
                return src.copy(Bitmap.Config.ARGB_8888, false);
            } catch (Throwable t2) {
                return null;
            }
        }
    }

    private Bitmap appIcon(String pkg) {
        try {
            Drawable d = pm.getApplicationIcon(pkg);
            if (d == null) return null;
            Bitmap bmp = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            d.setBounds(0, 0, ICON_PX, ICON_PX);
            d.draw(canvas);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 音源 chip / 面板行用的小图标（72px，按包名缓存，避免每次刷新重复绘制）。 */
    private Bitmap smallAppIcon(String pkg) {
        if (TextUtils.isEmpty(pkg)) return null;
        Bitmap cached = smallIconCache.get(pkg);
        if (cached != null) return cached;
        try {
            Drawable d = pm.getApplicationIcon(pkg);
            if (d == null) return null;
            Bitmap bmp = Bitmap.createBitmap(SMALL_ICON_PX, SMALL_ICON_PX, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            d.setBounds(0, 0, SMALL_ICON_PX, SMALL_ICON_PX);
            d.draw(canvas);
            smallIconCache.put(pkg, bmp);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 与灵控球一致：采样 3 个像素，既能在同一首内识别「封面迟到」，又不会重复落盘。 */
    private static int coverHash(Bitmap b) {
        try {
            int w = b.getWidth(), h = b.getHeight();
            if (w <= 0 || h <= 0) return 0;
            return (w * 31 + h)
                    ^ b.getPixel(w / 2, h / 2)
                    ^ b.getPixel(w / 4, h / 4)
                    ^ b.getPixel(w * 3 / 4, h * 3 / 4);
        } catch (Throwable t) {
            return System.identityHashCode(b);
        }
    }
}

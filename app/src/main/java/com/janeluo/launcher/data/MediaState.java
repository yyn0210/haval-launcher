package com.janeluo.launcher.data;

import java.util.ArrayList;
import java.util.List;

/**
 * 媒体状态模型（MED-01 MediaBean 语义；字段名对齐 api-inventory）。
 *
 * 2026-11-10 媒体卡重构：补齐现代播放器卡片需要的状态——
 * 缓冲/错误、可执行动作、缓冲进度、封面主色、应用图标、多会话列表、访问权限。
 * 旧字段全部保留，音源列表/歌词/演示数据路径不受影响。
 */
public class MediaState {
    public boolean hasData;
    public boolean playing;
    public String name = "";        // 曲目/电台名
    public String singer = "";
    public String album = "";
    public String coverPath = "";   // 封面 URI/路径
    public android.graphics.Bitmap cover;   // 已解码封面（第三方会话位图/URI/应用图标兜底）
    public boolean coverIsIcon;             // true=cover 是应用图标（无专辑图时的兜底）
    public String coverKey = "";            // 封面签名（包名|标题|歌手|专辑|像素摘要）
    public int sourceType = -1;     // MediaType 0-9（USB/FM/AM/BT/WECARFLOW/听伴/CARPLAY/IPOD/LINK/网易云）
    public String sourceName = "";
    public String sourcePkg = "";
    public long duration = 0L;      // ms
    public long progress = 0L;      // ms
    public long buffered = 0L;      // ms，已缓冲位置（>= progress）
    public boolean seekable = true; // 会话是否声明 ACTION_SEEK_TO（流媒体/收音机可能不可拖）
    public boolean collected;
    public String lrcLine = "";     // 当前行歌词（key 28）
    public boolean isRadio;

    /** 播放中但尚未出帧（STATE_BUFFERING/CONNECTING）。 */
    public boolean buffering;
    /** 会话上报播放错误（STATE_ERROR）。 */
    public boolean error;
    public String errorMessage = "";

    /** 会话声明的可执行动作；actions 未上报时按「可用」处理，避免误禁用。 */
    public boolean canPlay = true;
    public boolean canPause = true;
    public boolean canPrev = true;
    public boolean canNext = true;

    /** 当前音源应用图标（chip / 音源面板用）。 */
    public android.graphics.Bitmap appIcon;
    /** 封面推导出的氛围主色（0=无，UI 回落到强调色/哈希色）。 */
    public int palette = 0;
    /** 无会话访问权限（platform 签名与通知使用权都不可用）。 */
    public boolean accessDenied;

    public List<MediaSource> sources = new ArrayList<>();
    /** 当前活跃的第三方媒体会话（音源面板里可直接切换）。 */
    public List<SessionInfo> sessions = new ArrayList<>();

    /** 音源列表模型（MED-07 MediaSourceBean+SourceInfo） */
    public static class MediaSource {
        public int mediaType;
        public String name = "";
        public String pkg = "";
        public android.graphics.Bitmap icon;
    }

    /** 一条活跃媒体会话的轻量快照（音源面板展示/切换用）。 */
    public static class SessionInfo {
        public String pkg = "";
        public String appName = "";
        public String title = "";
        public String artist = "";
        public boolean playing;
        public boolean current;
        public android.graphics.Bitmap icon;
    }

    public void reset() {
        hasData = false; playing = false; name = ""; singer = ""; album = ""; coverPath = "";
        cover = null; coverIsIcon = false; coverKey = "";
        sourceType = -1; sourceName = ""; sourcePkg = ""; duration = 0; progress = 0;
        buffered = 0; seekable = true;
        collected = false; lrcLine = ""; isRadio = false;
        buffering = false; error = false; errorMessage = "";
        canPlay = true; canPause = true; canPrev = true; canNext = true;
        appIcon = null; palette = 0;
        sources.clear(); sessions.clear();
    }
}

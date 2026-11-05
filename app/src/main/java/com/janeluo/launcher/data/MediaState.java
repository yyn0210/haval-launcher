package com.janeluo.launcher.data;

import java.util.ArrayList;
import java.util.List;

/** 媒体状态模型（MED-01 MediaBean 语义；字段名对齐 api-inventory）。 */
public class MediaState {
    public boolean hasData;
    public boolean playing;
    public String name = "";        // 曲目/电台名
    public String singer = "";
    public String album = "";
    public String coverPath = "";   // 封面 URI/路径
    public int sourceType = -1;     // MediaType 0-9（USB/FM/AM/BT/WECARFLOW/听伴/CARPLAY/IPOD/LINK/网易云）
    public String sourceName = "";
    public String sourcePkg = "";
    public long duration = 0L;      // ms
    public long progress = 0L;      // ms
    public boolean collected;
    public String lrcLine = "";     // 当前行歌词（key 28）
    public boolean isRadio;

    public List<MediaSource> sources = new ArrayList<>();
    /** 音源列表模型（MED-07 MediaSourceBean+SourceInfo） */
    public static class MediaSource {
        public int mediaType;
        public String name = "";
        public String pkg = "";
    }

    public void reset() {
        hasData = false; playing = false; name = ""; singer = ""; album = ""; coverPath = "";
        sourceType = -1; sourceName = ""; sourcePkg = ""; duration = 0; progress = 0;
        collected = false; lrcLine = ""; isRadio = false; sources.clear();
    }
}

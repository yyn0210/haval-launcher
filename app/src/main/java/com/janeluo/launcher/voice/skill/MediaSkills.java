package com.janeluo.launcher.voice.skill;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.MediaBridge;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.data.adapter.CarVolumeClient;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.sds.PlatformClient;
import com.janeluo.launcher.voice.sds.SemanticBuilder;

import org.json.JSONObject;

import java.util.List;

/**
 * 媒体技能：点歌与播放控制。
 *
 * 点歌链路（A6）：
 *  1. SDS {@code musicX.play}（原车同一执行层，能搜到本地/在线曲库）；
 *  2. 失败时对当前活动媒体会话发 {@code playFromSearch}（等价"播放某关键词"，各播放器通用）；
 *  3. 仍失败则打开媒体应用并说明，绝不假装已播放。
 *
 * 播放控制走 MediaSession（DataHub 已维护的会话），音量走 CarAudioManager 音量组。
 */
public final class MediaSkills {

    /** play_music：点歌。 */
    public static final class PlayMusic extends Skill {
        private final Context ctx;
        private final SemanticBuilder semantic;

        public PlayMusic(Context c, SemanticBuilder builder) {
            ctx = c.getApplicationContext();
            semantic = builder;
        }

        @Override public String name() { return "play_music"; }

        @Override public String description() {
            return "点歌播放。song=歌名，artist=歌手，album=专辑；用户只说歌手时只填 artist。"
                    + "用户说\"来一首刘若英的歌\"就填 artist=刘若英。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"song\":{\"type\":\"string\"},\"artist\":{\"type\":\"string\"},"
                    + "\"album\":{\"type\":\"string\"},"
                    + "\"source\":{\"type\":\"string\",\"description\":\"音源，如 本地/网络/蓝牙\"}"
                    + "},\"required\":[]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            String song = opt(a, "song", "");
            String artist = opt(a, "artist", "");
            String album = opt(a, "album", "");
            if (song.isEmpty() && artist.isEmpty() && album.isEmpty()) {
                return "想听谁的歌？";
            }
            String desc = !song.isEmpty() ? (artist.isEmpty() ? song : artist + "的" + song)
                    : (artist.isEmpty() ? album : artist + "的歌");

            if (PlatformClient.get().available()) {
                // Spec §6：先走 onSearchPlayList 列表查询（原车同一套媒体库），
                // 再交给 musicX 语义真正播放；列表命中数写诊断，便于实车校正。
                final int[] hits = {0};
                final boolean[] listDone = {false};
                PlatformClient.get().setPlayListListener((type, listResult) -> {
                    hits[0] = countItems(listResult);
                    listDone[0] = true;
                });
                boolean searched = PlatformClient.get().searchPlayList(
                        searchParams(song, artist, album));
                long deadline = System.currentTimeMillis() + 1200L;
                while (!listDone[0] && System.currentTimeMillis() < deadline) Thread.sleep(50);
                VoiceProbe.log("媒体", "searchPlayList sent=" + searched + " hits=" + hits[0]);

                final String[] result = {null};
                final boolean[] done = {false};
                PlatformClient.get().execute(
                        semantic.music("播放" + desc, song, artist, album, null, opt(a, "source", "")),
                        (ok, msg) -> {
                            result[0] = ok ? ("正在播放" + desc) : msg;
                            done[0] = true;
                        });
                for (int i = 0; i < 30 && !done[0]; i++) Thread.sleep(100);
                String r = result[0];
                if (r != null && r.startsWith("正在播放")) {
                    Thread.sleep(500L);
                    return mediaConfirm(desc);
                }
                VoiceProbe.log("媒体", "SDS 点歌未受理: " + r);
            } else {
                PlatformClient.get().ensureBound();
            }

            // 兜底 1：对当前活动会话发 playFromSearch
            String viaSearch = MediaSearchFallback.searchAndPlay(ctx, !song.isEmpty() ? song : artist);
            if (viaSearch != null) return viaSearch;

            // 兜底 2：打开媒体应用
            try {
                DataHub.get().media().startMediaApp(ctx);
                return "没搜到" + desc + "，已打开媒体应用，请手动选歌";
            } catch (Throwable t) {
                return "媒体服务暂不可用，没搜到" + desc;
            }
        }

        private static String searchParams(String song, String artist, String album) {
            try {
                org.json.JSONObject o = new org.json.JSONObject().put("focus", "music");
                if (song != null && !song.isEmpty()) o.put("song", song);
                if (artist != null && !artist.isEmpty()) o.put("artist", artist);
                if (album != null && !album.isEmpty()) o.put("album", album);
                return o.toString();
            } catch (Throwable t) {
                return "{\"focus\":\"music\"}";
            }
        }

        /** 列表 JSON 里的条目数：兼容数组与 {data/list/items:[...]} 两种形态。 */
        private static int countItems(String json) {
            if (json == null || json.isEmpty()) return 0;
            try {
                String t = json.trim();
                if (t.startsWith("[")) return new org.json.JSONArray(t).length();
                org.json.JSONObject o = new org.json.JSONObject(t);
                for (String key : new String[]{"data", "list", "items", "songs", "results"}) {
                    org.json.JSONArray a = o.optJSONArray(key);
                    if (a != null) return a.length();
                }
                return o.length() > 0 ? 1 : 0;
            } catch (Throwable e) {
                return 0;
            }
        }

        private static String mediaConfirm(String desc) {
            MediaState m = DataHub.get().media;
            if (!m.name.isEmpty()) {
                return "正在播放" + m.name + (m.singer.isEmpty() ? "" : "，" + m.singer);
            }
            return "正在播放" + desc;
        }
    }

    /** media_control：播放控制。 */
    public static final class Control extends Skill {
        private final Context ctx;
        private final MediaBridge media;
        private final CarVolumeClient volume;

        public Control(Context c) {
            ctx = c.getApplicationContext();
            media = DataHub.get().media();
            volume = new CarVolumeClient(ctx);
        }

        @Override public String name() { return "media_control"; }

        @Override public String description() {
            return "媒体控制：play 播放、pause 暂停、toggle 播放暂停切换、next 下一首、previous 上一首、"
                    + "volume_up 音量加、volume_down 音量减、mute 静音。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"action\":{\"type\":\"string\",\"enum\":[\"play\",\"pause\",\"toggle\",\"next\","
                    + "\"previous\",\"volume_up\",\"volume_down\",\"mute\"]}"
                    + "},\"required\":[\"action\"]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            String action = opt(a, "action", "toggle");
            switch (action) {
                case "volume_up":
                case "volume_down":
                case "mute":
                    return volume(action);
                default:
                    break;
            }
            if (!media.hasControllableSession()) {
                media.startMediaApp(ctx);
                return "当前没有可控制的媒体，已打开媒体应用";
            }
            switch (action) {
                case "play": media.play(); return "已播放";
                case "pause": media.pause(); return "已暂停";
                case "next": media.next(); return "已切换到下一首";
                case "previous": media.previous(); return "已切换到上一首";
                default: media.toggle(); return DataHub.get().media.playing ? "已暂停" : "已播放";
            }
        }

        private String volume(String action) {
            int pct = volume.readPct();
            if ("mute".equals(action)) {
                volume.writePct(0);
                return "已静音";
            }
            int next = "volume_up".equals(action) ? Math.min(100, pct + 10) : Math.max(0, pct - 10);
            volume.writePct(next);
            return "音量调到" + next + "%";
        }
    }

    /**
     * 兜底：对当前活动媒体会话发 {@code playFromSearch}（系统标准"播放某关键词"语义）。
     * 没有活动会话或不支持时安静失败（返回 null），由调用方打开媒体应用。
     */
    static final class MediaSearchFallback {
        static String searchAndPlay(Context ctx, String query) {
            if (query == null || query.trim().isEmpty()) return null;
            try {
                MediaSessionManager msm = (MediaSessionManager)
                        ctx.getApplicationContext().getSystemService(Context.MEDIA_SESSION_SERVICE);
                if (msm == null) return null;
                List<MediaController> sessions = msm.getActiveSessions(null);
                if (sessions == null || sessions.isEmpty()) {
                    VoiceProbe.log("媒体", "playFromSearch 跳过：没有活动会话");
                    return null;
                }
                for (MediaController mc : sessions) {
                    try {
                        mc.getTransportControls().playFromSearch(query, null);
                        Thread.sleep(450L);
                        String title = title(mc.getMetadata());
                        VoiceProbe.log("媒体", "playFromSearch " + query + " -> "
                                + mc.getPackageName() + " title=" + title);
                        return title.isEmpty() ? ("正在播放" + query) : ("正在播放" + title);
                    } catch (Throwable t) {
                        VoiceProbe.log("媒体", "playFromSearch 失败(" + mc.getPackageName() + "): " + t);
                    }
                }
            } catch (Throwable t) {
                VoiceProbe.log("媒体", "playFromSearch 兜底不可用: " + t);
            }
            return null;
        }

        private static String title(MediaMetadata md) {
            if (md == null) return "";
            try {
                CharSequence t = md.getDescription() == null ? null : md.getDescription().getTitle();
                return t == null ? "" : t.toString();
            } catch (Throwable t) {
                return "";
            }
        }
    }

    private MediaSkills() {}
}

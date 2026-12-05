package com.janeluo.launcher.voice.skill;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.MediaBridge;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.data.adapter.CarVolumeClient;
import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.sds.AiQutingClient;

import org.json.JSONObject;

import java.util.List;

/**
 * 媒体技能：点歌与播放控制。
 *
 * 点歌链路（A6，2026-11-20 实车验证）：
 *  1. 爱趣听控制 SDK：bind {@code UpdateWidgetService} → Messenger semanticSearch(0x3f4)
 *     携带 iFlytek 语义信封 → 爱趣听搜索并播放（实车已验刘若英/周杰伦出声）；
 *  2. 只有 SDK 通道不可用时才对当前活动会话发 {@code playFromSearch} 兜底；
 *  3. 仍失败则打开媒体应用并说明，绝不假装已播放。
 *
 * 播放控制走 MediaSession（DataHub 已维护的会话），音量走 CarAudioManager 音量组。
 */
public final class MediaSkills {

    /** play_music：点歌。 */
    public static final class PlayMusic extends Skill {
        private final Context ctx;

        public PlayMusic(Context c) {
            ctx = c.getApplicationContext();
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

            // 爱趣听控制 SDK（2026-11-20 实车验证）：Messenger semanticSearch 0x3f4。
            AiQutingClient aiq = AiQutingClient.get();
            aiq.attach(ctx);
            String query = "播放" + desc;
            boolean sent = aiq.play(query, artist, song, album);
            VoiceProbe.log("媒体", "爱趣听发送=" + sent + " " + LogPrivacy.textHint("query", query));
            if (sent) {
                String confirmed = awaitPlayback(5000L);
                if (confirmed != null) return confirmed;
                return "已请爱趣听播放" + desc
                        + "；如果没声音，请先在爱趣听完成QQ音乐绑定/登录后再试";
            }
            VoiceProbe.log("媒体", "爱趣听通道不可用，转 playFromSearch");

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

        /**
         * 等待爱趣听真正开始播放。只认 {@code com.tencent.wecarflow} 的会话，
         * 避免把蓝牙/酷我「正在播的上一首」当成本次点歌成功。
         */
        private static String awaitPlayback(long ms) {
            long end = System.currentTimeMillis() + ms;
            while (System.currentTimeMillis() < end) {
                MediaState m = DataHub.get().media;
                if (isAiQutingPlaying(m)) {
                    if (!m.name.isEmpty()) {
                        return "正在播放" + m.name + (m.singer.isEmpty() ? "" : "，" + m.singer);
                    }
                    return "爱趣听已开始播放";
                }
                try {
                    Thread.sleep(150L);
                } catch (InterruptedException e) {
                    break;
                }
            }
            return null;
        }

        private static boolean isAiQutingPlaying(MediaState m) {
            if (!m.playing) return false;
            if (m.sourcePkg != null && m.sourcePkg.contains("wecarflow")) return true;
            for (MediaState.SessionInfo s : m.sessions) {
                if (s != null && s.playing && s.pkg != null && s.pkg.contains("wecarflow")) {
                    return true;
                }
            }
            return false;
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
                        VoiceProbe.log("媒体", "playFromSearch " + LogPrivacy.textHint("query", query) + " -> "
                                + mc.getPackageName() + " " + LogPrivacy.textHint("title", title));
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

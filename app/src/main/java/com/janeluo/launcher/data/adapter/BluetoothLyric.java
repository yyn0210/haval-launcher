package com.janeluo.launcher.data.adapter;

/**
 * 蓝牙 AVRCP「车载歌词」元数据还原（2026-11-18）。
 *
 * 手机开启车载歌词（华为/小米等）后，蓝牙会话推送的元数据是错位的：
 * - {@code METADATA_KEY_TITLE}   = 当前正在唱的一句歌词（每换一句就更新一次）
 * - {@code METADATA_KEY_ARTIST}  = 「歌名 - 歌手」（整首歌保持不变）
 * - {@code METADATA_KEY_ALBUM}   = 真实专辑名
 *
 * 实车探针（2026-11-16 18:10，蓝牙《感动天感动地》）：
 * {@code name=就算早已忘了我自己 / singer=感动天感动地 - 宇桐非 / album=明星实习生 电视剧原声带}。
 *
 * 不还原就会出现「歌词显示在歌名的位置，歌词区空着」：卡片把 TITLE 当歌名、把
 * 「歌名 - 歌手」当歌手，而 lrcLine 永远是空串。这里把三者拆回正常语义：
 * song=歌名、artist=歌手、lyric=当前歌词（切歌瞬间的合成标题会被判定为非歌词行）。
 *
 * 纯 Java、无 Android 依赖，便于用真实探针样例做单元验证。
 */
public final class BluetoothLyric {

    /** 手机端合成「歌名 - 歌手」用的分隔符（实车观测为半角空格 + 连字符 + 空格）。 */
    private static final String SEP = " - ";

    /** 真实歌名。 */
    public final String song;
    /** 真实歌手。 */
    public final String artist;
    /** 当前歌词行；空串表示这一条元数据不是歌词（切歌瞬间/未进入歌词模式）。 */
    public final String lyric;

    private BluetoothLyric(String song, String artist, String lyric) {
        this.song = song;
        this.artist = artist;
        this.lyric = lyric;
    }

    /**
     * 还一条蓝牙元数据；不符合「歌名 - 歌手」形态（未开启车载歌词、电台/有声书等）时返回 null，
     * 调用方保持原有字段不动。
     */
    public static BluetoothLyric parse(String rawTitle, String rawArtist) {
        String title = trim(rawTitle);
        String composite = trim(rawArtist);
        if (title.isEmpty() || composite.isEmpty()) return null;

        // 用最后一个分隔符：歌名本身可能带连字符（如「对不起 - 我爱你」），歌手在后
        int i = composite.lastIndexOf(SEP);
        if (i <= 0 || i + SEP.length() >= composite.length()) return null;
        String song = composite.substring(0, i).trim();
        String artist = composite.substring(i + SEP.length()).trim();
        if (song.isEmpty() || artist.isEmpty()) return null;

        return new BluetoothLyric(song, artist, lyricOf(title, song, artist));
    }

    /**
     * 判断 TITLE 是不是歌词行。
     *
     * 切歌瞬间手机会先把「歌名 - 歌手 (专辑歌手)」这类合成标题放进 TITLE，等第一句歌词到了
     * 才换成歌词；这种情况不能当成歌词显示。歌词行本身几乎不会「以 - 歌手名结尾」，
     * 所以只排除这两类，其余一律当歌词（歌名与歌词同名的极端情况优先保证切歌瞬间正确）。
     */
    private static String lyricOf(String title, String song, String artist) {
        if (title.equals(song)) return "";
        int i = title.lastIndexOf(SEP);
        if (i > 0 && title.substring(i + SEP.length()).trim().contains(artist)) return "";
        return title;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}

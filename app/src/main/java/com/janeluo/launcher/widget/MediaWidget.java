package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.media.AppIconView;
import com.janeluo.launcher.widget.media.CoverArtView;
import com.janeluo.launcher.widget.media.EqBars;
import com.janeluo.launcher.widget.media.LyricView;
import com.janeluo.launcher.widget.media.MediaEmptyState;
import com.janeluo.launcher.widget.media.MediaGlowView;
import com.janeluo.launcher.widget.media.MediaPalette;
import com.janeluo.launcher.widget.media.MediaScrimView;
import com.janeluo.launcher.widget.media.MediaSeekView;
import com.janeluo.launcher.widget.media.MediaSourceSheet;
import com.janeluo.launcher.widget.media.MediaTransportButton;

import java.util.Locale;

/**
 * 媒体卡（2026-11-10 响应式重构）：
 *
 * 2×2  TILE    封面满铺的媒体方砖：暗色 scrim 上叠音源 chip、曲目、进度与控制；
 * 3×2  COMPACT 窄横排：152 封面 + 255 文本列，控件缩到 64；
 * 4×2  MEDIUM  180 封面 + 常规文本列；
 * 5×2  LARGE   216 封面 + 宽松文本列。
 *
 * 视觉：封面主色驱动氛围光/进度/eq/播放键；换图交叉淡入；无图按签名生成稳定渐变；
 * 交互：点封面开 App、点音源 chip 切会话、进度拖动带时间气泡、右侧时间切换剩余/总时长。
 */
public class MediaWidget extends WidgetCard {
    private static final int L_TILE = 0, L_COMPACT = 1, L_MEDIUM = 2, L_LARGE = 3;

    private final int layout;
    private final boolean tile;
    private final MediaGlowView glow;          // tile 不铺氛围光（封面已满铺）
    private final FrameLayout live;
    private final CoverArtView cover;
    private final LinearLayout textGroup;
    private final LinearLayout timeRow;
    private final LinearLayout controls;
    private LinearLayout mid;                  // 宽卡文本列
    private LinearLayout tileBox;              // 2×2 内容层

    private LinearLayout sourceChip;
    private IconView chevron;
    private EqBars eq;
    private AppIconView sourceIcon;
    private TextView sourceText, title, artist, curTime, durTime;
    private LyricView lyric;
    private View sessionDot;
    private MediaSeekView seek;
    private MediaTransportButton prev, play, next;
    private MediaEmptyState empty;

    private MediaState media;
    private boolean showTotal;
    private boolean scrubbing;
    private float scrubFraction;
    private String lastTrackKey = "";
    private boolean sourcesRequested;

    public MediaWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        layout = layoutFor(fav.sizeMode);
        tile = layout == L_TILE;
        Metrics m = Metrics.of(layout);

        glow = tile ? null : new MediaGlowView(c);
        if (glow != null) {
            content.addView(glow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        live = new FrameLayout(c);
        content.addView(live, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        cover = new CoverArtView(c);
        cover.setBleed(tile);
        cover.setContentDescription("打开音乐应用");
        cover.setOnClickListener(v -> DataHub.get().media().startMediaApp(getContext()));

        sourceChip = buildSourceChip(c, m);

        title = new TextView(c);
        Design.type(title, m.titleSize, Theme.ink(), Design.medium(), -0.015f);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);

        artist = new TextView(c);
        Design.body(artist, m.artistSize, Theme.inkSecondary());
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);

        lyric = new LyricView(c);
        // 宽卡把当前句放大 2 档并使用 medium 字重：主流播放器的「正在唱」行更醒目；
        // 2×2 满铺封面留给歌词的高度有限，维持原字号。
        lyric.setStyle(tile ? m.lyricSize : m.lyricSize + 2f, !tile, !tile);

        textGroup = new LinearLayout(c);
        textGroup.setOrientation(LinearLayout.VERTICAL);
        textGroup.addView(title, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.px(2);
        textGroup.addView(artist, alp);
        if (tile) {
            // 2×2 的文本块是底部对齐的：歌词行必须固定高度，出现/消失时整组文字不再上下跳
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Ui.px(m.lyricSize * 1.5f));
            llp.topMargin = Ui.px(2);
            textGroup.addView(lyric, llp);
        }

        seek = new MediaSeekView(c);
        seek.setOverlay(tile);
        seek.setListener(new MediaSeekView.Listener() {
            @Override public void onScrubStart() {
                scrubbing = true;
            }

            @Override public void onScrub(float fraction) {
                scrubFraction = fraction;
                MediaState s = DataHub.get().media;
                updateTimes((long) (s.duration * fraction), s.duration, tintColor());
            }

            @Override public void onScrubEnd(float fraction) {
                scrubbing = false;
                scrubFraction = fraction;
                MediaState s = DataHub.get().media;
                if (s.duration > 0) DataHub.get().media().seekTo((long) (fraction * s.duration));
                render();
            }
        });

        timeRow = buildTimeRow(c, m);
        controls = buildControls(c, m);
        empty = new MediaEmptyState(c, tile);
        empty.setVisibility(GONE);
        empty.setListener(new MediaEmptyState.Listener() {
            @Override public void onOpenApp() {
                DataHub.get().media().startMediaApp(getContext());
            }

            @Override public void onOpenAccess() {
                DataHub.get().media().openAccessSettings(getContext());
            }

            @Override public void onSource(int index) {
                MediaState s = DataHub.get().media;
                if (index < 0 || index >= s.sources.size()) return;
                String pkg = s.sources.get(index).pkg;
                if (demoActive() || "demo".equals(pkg)) {
                    DataHub.get().media().setSource(index);
                } else {
                    DataHub.get().media().openApp(getContext(), pkg);
                }
            }
        });
        content.addView(empty, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        if (tile) buildTile(c, m); else buildWide(c, m);
        applyColors();
        showContent();
        render();
    }

    private static int layoutFor(int sizeMode) {
        if (sizeMode == WidgetSpec.SIZE_SMALL) return L_TILE;
        if (sizeMode == WidgetSpec.SIZE_COMPACT) return L_COMPACT;
        if (sizeMode == WidgetSpec.SIZE_LARGE) return L_LARGE;
        return L_MEDIUM;
    }

    // ================= 布局 =================

    private void buildWide(Context c, Metrics m) {
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(Ui.px(m.padX), Ui.px(m.padY), Ui.px(m.padX), Ui.px(m.padY));
        live.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        root.addView(cover, new LinearLayout.LayoutParams(Ui.px(m.cover), Ui.px(m.cover)));

        mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(
                0, LayoutParams.MATCH_PARENT, 1f);
        midLp.leftMargin = Ui.px(m.gap);
        root.addView(mid, midLp);

        LinearLayout topRow = new LinearLayout(c);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        mid.addView(topRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(m.chipH)));
        topRow.addView(sourceChip);

        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tgLp.topMargin = Ui.px(8);
        mid.addView(textGroup, tgLp);

        // 歌词井吃掉标题/歌手与进度条之间的全部留白：固定行位，换句不抖，
        // 当前句靠近进度条，读起来像一条「正在唱」的卡拉 OK 行。
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        lyricLp.topMargin = Ui.px(6);
        mid.addView(lyric, lyricLp);

        mid.addView(seek, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(m.seekH)));
        mid.addView(timeRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(m.timeH)));
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(m.controlsH));
        ctlp.topMargin = Ui.px(4);
        mid.addView(controls, ctlp);
    }

    private void buildTile(Context c, Metrics m) {
        live.addView(cover, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        live.addView(new MediaScrimView(c),
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        tileBox = new LinearLayout(c);
        tileBox.setOrientation(LinearLayout.VERTICAL);
        tileBox.setPadding(Ui.px(m.padX), Ui.px(m.padY), Ui.px(m.padX), Ui.px(m.padY));
        live.addView(tileBox, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout topRow = new LinearLayout(c);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        tileBox.addView(topRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(m.chipH)));
        topRow.addView(sourceChip);

        tileBox.addView(new View(c), new LinearLayout.LayoutParams(0, 0, 1f));
        tileBox.addView(textGroup, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        tileBox.addView(seek, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(m.seekH)));
        tileBox.addView(timeRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(m.timeH)));
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(m.controlsH));
        ctlp.topMargin = Ui.px(4);
        tileBox.addView(controls, ctlp);
    }

    private LinearLayout buildSourceChip(Context c, Metrics m) {
        LinearLayout chip = new LinearLayout(c);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(Ui.px(m.chipPadH), Ui.px(m.chipPadV),
                Ui.px(m.chipPadH), Ui.px(m.chipPadV));
        chip.setContentDescription("音源");
        // 音源 chip 是次要按钮：视觉高度 40，至少高于 40dp 触控基线（2026-11-22 E2E）
        chip.setMinimumHeight(Ui.px(m.chipH));
        chip.setOnClickListener(v -> showSourcePicker());
        Design.press(chip, 0.97f);

        eq = new EqBars(c);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                Ui.px(m.eqW), Ui.px(m.eqH));
        elp.rightMargin = Ui.px(6);
        chip.addView(eq, elp);

        sourceIcon = new AppIconView(c);
        sourceIcon.setOverlay(tile);
        LinearLayout.LayoutParams silp = new LinearLayout.LayoutParams(
                Ui.px(m.icon), Ui.px(m.icon));
        silp.rightMargin = Ui.px(6);
        chip.addView(sourceIcon, silp);

        sourceText = new TextView(c);
        Design.label(sourceText, m.sourceTextSize, Theme.inkSecondary());
        sourceText.setMaxLines(1);
        sourceText.setEllipsize(TextUtils.TruncateAt.END);
        sourceText.setMaxWidth(Ui.px(m.sourceMaxW));
        chip.addView(sourceText);

        chevron = new IconView(c);
        chevron.icon(Icons.CHEVRON).stroke(2f).iconScale(0.58f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                Ui.px(m.chevron), Ui.px(m.chevron));
        clp.leftMargin = Ui.px(2);
        chip.addView(chevron, clp);

        sessionDot = new View(c);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.px(m.dot), Ui.px(m.dot));
        dlp.leftMargin = Ui.px(6);
        sessionDot.setVisibility(GONE);
        chip.addView(sessionDot, dlp);
        return chip;
    }

    private LinearLayout buildTimeRow(Context c, Metrics m) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        curTime = new TextView(c);
        Design.label(curTime, m.timeSize, Theme.inkTertiary());
        curTime.setFontFeatureSettings("tnum");
        row.addView(curTime, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        durTime = new TextView(c);
        Design.label(durTime, m.timeSize, Theme.inkTertiary());
        durTime.setFontFeatureSettings("tnum");
        // 时长切换是次要控件，但命中区必须够高：整行 48 高，右半边全可点
        durTime.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        durTime.setPadding(Ui.px(12), 0, 0, 0);
        durTime.setContentDescription("切换剩余时长与总时长");
        durTime.setOnClickListener(v -> {
            showTotal = !showTotal;
            render();
        });
        row.addView(durTime, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        return row;
    }

    private LinearLayout buildControls(Context c, Metrics m) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);

        prev = new MediaTransportButton(c, false);
        prev.setIcon(Icons.PREV);
        prev.setOverlay(tile);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                Ui.px(m.button), Ui.px(m.button));
        plp.rightMargin = Ui.px(m.buttonGap);
        row.addView(prev, plp);
        prev.setOnClickListener(v -> DataHub.get().media().previous());
        Design.press(prev, 0.9f);

        play = new MediaTransportButton(c, true);
        play.setOverlay(tile);
        row.addView(play, new LinearLayout.LayoutParams(Ui.px(m.play), Ui.px(m.play)));
        play.setOnClickListener(v -> {
            LocalStats.bump(getContext(), "media_play");
            MediaState s = DataHub.get().media;
            if (s.error) DataHub.get().media().retry();
            else DataHub.get().media().toggle();
        });
        Design.press(play, 0.93f);

        next = new MediaTransportButton(c, false);
        next.setIcon(Icons.NEXT);
        next.setOverlay(tile);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                Ui.px(m.button), Ui.px(m.button));
        nlp.leftMargin = Ui.px(m.buttonGap);
        row.addView(next, nlp);
        next.setOnClickListener(v -> DataHub.get().media().next());
        Design.press(next, 0.9f);
        return row;
    }

    // ================= 状态绑定 =================

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.MEDIA_INFO, EventConstant.MEDIA_STATE,
                EventConstant.MEDIA_PROGRESS, EventConstant.MEDIA_SOURCE_LIST, EventConstant.MEDIA_LRC};
    }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    private void render() {
        media = DataHub.get().media;
        boolean has = media.hasData && !TextUtils.isEmpty(media.name);
        showContent();
        if (!has) {
            empty.setVisibility(VISIBLE);
            live.setVisibility(GONE);
            empty.bind(media);
            if (glow != null) glow.setPalette(0, false);
            if (!sourcesRequested && media.sources.isEmpty()) {
                sourcesRequested = true;
                DataHub.get().media().requestSourceList();
            }
            return;
        }
        empty.setVisibility(GONE);
        live.setVisibility(VISIBLE);
        sourcesRequested = false;

        int tint = tintColor();
        cover.setPalette(tint);
        cover.setArtwork(media.cover, media.coverIsIcon, media.coverKey);
        cover.setPlaying(media.playing && !media.buffering && !media.error);
        if (glow != null) glow.setPalette(tint, media.playing && !media.error);

        sourceIcon.setBitmap(media.appIcon);
        setText(sourceText, TextUtils.isEmpty(media.sourceName) ? "媒体" : media.sourceName);
        sessionDot.setVisibility(media.sessions.size() > 1 ? VISIBLE : GONE);

        eq.setTint(tint);
        eq.setPlaying(media.playing && !media.buffering && !media.error);

        setText(title, media.name);
        // 主流播放器格式：歌手为主，专辑作为副标题的补充（已包含在歌手/歌名里就不重复）
        String subtitle = media.singer == null ? "" : media.singer.trim();
        if (!TextUtils.isEmpty(media.album) && !media.album.equals(media.name)
                && !subtitle.contains(media.album)) {
            subtitle = subtitle.isEmpty() ? media.album : subtitle + " · " + media.album;
        }
        setText(artist, subtitle);
        String lyricText;
        int lyricColor;
        boolean realLyric = false;
        if (media.error) {
            lyricText = TextUtils.isEmpty(media.errorMessage) ? "播放出错，点按播放键重试" : media.errorMessage;
            lyricColor = tile ? 0xFFFFC46B : Theme.warn();
        } else if (media.buffering) {
            lyricText = "缓冲中…";
            lyricColor = Design.alpha(tint, tile ? 255 : 235);
        } else if (!TextUtils.isEmpty(media.lrcLine)) {
            lyricText = media.lrcLine;
            lyricColor = tile ? 0xE6FFFFFF : Design.alpha(tint, 235);
            realLyric = true;
        } else if (media.isRadio) {
            lyricText = "";
            lyricColor = tile ? 0x99F3F6FB : Theme.inkTertiary();
        } else {
            // 歌词区只放歌词；没有歌词就显示占位，不再把专辑名当第三行（避免与副标题重复）
            lyricText = "暂无歌词";
            lyricColor = tile ? 0x99F3F6FB : Theme.inkTertiary();
        }
        lyric.setLine(lyricText, lyricColor, realLyric);

        String key = media.coverKey + "|" + media.name;
        if (lastTrackKey.isEmpty()) {
            lastTrackKey = key;
        } else if (!key.equals(lastTrackKey)) {
            lastTrackKey = key;
            textGroup.setAlpha(0.5f);
            textGroup.setTranslationY(Ui.px(3));
            textGroup.animate().alpha(1f).translationY(0f)
                    .setDuration(220L).setInterpolator(Design.easeOut()).start();
        }

        long d = media.duration;
        long p = Math.max(0L, media.progress);
        seek.setTint(tint);
        seek.setSeekable(d > 0 && media.seekable);
        seek.setData(p, d, Math.max(p, media.buffered), media.playing && !media.error);
        if (!scrubbing) updateTimes(p, d, tint);

        play.setAccent(tint);
        play.setIcon(media.error ? Icons.REFRESH : (media.playing ? Icons.PAUSE : Icons.PLAY));
        play.setBuffering(media.buffering && !media.error);
        play.setEnabledState(media.error || (media.playing ? media.canPause : media.canPlay));
        prev.setEnabledState(media.canPrev);
        next.setEnabledState(media.canNext);
    }

    private void updateTimes(long positionMs, long durationMs, int tint) {
        long shown = positionMs;
        if (scrubbing && durationMs > 0) shown = (long) (scrubFraction * durationMs);
        setText(curTime, fmt(shown));
        if (durationMs > 0) {
            setText(durTime, showTotal ? fmt(durationMs) : "-" + fmt(Math.max(0L, durationMs - shown)));
        } else {
            setText(durTime, "--:--");
        }
        int color = scrubbing
                ? (tile ? 0xFFFFFFFF : Design.alpha(tint, 235))
                : (tile ? 0x99F3F6FB : Theme.inkTertiary());
        curTime.setTextColor(color);
        durTime.setTextColor(color);
    }

    /** 有封面主色用主色；灰度封面回落到强调色；无封面用封面签名的稳定散列色。 */
    private int tintColor() {
        MediaState s = media != null ? media : DataHub.get().media;
        if (s.palette != 0) return s.palette;
        if (s.cover != null) return Theme.accent();
        if (TextUtils.isEmpty(s.coverKey) && TextUtils.isEmpty(s.name)) return Theme.accent();
        return MediaPalette.fallback(s.coverKey + "|" + s.name);
    }

    private static void setText(TextView tv, String text) {
        String s = text == null ? "" : text;
        CharSequence old = tv.getText();
        if (old == null || !s.contentEquals(old)) tv.setText(s);
    }

    private static String fmt(long ms) {
        long sec = Math.max(0L, ms) / 1000;
        if (sec >= 3600) {
            return String.format(Locale.US, "%d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60);
        }
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }

    // ================= 交互 / 主题 =================

    private void showSourcePicker() {
        DataHub.get().media().requestSourceList();
        MediaSourceSheet.show(getContext(), DataHub.get().media, demoActive());
    }

    private void applyColors() {
        title.setTextColor(tile ? 0xFFF3F6FB : Theme.ink());
        artist.setTextColor(tile ? 0xCCF3F6FB : Theme.inkSecondary());
        sourceText.setTextColor(tile ? 0xFFF3F6FB : Theme.inkSecondary());
        int base = scrubbing ? (tile ? 0xFFFFFFFF : Theme.inkTertiary()) : (tile ? 0x99F3F6FB : Theme.inkTertiary());
        curTime.setTextColor(base);
        durTime.setTextColor(base);
        sourceChip.setBackground(chipBackground());
        chevron.color(tile ? 0xB3FFFFFF : Theme.inkTertiary());
        sessionDot.setBackground(Design.roundRect(tile ? 0xE6FFFFFF : Theme.accent(),
                Ui.px(layout == L_TILE ? 2.5f : 3f)));
        empty.applyTheme();
        if (glow != null) glow.refreshTheme();
        cover.refreshTheme();
        int tint = tintColor();
        seek.setTint(tint);
        eq.setTint(tint);
        prev.invalidate();
        play.invalidate();
        next.invalidate();
    }

    private Drawable chipBackground() {
        if (!tile) {
            return Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(14)),
                    Ui.px(14), 0x22FFFFFF);
        }
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x590A1018);
        g.setCornerRadius(Ui.px(13));
        g.setStroke(Math.max(1, Ui.px(1)), 0x26FFFFFF);
        return Design.ripple(g, Ui.px(13), 0x33FFFFFF);
    }

    @Override public void onThemeChanged() {
        applyColors();
        render();
    }

    /** 2×2 档封面满铺整卡，底板描边会被盖住：交给 foreground 收边。 */
    @Override protected boolean bleedsSurface() { return tile; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();
        LinearLayout host = tile ? tileBox : mid;
        if (host != null) host.post(this::installChipTouchDelegate);
    }

    /**
     * 音源 chip 视觉高度只有 26–28，但车机上需要更大的命中区。
     * 把命中区向下扩展（标题本身不可点，不会抢事件）。
     */
    private void installChipTouchDelegate() {
        LinearLayout host = tile ? tileBox : mid;
        if (host == null || sourceChip.getWidth() <= 0 || host.getWidth() <= 0) return;
        int[] chipLoc = new int[2], hostLoc = new int[2];
        sourceChip.getLocationInWindow(chipLoc);
        host.getLocationInWindow(hostLoc);
        int left = chipLoc[0] - hostLoc[0];
        int top = chipLoc[1] - hostLoc[1];
        int grow = Math.max(0, (Ui.px(72) - sourceChip.getHeight()) / 2);
        android.graphics.Rect r = new android.graphics.Rect(
                Math.max(0, left - Ui.px(6)),
                Math.max(0, top - grow),
                left + sourceChip.getWidth() + Ui.px(6),
                top + sourceChip.getHeight() + grow);
        host.setTouchDelegate(new android.view.TouchDelegate(r, sourceChip));
    }

    // ================= 尺寸参数 =================

    private static final class Metrics {
        int padX, padY, cover, gap, chipH, chipPadH, chipPadV;
        int eqW, eqH, icon, sourceTextSize, sourceMaxW, chevron, dot;
        int titleSize, artistSize, lyricSize, timeSize;
        int seekH, timeH, controlsH, play, button, buttonGap;

        static Metrics of(int layout) {
            Metrics m = new Metrics();
            if (layout == L_TILE) {
                m.padX = 16; m.padY = 14; m.cover = 0; m.gap = 0;
                m.chipH = 40; m.chipPadH = 9; m.chipPadV = 8;
                m.eqW = 14; m.eqH = 12; m.icon = 16; m.sourceTextSize = 16;
                m.sourceMaxW = 130; m.chevron = 11; m.dot = 5;
                // 2×2 也要满足 16px 字号下限：满铺 tile 有 356px 高，放得下
                m.titleSize = 22; m.artistSize = 16; m.lyricSize = 16; m.timeSize = 16;
                m.seekH = 56; m.timeH = 48; m.controlsH = 72;
                m.play = 72; m.button = 72; m.buttonGap = 8;
            } else if (layout == L_COMPACT) {
                m.padX = 16; m.padY = 18; m.cover = 164; m.gap = 14;
                m.chipH = 40; m.chipPadH = 8; m.chipPadV = 8;
                m.eqW = 14; m.eqH = 12; m.icon = 16; m.sourceTextSize = 16;
                m.sourceMaxW = 96; m.chevron = 11; m.dot = 5;
                m.titleSize = 24; m.artistSize = 16; m.lyricSize = 16; m.timeSize = 16;
                m.seekH = 56; m.timeH = 48; m.controlsH = 72;
                m.play = 72; m.button = 72; m.buttonGap = 6;
            } else if (layout == L_LARGE) {
                m.padX = 24; m.padY = 20; m.cover = 216; m.gap = 24;
                m.chipH = 40; m.chipPadH = 10; m.chipPadV = 8;
                m.eqW = 16; m.eqH = 14; m.icon = 18; m.sourceTextSize = 16;
                m.sourceMaxW = 150; m.chevron = 13; m.dot = 6;
                m.titleSize = 31; m.artistSize = 18; m.lyricSize = 16; m.timeSize = 16;
                m.seekH = 56; m.timeH = 48; m.controlsH = 76;
                m.play = 76; m.button = 72; m.buttonGap = 14;
            } else {
                m.padX = 18; m.padY = 18; m.cover = 180; m.gap = 18;
                m.chipH = 40; m.chipPadH = 10; m.chipPadV = 8;
                m.eqW = 16; m.eqH = 14; m.icon = 18; m.sourceTextSize = 16;
                m.sourceMaxW = 130; m.chevron = 13; m.dot = 6;
                m.titleSize = 26; m.artistSize = 18; m.lyricSize = 16; m.timeSize = 16;
                m.seekH = 56; m.timeH = 48; m.controlsH = 72;
                m.play = 72; m.button = 72; m.buttonGap = 14;
            }
            return m;
        }
    }
}

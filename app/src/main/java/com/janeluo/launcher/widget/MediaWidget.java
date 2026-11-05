package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 媒体组件（LARGE 6×2 默认 / MEDIUM 简版）：
 * 封面 + 标题/歌手/音源 + 进度条 + 播放/暂停/上一曲/下一曲 + 收藏；
 * 点封面 startMediaApp；无活跃音源 → 最近数据灰显 + 「打开音乐」。
 */
public class MediaWidget extends WidgetCard {
    private final TextView title, singer, progressText, sourceText, playBtn;
    private TextView prevBtn, nextBtn;
    private final LinearLayout root;
    private final View cover, progressBar, progressTrack;

    public MediaWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);
        boolean large = fav.sizeMode == WidgetSpec.SIZE_LARGE;
        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.px(20);
        root.setPadding(pad, pad, pad, pad);
        content.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        cover = new View(c);
        cover.setBackground(new CardDrawable(Color.parseColor("#33ffffff"), Theme.cardStroke(), Ui.px(16)));
        LayoutParams covLp = new LayoutParams(Ui.px(120), Ui.px(120));
        root.addView(cover, covLp);
        cover.setOnClickListener(v -> DataHub.get().media().startMediaApp(getContext()));

        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        midLp.leftMargin = pad;
        root.addView(mid, midLp);

        title = new TextView(c);
        title.setTextColor(Theme.textPrimary());
        title.setTextSize((large ? Theme.T_MAIN : Theme.T_TITLE) * Ui.scale);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(1);
        singer = new TextView(c);
        singer.setTextColor(Theme.textSecondary());
        singer.setTextSize(Theme.T_SUB * Ui.scale);
        sourceText = new TextView(c);
        sourceText.setTextColor(Theme.textSecondary());
        sourceText.setTextSize(Theme.T_SUB * Ui.scale);
        mid.addView(title); mid.addView(singer); mid.addView(sourceText);

        progressTrack = new View(c);
        progressTrack.setBackgroundColor(Color.argb(50, 128, 128, 128));
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(6));
        trackLp.topMargin = Ui.px(8);
        mid.addView(progressTrack, trackLp);
        // 进度条可拖动（setValue(1,10,progress) 语义）
        progressTrack.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                // 禁止父级 Workspace 抢占横向滑动（进度拖动优先）
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    || e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
                float f = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, v.getWidth())));
                com.janeluo.launcher.data.DataHub.get().media().seekTo((long) (f * DataHub.get().media.duration));
                return true;
            }
            return true;
        });
        progressBar = new View(c);
        progressBar.setBackgroundColor(Theme.accent());
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(0, Ui.px(6));
        mid.addView(progressBar, barLp);
        progressText = new TextView(c);
        progressText.setTextColor(Theme.textSecondary());
        progressText.setTextSize(Theme.T_SUB * Ui.scale);
        mid.addView(progressText);

        LinearLayout btns = new LinearLayout(c);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER);
        root.addView(btns, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        playBtn = btn(c, "▶", btns, v -> DataHub.get().media().toggle());
        btn(c, "⏮", btns, v -> DataHub.get().media().previous());
        btn(c, "⏭", btns, v -> DataHub.get().media().next());
        // 按钮顺序：上一曲/播放/下一曲
        btns.removeAllViews();
        prevBtn = btn(c, "⏮", btns, v -> DataHub.get().media().previous());
        btns.addView(playBtn);
        nextBtn = btn(c, "⏭", btns, v -> DataHub.get().media().next());
        playBtn.setText("▶");

        showState(ST_LOADING);
        render();
    }

    private TextView btn(Context c, String icon, LinearLayout parent, OnClickListener l) {
        TextView b = new TextView(c);
        b.setText(icon);
        b.setTextSize(26 * Ui.scale);
        b.setTextColor(Theme.textPrimary());
        b.setGravity(Gravity.CENTER);
        int s = Ui.px(72);
        b.setMinimumWidth(s);
        b.setMinimumHeight(s);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        parent.addView(b, lp);
        return b;
    }

    @Override protected int[] acceptIds() {
        return new int[]{EventConstant.MEDIA_INFO, EventConstant.MEDIA_STATE,
                EventConstant.MEDIA_PROGRESS, EventConstant.MEDIA_SOURCE_LIST, EventConstant.MEDIA_LRC};
    }

    @Override protected void onWidgetEvent(int id, Object data) {
        render();
    }

    private void render() {
        MediaState s = DataHub.get().media;
        if (!s.hasData) {
            showState(ST_EMPTY);
            return;
        }
        showContent();
        title.setText(s.name);
        singer.setText(s.singer);
        sourceText.setText(s.sourceName + (s.collected ? "  ★" : "") + "  ▾");
        sourceText.setOnClickListener(v -> showSourcePicker());
        playBtn.setText(s.playing ? "⏸" : "▶");
        long d = Math.max(1, s.duration);
        progressBar.getLayoutParams().width = (int) (progressTrack.getWidth() * (s.progress / (float) d));
        progressBar.requestLayout();
        progressText.setText(fmt(s.progress) + " / " + fmt(s.duration));
        if (s.lrcLine != null && !s.lrcLine.isEmpty() && fav.sizeMode == WidgetSpec.SIZE_LARGE) {
            singer.setText(s.singer + " · " + s.lrcLine);
        }
        cover.getBackground().setAlpha(255);
    }

    /** 音源列表弹窗（key 26 + 主动 (1,18) 语义） */
    private void showSourcePicker() {
        MediaState s = DataHub.get().media;
        DataHub.get().media().requestSourceList();
        java.util.List<String> names = new java.util.ArrayList<>();
        for (MediaState.MediaSource src : s.sources) names.add(src.name);
        if (names.isEmpty()) names.add("暂无可用音源");
        new android.app.AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("选择音源")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    if (which < s.sources.size()) DataHub.get().media().setSource(which);
                })
                .show();
    }

    private static String fmt(long ms) {
        long sec = ms / 1000;
        return String.format("%d:%02d", sec / 60, sec % 60);
    }

    @Override public void onThemeChanged() {
        title.setTextColor(Theme.textPrimary());
        singer.setTextColor(Theme.textSecondary());
        sourceText.setTextColor(Theme.textSecondary());
        progressText.setTextColor(Theme.textSecondary());
        playBtn.setTextColor(Theme.textPrimary());
        if (prevBtn != null) prevBtn.setTextColor(Theme.textPrimary());
        if (nextBtn != null) nextBtn.setTextColor(Theme.textPrimary());
        render();
    }

    @Override protected String emptyText() { return getContext().getString(R.string.state_no_music); }
}

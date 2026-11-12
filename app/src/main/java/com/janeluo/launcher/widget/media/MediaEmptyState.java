package com.janeluo.launcher.widget.media;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 媒体卡空态 / 权限态：
 * - 无会话：给出已安装媒体应用的图标快捷入口，比「打开音乐」一个按钮更接近用户下一步；
 * - 无通知使用权：解释「为什么需要」与「不会收集数据」，只给一个明确动作「去开启」。
 */
public final class MediaEmptyState extends LinearLayout {
    public interface Listener {
        void onOpenApp();
        void onOpenAccess();
        void onSource(int index);
    }

    private final boolean compact;
    private final int maxChips;
    private final FrameLayout badge;
    private final IconView badgeIcon;
    private final TextView title, sub, action;
    private final LinearLayout chips;
    private Listener listener;
    private String chipSignature = "";
    private boolean accessDenied;

    public MediaEmptyState(Context c) { this(c, false); }

    public MediaEmptyState(Context c, boolean compact) {
        super(c);
        this.compact = compact;
        this.maxChips = compact ? 2 : 4;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setPadding(Ui.px(compact ? 12 : 20), Ui.px(compact ? 10 : 14),
                Ui.px(compact ? 12 : 20), Ui.px(compact ? 10 : 14));

        badge = new FrameLayout(c);
        badgeIcon = new IconView(c);
        badgeIcon.icon(Icons.MUSIC).stroke(1.6f).iconScale(compact ? 0.54f : 0.56f);
        badge.addView(badgeIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int badgeSize = Ui.px(compact ? 46 : 62);
        addView(badge, new LinearLayout.LayoutParams(badgeSize, badgeSize));

        title = new TextView(c);
        Design.type(title, compact ? 21f : 27f, Theme.ink(), Design.medium(), -0.01f);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(1);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.px(compact ? 10 : 12);
        addView(title, tlp);

        sub = new TextView(c);
        Design.body(sub, compact ? 12f : 15f, Theme.inkTertiary());
        sub.setGravity(Gravity.CENTER);
        sub.setMaxLines(2);
        sub.setLineSpacing(Ui.px(compact ? 1 : 2), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(compact ? 3 : 4);
        addView(sub, slp);

        chips = new LinearLayout(c);
        chips.setOrientation(HORIZONTAL);
        chips.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.px(compact ? 38 : 48));
        clp.topMargin = Ui.px(compact ? 12 : 16);
        addView(chips, clp);

        action = new TextView(c);
        action.setGravity(Gravity.CENTER);
        Design.label(action, compact ? 13f : 15f, Theme.accentInk());
        action.setMinHeight(Ui.px(compact ? 40 : 52));
        action.setPadding(Ui.px(compact ? 18 : 28), Ui.px(compact ? 9 : 14),
                Ui.px(compact ? 18 : 28), Ui.px(compact ? 9 : 14));
        action.setOnClickListener(v -> {
            if (listener == null) return;
            if (accessDenied) listener.onOpenAccess(); else listener.onOpenApp();
        });
        Design.press(action, 0.96f);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.px(compact ? 10 : 14);
        addView(action, alp);

        applyTheme();
    }

    public void setListener(Listener l) { listener = l; }

    public void bind(MediaState s) {
        boolean denied = s != null && s.accessDenied;
        boolean modeChanged = denied != accessDenied;
        accessDenied = denied;
        if (denied) {
            badgeIcon.icon(Icons.LOCK);
            setText(title, "需要通知使用权");
            setText(sub, compact
                    ? "开启后读取音乐信息与控制播放，不收集数据"
                    : "开启后可读取第三方音乐信息并控制播放，本桌面不会收集任何数据。");
            setText(action, "去开启");
        } else {
            badgeIcon.icon(Icons.MUSIC);
            setText(title, "听点什么");
            setText(sub, "打开音乐应用，或继续上次播放");
            setText(action, "打开音乐");
        }

        int count = s == null ? 0 : Math.min(maxChips, s.sources.size());
        StringBuilder sig = new StringBuilder(denied ? "1" : "0");
        for (int i = 0; i < count; i++) {
            MediaState.MediaSource src = s.sources.get(i);
            sig.append('|').append(src.pkg).append(':').append(src.name);
        }
        if (!sig.toString().equals(chipSignature)) {
            chipSignature = sig.toString();
            rebuildChips(s, count);
        }
        // 有应用快捷入口时不再堆一个大按钮；权限态始终保留「去开启」
        action.setVisibility(denied || count == 0 ? VISIBLE : GONE);
        if (modeChanged) applyTheme();
    }

    private static void setText(TextView tv, String text) {
        CharSequence old = tv.getText();
        if (old == null || !text.contentEquals(old)) tv.setText(text);
    }

    private void rebuildChips(MediaState s, int count) {
        chips.removeAllViews();
        chips.setVisibility(count == 0 ? GONE : VISIBLE);
        if (s == null) return;
        for (int i = 0; i < count; i++) {
            final int index = i;
            MediaState.MediaSource src = s.sources.get(i);
            LinearLayout chip = new LinearLayout(getContext());
            chip.setOrientation(HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(Ui.px(compact ? 8 : 10), Ui.px(compact ? 4 : 6),
                    Ui.px(compact ? 10 : 14), Ui.px(compact ? 4 : 6));
            chip.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(compact ? 19 : 24)),
                    Ui.px(compact ? 19 : 24), 0x22FFFFFF));
            AppIconView icon = new AppIconView(getContext());
            icon.setBitmap(src.icon);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    Ui.px(compact ? 18 : 24), Ui.px(compact ? 18 : 24));
            ilp.rightMargin = Ui.px(compact ? 6 : 8);
            chip.addView(icon, ilp);
            TextView name = new TextView(getContext());
            name.setText(TextUtils.isEmpty(src.name) ? "音乐" : src.name);
            Design.label(name, compact ? 12f : 14f, Theme.inkSecondary());
            name.setMaxLines(1);
            chip.addView(name);
            chip.setContentDescription("打开" + (TextUtils.isEmpty(src.name) ? "音乐应用" : src.name));
            chip.setOnClickListener(v -> {
                if (listener != null) listener.onSource(index);
            });
            Design.press(chip, 0.95f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.px(compact ? 38 : 48));
            if (i > 0) lp.leftMargin = Ui.px(compact ? 6 : 8);
            chips.addView(chip, lp);
        }
    }

    public void applyTheme() {
        badge.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(compact ? 23 : 31)));
        badgeIcon.color(accessDenied ? Theme.warn() : Theme.inkSecondary());
        title.setTextColor(Theme.ink());
        sub.setTextColor(Theme.inkTertiary());
        action.setTextColor(Theme.accentInk());
        action.setBackground(Design.ripple(Design.roundRect(Theme.accent(), Ui.px(compact ? 20 : 22)),
                Ui.px(compact ? 20 : 22), 0x33FFFFFF));
        for (int i = 0; i < chips.getChildCount(); i++) {
            View v = chips.getChildAt(i);
            if (v instanceof LinearLayout) {
                v.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(compact ? 19 : 24)),
                        Ui.px(compact ? 19 : 24), 0x22FFFFFF));
                View name = ((LinearLayout) v).getChildAt(1);
                if (name instanceof TextView) ((TextView) name).setTextColor(Theme.inkSecondary());
            }
        }
        invalidate();
    }
}

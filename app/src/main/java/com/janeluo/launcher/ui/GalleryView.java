package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 小组件画廊（P3，2026-11-06 重构；2026-11-12 连续添加）：
 * 暗色全屏、胶囊页签、4 列玻璃预览卡。
 * 添加后不再关闭画廊（对标鸿蒙连续放置）：角标即时刷新 + 底部提示条 + 「返回编辑」。
 */
public class GalleryView extends FrameLayout {
    private final HomeActivity home;
    private final LinearLayout tabs;
    private final GridView grid;
    private final LinearLayout hintBar;
    private int currentTab = 0;
    private List<Item> gridItems = new ArrayList<>();
    private android.widget.BaseAdapter gridAdapter;
    private static final String[] TABS = {"推荐", "车辆", "媒体", "信息", "快捷"};

    public GalleryView(HomeActivity home) {
        super(home);
        this.home = home;
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0A0E16, 0xFF05070C});
        setBackground(bg);
        setClickable(true);

        LinearLayout root = new LinearLayout(home);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(44), Ui.px(24), Ui.px(44), Ui.px(20));
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(80)));

        LinearLayout titleBox = new LinearLayout(home);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(titleBox, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        TextView title = new TextView(home);
        title.setText(R.string.gallery_title);
        Design.type(title, 36f, Theme.onDarkPrimary(), Design.light(), -0.02f);
        titleBox.addView(title);
        TextView sub = new TextView(home);
        sub.setText("挑选并添加到桌面");
        Design.body(sub, 13f, Theme.onDarkSecondary());
        titleBox.addView(sub);

        FrameLayout close = new FrameLayout(home);
        close.setBackground(Design.ripple(Design.roundRect(0x1AFFFFFF, Ui.px(26)),
                Ui.px(26), 0x22FFFFFF));
        IconView x = new IconView(home);
        x.icon(Icons.CLOSE).stroke(2f).color(Theme.onDarkPrimary()).iconScale(0.42f);
        close.addView(x, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        close.setOnClickListener(v -> home.closeOverlay());
        head.addView(close, new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64)));
        Design.press(close, 0.9f);

        tabs = new LinearLayout(home);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(64));
        tlp.topMargin = Ui.px(6);
        root.addView(tabs, tlp);

        grid = new GridView(home);
        grid.setNumColumns(4);
        grid.setVerticalSpacing(Ui.px(14));
        grid.setHorizontalSpacing(Ui.px(14));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        grid.setClipToPadding(false);
        grid.setPadding(0, Ui.px(14), 0, 0);
        root.addView(grid, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        // 底部提示条（M4 连续添加）：首次添加后浮现，可继续选择或一键返回编辑
        hintBar = new LinearLayout(home);
        hintBar.setOrientation(LinearLayout.HORIZONTAL);
        hintBar.setGravity(Gravity.CENTER_VERTICAL);
        hintBar.setPadding(Ui.px(20), Ui.px(8), Ui.px(10), Ui.px(8));
        hintBar.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(26)));
        TextView hint = new TextView(home);
        hint.setText(R.string.gallery_added_hint);
        Design.body(hint, 14f, Theme.onDarkSecondary());
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        hintBar.addView(hint, hlp);
        LinearLayout back = new LinearLayout(home);
        back.setOrientation(LinearLayout.HORIZONTAL);
        back.setGravity(Gravity.CENTER);
        back.setPadding(Ui.px(20), 0, Ui.px(22), 0);
        back.setBackground(Design.ripple(Design.roundRect(Theme.accent(), Ui.px(24)), Ui.px(24), 0x33FFFFFF));
        IconView backIcon = new IconView(home);
        backIcon.icon(Icons.CHECK).stroke(2f).color(Theme.accentInk()).iconScale(0.44f);
        back.addView(backIcon, new LinearLayout.LayoutParams(Ui.px(18), Ui.px(18)));
        TextView backText = new TextView(home);
        backText.setText(R.string.gallery_back_edit);
        Design.label(backText, 15f, Theme.accentInk());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.px(8);
        back.addView(backText, blp);
        back.setOnClickListener(v -> home.closeOverlay());
        Design.press(back, 0.94f);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(52));
        hintBar.addView(back, backLp);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(68));
        hintLp.topMargin = Ui.px(14);
        hintBar.setVisibility(GONE);
        hintBar.setAlpha(0f);
        root.addView(hintBar, hintLp);

        refreshTabs();
        refreshGrid();
    }

    private void refreshTabs() {
        tabs.removeAllViews();
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            boolean active = i == currentTab;
            TextView chip = new TextView(getContext());
            chip.setText(TABS[i]);
            Design.label(chip, 16f, active ? Theme.accent() : Theme.onDarkSecondary());
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.px(22), 0, Ui.px(22), 0);
            chip.setBackground(active
                    ? Design.roundRect(Theme.accentSoft(0x2E), Ui.px(22))
                    : Design.roundRect(0x00000000, Ui.px(22)));
            chip.setOnClickListener(v -> {
                currentTab = idx;
                refreshTabs();
                refreshGrid();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, Ui.px(52));
            lp.rightMargin = Ui.px(10);
            tabs.addView(chip, lp);
            Design.press(chip, 0.94f);
        }
    }

    private void refreshGrid() {
        gridItems = listItems();
        if (gridAdapter != null) {
            gridAdapter.notifyDataSetChanged(); // 连续添加：只刷数据，不重建（保留滚动位置）
            return;
        }
        gridAdapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return gridItems.size(); }
            @Override public Object getItem(int position) { return gridItems.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public android.view.View getView(int position, android.view.View convertView, android.view.ViewGroup parent) {
                Item it = gridItems.get(position);
                FrameLayout cell = new FrameLayout(getContext());
                cell.setPadding(Ui.px(4), Ui.px(4), Ui.px(4), Ui.px(4));

                FrameLayout preview = new FrameLayout(getContext());
                preview.setBackground(new SurfaceDrawable(Theme.LEVEL_CARD, Ui.px(18)));
                cell.addView(preview, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, Ui.px(196)));

                LinearLayout inner = new LinearLayout(getContext());
                inner.setOrientation(LinearLayout.VERTICAL);
                inner.setGravity(Gravity.CENTER);
                preview.addView(inner, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                FrameLayout iconChip = new FrameLayout(getContext());
                iconChip.setBackground(Design.roundRect(0x1FFFFFFF, Ui.px(24)));
                inner.addView(iconChip, new LinearLayout.LayoutParams(Ui.px(68), Ui.px(68)));
                IconView icon = new IconView(getContext());
                icon.icon(iconFor(it.type)).stroke(1.7f)
                        .color(Theme.accent()).iconScale(0.46f);
                iconChip.addView(icon, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                TextView name = new TextView(getContext());
                name.setText(WidgetSpec.typeLabel(it.type));
                Design.label(name, 18f, Theme.onDarkPrimary());
                name.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                nlp.topMargin = Ui.px(12);
                inner.addView(name, nlp);

                TextView size = new TextView(getContext());
                size.setText(WidgetSpec.sizeLabelFor(it.type, it.sizeMode));
                Design.body(size, 14f, Theme.onDarkSecondary());
                size.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                slp.topMargin = Ui.px(3);
                inner.addView(size, slp);

                // 真实跨度预览：12×3 迷你网格高亮将要占用的格子，比三条骨架条更能说明尺寸
                SizeGridPreview grid = new SizeGridPreview(getContext());
                grid.setSpan(spanFor(it.type, it.sizeMode)[0], spanFor(it.type, it.sizeMode)[1]);
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                        Ui.px(132), Ui.px(30));
                glp.topMargin = Ui.px(12);
                inner.addView(grid, glp);

                if (it.count > 0) {
                    TextView badge = new TextView(getContext());
                    badge.setText(it.count > 1
                            ? getContext().getString(R.string.gallery_added_badge_n, it.count)
                            : getContext().getString(R.string.gallery_added_badge));
                    Design.label(badge, 12f, Theme.accent());
                    badge.setGravity(Gravity.CENTER);
                    badge.setPadding(Ui.px(10), Ui.px(4), Ui.px(10), Ui.px(4));
                    badge.setBackground(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(11)));
                    FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                            Gravity.TOP | Gravity.END);
                    blp.rightMargin = Ui.px(10);
                    blp.topMargin = Ui.px(10);
                    preview.addView(badge, blp);
                }
                // 加号始终可见：即使已添加，也能明确表达「再放一个」
                FrameLayout plus = new FrameLayout(getContext());
                plus.setBackground(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(20)));
                IconView pi = new IconView(getContext());
                pi.icon(Icons.PLUS).stroke(2f).color(Theme.accent()).iconScale(0.42f);
                plus.addView(pi, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                        Ui.px(44), Ui.px(44), Gravity.BOTTOM | Gravity.END);
                plp.rightMargin = Ui.px(10);
                plp.bottomMargin = Ui.px(10);
                preview.addView(plus, plp);

                if (it.disabled) cell.setAlpha(0.38f);
                cell.setOnClickListener(v -> {
                    if (it.disabled) {
                        home.toast(getContext().getString(R.string.gallery_unsupported));
                        return;
                    }
                    LauncherDb.Favorite f = new LauncherDb.Favorite();
                    f.itemType = 0; f.widgetType = it.type; f.sizeMode = it.sizeMode;
                    home.addWidget(f);
                    // 连续添加（M4）：不关画廊，角标即时刷新 + 底部提示浮现；
                    // 关闭交给「返回编辑」按钮 / 右上角关闭 / BACK，落位感知在返回时脉冲指引
                    refreshGrid();
                    showHint();
                });
                Design.press(cell, 0.96f);
                return cell;
            }
        };
        grid.setAdapter(gridAdapter);
    }

    /** 添加成功后浮现底部提示条（淡入，仅首次）。 */
    private void showHint() {
        if (hintBar.getVisibility() == VISIBLE) return;
        hintBar.setVisibility(VISIBLE);
        hintBar.animate().alpha(1f).setDuration(200)
                .setInterpolator(Design.easeOut()).start();
    }

    private static String iconFor(int type) {
        switch (type) {
            case WidgetSpec.TYPE_NAVI: return Icons.NAV;
            case WidgetSpec.TYPE_MEDIA: return Icons.MUSIC;
            case WidgetSpec.TYPE_WEATHER: return Icons.WIND;
            case WidgetSpec.TYPE_CLOCK: return Icons.CLOCK;
            case WidgetSpec.TYPE_VEHICLE: return Icons.CAR;
            case WidgetSpec.TYPE_TIRE: return Icons.TIRE;
            case WidgetSpec.TYPE_BT: return Icons.BT;
            case WidgetSpec.TYPE_RECENT: return Icons.APPS;
            case WidgetSpec.TYPE_QUICK: return Icons.SETTINGS;
            case WidgetSpec.TYPE_OFFROAD: return Icons.OFFROAD;
            case WidgetSpec.TYPE_STATUS: return Icons.GAUGE;
            case WidgetSpec.TYPE_ENERGY: return Icons.BOLT;
            default: return Icons.APPS;
        }
    }

    private static final class Item {
        int type, sizeMode, count;
        boolean added, disabled;
    }

    private List<Item> listItems() {
        List<Item> out = new ArrayList<>();
        boolean carAvail = DataHub.get().carAvailable() || DataHub.get().demoActive();
        java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        for (LauncherDb.Favorite fav : LauncherDb.get(getContext()).loadFavorites()) {
            String key = fav.widgetType + ":" + fav.sizeMode;
            Integer old = counts.get(key);
            counts.put(key, old == null ? 1 : old + 1);
        }
        int[] types = {WidgetSpec.TYPE_MEDIA, WidgetSpec.TYPE_NAVI, WidgetSpec.TYPE_WEATHER,
                WidgetSpec.TYPE_CLOCK, WidgetSpec.TYPE_VEHICLE, WidgetSpec.TYPE_TIRE,
                WidgetSpec.TYPE_OFFROAD, WidgetSpec.TYPE_BT, WidgetSpec.TYPE_RECENT,
                WidgetSpec.TYPE_QUICK, WidgetSpec.TYPE_ENERGY};
        for (int type : types) {
            int tab = WidgetSpec.galleryTab(type);
            if (currentTab != 0 && tab != currentTab) continue;
            for (int size : WidgetSpec.supportedSizes(type)) {
                Item it = new Item();
                it.type = type; it.sizeMode = size;
                it.disabled = !carAvail && (type == WidgetSpec.TYPE_VEHICLE || type == WidgetSpec.TYPE_TIRE
                        || type == WidgetSpec.TYPE_OFFROAD || type == WidgetSpec.TYPE_ENERGY);
                Integer count = counts.get(type + ":" + size);
                it.count = count == null ? 0 : count;
                it.added = it.count > 0;
                out.add(it);
            }
        }
        return out;
    }

    private static int[] spanFor(int type, int sizeMode) {
        return new int[]{WidgetSpec.spanXFor(type, sizeMode), WidgetSpec.spanYFor(type, sizeMode)};
    }

    /** 12×3 迷你网格：高亮该组件实际占用的跨度。 */
    static final class SizeGridPreview extends View {
        private int sx = 2, sy = 1;
        private final android.graphics.Paint base = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint on = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();

        SizeGridPreview(Context c) { super(c); }

        void setSpan(int x, int y) {
            sx = Math.max(1, Math.min(12, x));
            sy = Math.max(1, Math.min(3, y));
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float gap = Ui.px(3);
            float cw = (getWidth() - gap * 11) / 12f;
            float ch = (getHeight() - gap * 2) / 3f;
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 12; x++) {
                    float l = x * (cw + gap);
                    float t = y * (ch + gap);
                    r.set(l, t, l + cw, t + ch);
                    boolean lit = x < sx && y < sy;
                    base.setColor(0x1AFFFFFF);
                    canvas.drawRoundRect(r, Ui.px(2), Ui.px(2), base);
                    if (lit) {
                        on.setColor(Design.alpha(Theme.accent(), 150));
                        canvas.drawRoundRect(r, Ui.px(2), Ui.px(2), on);
                    }
                }
            }
        }
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
            home.closeOverlay();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}

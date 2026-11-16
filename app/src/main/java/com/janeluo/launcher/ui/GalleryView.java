package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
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
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 小组件画廊（2026-11-16 v6.1 规范化）：
 *
 * - 跟随明暗主题：背景是可读的深空/浅色渐变 + 低透明度强调色氛围光，卡片用三级表面；
 *   文字改用 ink/inkSecondary，修掉浅色下「白卡白字」；
 * - 6 档字阶：标题 34、页签/卡名 22/18、尺寸与角标 16，不再出现 12/13/14；
 * - 卡片改为横向「图标 + 名称/尺寸 + 12×3 跨度预览 + 加号」结构，4 列 × 3 行整屏可见；
 * - 触控：加号 56、页签 52、卡片整块可点，均 ≥48dp；连续添加后角标即时刷新；
 * - 动效克制：按压 0.985、提示条 160ms 淡入，不做错峰/回弹。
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
    /** 卡片高度（设计 px）：4 列 × 156 + 间距后可在 720 高内完整显示三行。 */
    private static final int CARD_H = 156;

    public GalleryView(HomeActivity home) {
        super(home);
        this.home = home;
        addView(new Backdrop(home), new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setClickable(true);

        LinearLayout root = new LinearLayout(home);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(50), Ui.px(20), Ui.px(50), Ui.px(16));
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---------- 标题区：34 Medium（不再用 Light，避免细笔画在壁纸上发虚） ----------
        LinearLayout head = new LinearLayout(home);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(68)));

        LinearLayout titleBox = new LinearLayout(home);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(titleBox, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        TextView title = new TextView(home);
        title.setText(R.string.gallery_title);
        Design.type(title, Design.T_RAIL, Theme.ink(), Design.medium(), -0.02f);
        titleBox.addView(title);
        TextView sub = new TextView(home);
        sub.setText(R.string.gallery_subtitle);
        Design.body(sub, Design.T_MICRO, Theme.inkTertiary());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(4);
        titleBox.addView(sub, slp);

        FrameLayout close = new FrameLayout(home);
        close.setBackground(Design.ripple(Design.roundRect(Theme.chipBg(), Ui.px(32)),
                Ui.px(32), 0x22FFFFFF));
        IconView x = new IconView(home);
        x.icon(Icons.CLOSE).stroke(2f).color(Theme.ink()).iconScale(0.42f);
        close.addView(x, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        close.setContentDescription("关闭");
        close.setOnClickListener(v -> {
            Design.tick(close);
            home.closeOverlay();
        });
        head.addView(close, new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64)));
        Design.press(close, 0.94f);

        // ---------- 页签：18px、52 高、左侧排列 ----------
        tabs = new LinearLayout(home);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(56));
        tlp.topMargin = Ui.px(6);
        root.addView(tabs, tlp);

        View divider = new View(home);
        divider.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
        dlp.topMargin = Ui.px(4);
        root.addView(divider, dlp);

        grid = new GridView(home);
        grid.setNumColumns(4);
        grid.setVerticalSpacing(Ui.px(16));
        grid.setHorizontalSpacing(Ui.px(16));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        grid.setClipToPadding(false);
        // 右侧留 12：滚动条画在留白里，不压第四列卡片边线
        grid.setPadding(0, Ui.px(12), Ui.px(12), 0);
        grid.setVerticalScrollBarEnabled(true);
        grid.setScrollbarFadingEnabled(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(grid, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        // ---------- 底部提示条（连续添加）：主题表面 + 16px 文案 ----------
        hintBar = new LinearLayout(home);
        hintBar.setOrientation(LinearLayout.HORIZONTAL);
        hintBar.setGravity(Gravity.CENTER_VERTICAL);
        hintBar.setPadding(Ui.px(20), Ui.px(8), Ui.px(10), Ui.px(8));
        hintBar.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(26)));
        hintBar.setElevation(Ui.px(8));
        TextView hint = new TextView(home);
        hint.setText(R.string.gallery_added_hint);
        Design.body(hint, Design.T_MICRO, Theme.inkSecondary());
        hintBar.addView(hint, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout back = new LinearLayout(home);
        back.setOrientation(LinearLayout.HORIZONTAL);
        back.setGravity(Gravity.CENTER);
        back.setPadding(Ui.px(18), 0, Ui.px(20), 0);
        back.setBackground(Design.ripple(Design.roundRect(Theme.accent(), Ui.px(24)),
                Ui.px(24), 0x33FFFFFF));
        IconView backIcon = new IconView(home);
        backIcon.icon(Icons.CHECK).stroke(2f).color(Theme.accentInk()).iconScale(0.44f);
        back.addView(backIcon, new LinearLayout.LayoutParams(Ui.px(18), Ui.px(18)));
        TextView backText = new TextView(home);
        backText.setText(R.string.gallery_back_edit);
        Design.label(backText, Design.T_LABEL, Theme.accentInk());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.px(8);
        back.addView(backText, blp);
        back.setOnClickListener(v -> {
            Design.tick(back);
            home.closeOverlay();
        });
        Design.press(back, 0.94f);
        hintBar.addView(back, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(52)));

        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(68));
        hintLp.topMargin = Ui.px(12);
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
            Design.label(chip, Design.T_LABEL, active ? Theme.accent() : Theme.inkSecondary());
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.px(24), 0, Ui.px(24), 0);
            chip.setBackground(active
                    ? Design.roundRect(Theme.accentSoft(0x2A), Ui.px(26))
                    : Design.roundRect(0x00000000, Ui.px(26)));
            chip.setOnClickListener(v -> {
                Design.tick(chip);
                currentTab = idx;
                refreshTabs();
                refreshGrid();
                grid.setSelection(0);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, Ui.px(52));
            lp.rightMargin = Ui.px(10);
            tabs.addView(chip, lp);
            Design.press(chip, 0.96f);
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
                Context c = getContext();
                FrameLayout cell = new FrameLayout(c);
                cell.setPadding(Ui.px(3), Ui.px(3), Ui.px(3), Ui.px(3));

                FrameLayout preview = new FrameLayout(c);
                preview.setBackground(new SurfaceDrawable(Theme.LEVEL_CARD, Ui.px(Design.R_CARD)));
                cell.addView(preview, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, Ui.px(CARD_H)));

                // 横向三段：图标 / 文案（名称 + 尺寸 + 角标 + 跨度预览）/ 加号
                LinearLayout row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.px(20), 0, Ui.px(20), 0);
                preview.addView(row, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                FrameLayout iconChip = new FrameLayout(c);
                iconChip.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(18)));
                row.addView(iconChip, new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64)));
                IconView icon = new IconView(c);
                icon.icon(iconFor(it.type)).stroke(1.7f)
                        .color(Theme.accent()).iconScale(0.46f);
                iconChip.addView(icon, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                LinearLayout content = new LinearLayout(c);
                content.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                        LayoutParams.WRAP_CONTENT, 1f);
                clp.leftMargin = Ui.px(16);
                row.addView(content, clp);

                TextView name = new TextView(c);
                name.setText(WidgetSpec.typeLabel(it.type));
                Design.label(name, Design.T_BODY, Theme.ink());
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                content.addView(name);

                LinearLayout meta = new LinearLayout(c);
                meta.setOrientation(LinearLayout.HORIZONTAL);
                meta.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                mlp.topMargin = Ui.px(3);
                content.addView(meta, mlp);

                String sizeText = it.disabled
                        ? c.getString(R.string.gallery_size_unavailable)
                        : WidgetSpec.sizeLabelFor(it.type, it.sizeMode);
                TextView size = new TextView(c);
                size.setText(sizeText);
                Design.body(size, Design.T_MICRO, Theme.inkSecondary());
                size.setSingleLine(true);
                meta.addView(size);

                if (it.count > 0) {
                    TextView badge = new TextView(c);
                    badge.setText(it.count > 1
                            ? c.getString(R.string.gallery_added_badge_n, it.count)
                            : c.getString(R.string.gallery_added_badge));
                    Design.label(badge, Design.T_MICRO, Theme.accent());
                    badge.setGravity(Gravity.CENTER);
                    badge.setSingleLine(true);
                    badge.setPadding(Ui.px(9), Ui.px(3), Ui.px(9), Ui.px(3));
                    badge.setBackground(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(12)));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    blp.leftMargin = Ui.px(10);
                    meta.addView(badge, blp);
                }

                // 真实跨度预览：12×3 迷你网格高亮将要占用的格子
                int[] span = spanFor(it.type, it.sizeMode);
                SizeGridPreview footprint = new SizeGridPreview(c);
                footprint.setSpan(span[0], span[1]);
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                        Ui.px(144), Ui.px(28));
                glp.topMargin = Ui.px(10);
                content.addView(footprint, glp);

                // 加号始终可见：即使已添加，也能明确表达「再放一个」；56 ≥ 48dp
                FrameLayout plus = new FrameLayout(c);
                plus.setBackground(Design.roundRect(Theme.accentSoft(0x2A), Ui.px(28)));
                IconView pi = new IconView(c);
                pi.icon(Icons.PLUS).stroke(2f).color(Theme.accent()).iconScale(0.42f);
                plus.addView(pi, new FrameLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.px(56), Ui.px(56));
                plp.leftMargin = Ui.px(12);
                row.addView(plus, plp);

                if (it.disabled) cell.setAlpha(0.45f);
                String addedCd = it.count > 0
                        ? c.getString(R.string.gallery_cd_add_more, it.count)
                        : c.getString(R.string.gallery_cd_add);
                cell.setContentDescription(WidgetSpec.typeLabel(it.type) + "，" + sizeText
                        + "，" + (it.disabled ? c.getString(R.string.gallery_cd_unavailable) : addedCd));

                cell.setOnClickListener(v -> {
                    Design.tick(cell);
                    if (it.disabled) {
                        home.toast(c.getString(R.string.gallery_unsupported));
                        return;
                    }
                    LauncherDb.Favorite f = new LauncherDb.Favorite();
                    f.itemType = 0; f.widgetType = it.type; f.sizeMode = it.sizeMode;
                    home.addWidget(f, true); // 画廊自带底部提示条，抑制重复 Toast
                    LocalStats.bump(home, "gallery_add");
                    // 连续添加：不关画廊，角标即时刷新 + 底部提示浮现；
                    // 关闭交给「返回编辑」/ 右上角关闭 / BACK，落位感知在返回时脉冲指引
                    refreshGrid();
                    showHint();
                });
                Design.press(cell, 0.985f);
                return cell;
            }
        };
        grid.setAdapter(gridAdapter);
    }

    /** 添加成功后浮现底部提示条（淡入，仅首次）。 */
    private void showHint() {
        if (hintBar.getVisibility() == VISIBLE) return;
        hintBar.setVisibility(VISIBLE);
        hintBar.animate().alpha(1f).setDuration(Design.DUR_BASE)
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
        // 状态轨是常驻 chrome（addWidget 会直接 return），不在画廊里作为可添加项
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

    /**
     * 画廊背景：纵向主题渐变 + 右上低透明度强调色氛围光。
     * 不依赖壁纸模糊（API 28 无 RenderEffect），保持浮层可读且与卡片表面同一套「光+材质」语言。
     */
    private static final class Backdrop extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);

        Backdrop(Context c) { super(c); }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            boolean dark = Theme.isDark();
            fill.setShader(new LinearGradient(0, 0, 0, h,
                    dark ? 0xFF0B0F17 : 0xFFF7FAFE,
                    dark ? 0xFF05070C : 0xFFE7EDF6, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, fill);
            glow.setShader(new RadialGradient(w * 0.82f, -h * 0.18f, w * 0.62f,
                    new int[]{Design.alpha(Theme.accent(), dark ? 0x22 : 0x14),
                            Design.alpha(Theme.accent(), 0)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, glow);
        }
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
                    // 深色卡片上用更强的白，否则 12×3 底格几乎融进表面
                    base.setColor(Theme.isDark() ? Theme.chipBgStrong() : Theme.chipBg());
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

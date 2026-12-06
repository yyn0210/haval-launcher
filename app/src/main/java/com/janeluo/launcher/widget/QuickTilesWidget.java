package com.janeluo.launcher.widget;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 快捷开关（SMALL，2×1，290×170px @1920×720）：可自定义的空调/座椅快捷开关阵列。
 *
 * <h3>2026-12-03 PRODUCT-3 视觉重做（取代 PRODUCT-8 的「薄标题行 + 4 个灰底磁贴」）</h3>
 * 设计命题：卡片只有 2×1，却要同时容纳「编辑入口」和「4 个可读的功能项」。上一版把 48px
 * 让给一条只有小铅笔的空标题带，磁贴被压到 ~53px 且 4 个灰底方块让卡片像设置了边框的
 * 迷你设置页。本版：
 * <ul>
 *   <li>标题带 40px：左侧 12sp {@code 快捷控制} 眉标 + 右侧 18dp 低干扰铅笔（命中区 40px）。
 *       眉标承担层级与「这里可以调」的语义，铅笔不再孤零零悬在空白带里；</li>
 *   <li>磁贴不再有常驻灰底：卡片玻璃表面即容器，只有开启态出现 {@code accentSoft} 圆角药丸，
 *       4 个功能项在 2×2 网格里「悬浮」而不是「嵌 4 个盒子」；</li>
 *   <li>磁贴内部改为「图标左 + 名称右 + 状态徽标最右」，名称单行 15sp 完整可读
 *       （主驾加热/副驾通风 等 4 字），不会折行；座椅档位用 1/2/3 徽标、循环用 内/外/A 徽标，
 *       不再把档位塞进名称；</li>
 *   <li>4 个功能项占满 2×2，无第 5 格、无空列；1/2/3 项时自适应（单列/双列/2+1），不溢出。</li>
 * </ul>
 *
 * <h3>可选项模型（以仓库实际代码为准，来自 {@link HvacBridge} / {@link HvacState}）</h3>
 * 分组：除霜（前除霜、后除霜）、空调（A/C、自动、循环、双区同步）、
 * 座椅（主驾加热、副驾加热、主驾通风、副驾通风）。全部为 {@code car.*} 已有键；
 * 温度/风量为连续量（步进器），不适合开关磁贴，不纳入。
 * <b>去掉</b>氛围灯与方向盘（人工要求）。<b>最多显示 4 个</b>（卡片容量），
 * 默认：前除霜 / A/C / 主驾加热 / 主驾通风。
 *
 * <h3>持久化</h3>
 * 复用 {@link LauncherDb} settings 表：键 {@code quick_tiles.visible.<favorites._id>}，
 * 逗号分隔磁贴 id；空串=全部隐藏；键缺省=默认 4 项；未知/已下线 id（ambient、wheel_heat）丢弃。
 * 重启车机应用后保持。不新增存储层、不改后端。
 */
public class QuickTilesWidget extends WidgetCard {

    // ---------------- 磁贴模型 ----------------

    private static final int KIND_TOGGLE = 0; // 二态开关
    private static final int KIND_LEVEL = 1;  // 0..3 档位（点击循环）
    private static final int KIND_CYCLE = 2;  // 内/外/自动 AQS 三态

    private static final class Tile {
        final String id, group, label, icon;
        final int kind;
        Tile(String id, String group, String label, String icon, int kind) {
            this.id = id; this.group = group; this.label = label; this.icon = icon; this.kind = kind;
        }
    }

    private static final String G_DEFROST = "除霜", G_CLIMATE = "空调", G_SEAT = "座椅";

    /** 可选项清单：顺序固定（编辑列表与持久化都按此顺序）。 */
    private static final Tile[] ALL_TILES = {
            new Tile("front_defrost", G_DEFROST, "前除霜", Icons.DEFROST, KIND_TOGGLE),
            new Tile("rear_defrost", G_DEFROST, "后除霜", Icons.DEFROST, KIND_TOGGLE),

            new Tile("ac", G_CLIMATE, "A/C", Icons.SNOW, KIND_TOGGLE),
            new Tile("auto", G_CLIMATE, "自动", Icons.REFRESH, KIND_TOGGLE),
            new Tile("cycle", G_CLIMATE, "循环", Icons.WIND, KIND_CYCLE),
            new Tile("sync", G_CLIMATE, "双区同步", Icons.TEMP, KIND_TOGGLE),

            new Tile("seat_heat_d", G_SEAT, "主驾加热", Icons.SEAT, KIND_LEVEL),
            new Tile("seat_heat_p", G_SEAT, "副驾加热", Icons.SEAT, KIND_LEVEL),
            new Tile("seat_vent_d", G_SEAT, "主驾通风", Icons.FAN, KIND_LEVEL),
            new Tile("seat_vent_p", G_SEAT, "副驾通风", Icons.FAN, KIND_LEVEL),
    };

    private static final String[] GROUPS = {G_DEFROST, G_CLIMATE, G_SEAT};

    /** 默认显示 4 项：前除霜 / A/C / 主驾加热 / 主驾通风（每类各一，覆盖除雾、制冷、冬夏座椅）。 */
    private static final String[] DEFAULT_IDS = {
            "front_defrost", "ac", "seat_heat_d", "seat_vent_d",
    };

    /** 卡片最多同时显示的功能项数（2×1 卡片的 2×2 容量）。 */
    private static final int MAX_VISIBLE = 4;

    /** 无按钮态组件图标。 */
    private static final String COMPONENT_ICON = Icons.SETTINGS;

    // ---------------- 视觉度量（设计像素，经 Ui.px 缩放） ----------------

    private static final float OUTER_L = 10f, OUTER_T = 8f, OUTER_R = 10f, OUTER_B = 8f;
    /** 眉标 + 编辑键所在标题带高度（40px：铅笔命中区同高，不侵占磁贴）。 */
    private static final float HEADER_H = 40f;
    /** 标题带与网格/编辑列表之间的呼吸。 */
    private static final float HEADER_GAP = 2f;
    /** 磁贴间距。 */
    private static final float TILE_GAP = 6f;
    /** 磁贴内图标（20dp：4 字名称+档位徽标在 132px 宽磁贴内仍有余量）。 */
    /** 图标槽（开启态圆章 / 关闭态占位）：26 -> 30dp。 */
    private static final float TILE_ICON_CHIP_DP = 30f;
    /** 图标视图 20dp + 0.9 = 实际 18dp 线稿（旧版 16*0.62≈10dp，这是「看不清」的根因）。 */
    private static final float TILE_ICON_VIEW_DP = 20f, TILE_ICON_SCALE = 0.9f;
    /** 磁贴名称字号（15sp：4 个汉字完整可读，单行）。 */
    private static final float TILE_LABEL_SP = 14f;
    /** 编辑铅笔视觉尺寸（18dp；命中区由标题带提供）。 */
    private static final float EDIT_ICON_DP = 18f;
    /** 编辑键命中区（标题带 40px；车机触控下的小目标取舍见设计文档）。 */
    private static final float EDIT_HIT = 40f;
    /** 无按钮态放大组件图标。 */
    private static final float EMPTY_ICON_DP = 46f;

    /** 持久化：LauncherDb settings 表键前缀（按 favorites._id 区分组件实例）。 */
    private static final String PREFS_PREFIX = "quick_tiles.visible.";

    private final LinearLayout root;
    /** 卡片内容根（TouchDelegate 挂在这里，坐标=卡片坐标）。 */
    private final LinearLayout outer;
    /** 编辑铅笔视图（TouchDelegate 目标）。 */
    private View editView;
    private IconView editIcon;
    /** 眉标（主题切换时需要单独重着色：标题带只在构造时创建，不随 render() 重建）。 */
    private TextView eyebrow;
    private boolean editing;
    private List<String> visibleIds;

    /** 铅笔扩展热区宽度（视觉仍 40，热区 72；向标题带左侧/上方扩，不压磁贴）。 */
    private static final float EDIT_HIT_EXPANDED = 72f;

    public QuickTilesWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);

        outer = new LinearLayout(c);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(Ui.px(OUTER_L), Ui.px(OUTER_T), Ui.px(OUTER_R), Ui.px(OUTER_B));
        content.addView(outer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---- 标题带：左眉标 + 右编辑铅笔（不占磁贴格、不遮挡磁贴）----
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, 0);

        eyebrow = new TextView(c);
        eyebrow.setText("快捷控制");
        // 对比度修正：12sp inkSecondary 在深色卡片上实测偏灰，提到 ink（深 #F3F6FB / 浅 #0C1320）
        Design.label(eyebrow, 13f, Theme.ink());
        eyebrow.setLetterSpacing(0.06f);
        eyebrow.setSingleLine(true);
        header.addView(eyebrow, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        header.addView(buildEditButton(c),
                new LinearLayout.LayoutParams(Ui.px(EDIT_HIT), Ui.px(EDIT_HIT)));
        outer.addView(header, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(HEADER_H)));

        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBaselineAligned(false);
        LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        rootLp.topMargin = Ui.px(HEADER_GAP);
        outer.addView(root, rootLp);

        visibleIds = loadVisible();

        showContent();
        render();
    }

    // ---------------- 编辑入口 ----------------

    private View buildEditButton(Context c) {
        FrameLayout edit = new FrameLayout(c);
        int hit = Ui.touch(EDIT_HIT, EDIT_HIT);
        edit.setMinimumWidth(hit);
        edit.setMinimumHeight(hit);
        // 低干扰：无灰底，仅轻涟漪 + 缩放；图标 18dp 次级色，桌面编辑态转强调色。
        edit.setBackground(Design.ripple(new ColorDrawable(0x00000000), Ui.px(20), 0x22FFFFFF));
        editIcon = new IconView(c);
        // 对比度修正：inkSecondary 细线在深色下实测仅 ~2.6:1，提到 ink（>10:1）
        editIcon.icon(Icons.EDIT).stroke(2.0f)
                .color(editing ? Theme.accent() : Theme.ink())
                .iconScale(0.72f);
        edit.addView(editIcon, new FrameLayout.LayoutParams(
                Ui.px(EDIT_ICON_DP), Ui.px(EDIT_ICON_DP), Gravity.CENTER));
        edit.setContentDescription("自定义快捷开关：选择要显示的功能按钮");
        edit.setOnClickListener(v -> openEditDialog());
        Design.press(edit, 0.9f);
        editView = edit;
        return edit;
    }

    /**
     * 铅笔命中区扩展（不改变视觉 40×40，不改磁贴 129×50）：
     * TouchDelegate 挂在内容根上，rect 以卡片左上为原点，向标题带左侧 + 卡片顶部扩到
     * 72×53（底边停在面板上沿 53px，绝不进入磁贴），即视觉右侧 40×40 之外再多 32×13 的
     * 左侧/上方空间；点击落在扩展区也能打开编辑对话框。
     */
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        installEditTouchDelegate(w);
    }

    private void installEditTouchDelegate(int cardW) {
        if (editView == null || cardW <= 0) return;
        int right = cardW - Ui.px(OUTER_R);
        int left = Math.max(0, right - Ui.px(EDIT_HIT_EXPANDED));
        int top = 0;
        // 面板上沿 = 顶边距 + 标题带 + 间隔 + 面板内边距(3)；回到面板上沿为止，不进磁贴
        int bottom = Ui.px(OUTER_T + HEADER_H + HEADER_GAP + 3f);
        outer.setTouchDelegate(new android.view.TouchDelegate(
                new android.graphics.Rect(left, top, right, bottom), editView));
    }

    /** 桌面编辑态：铅笔着色强调色，与全局编辑语义一致（不破坏长按全局编辑）。 */
    @Override public void setEditDrag(boolean editing, EditDragCallback cb) {
        super.setEditDrag(editing, cb);
        this.editing = editing;
        if (editIcon != null) editIcon.color(editing ? Theme.accent() : Theme.ink());
    }

    // ---------------- 编辑对话框 ----------------

    private void openEditDialog() {
        Context c = getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        // 右侧给 GlassDialog 右上角关闭键（52px）让位
        box.setPadding(Ui.px(24), Ui.px(20), Ui.px(24 + 36), Ui.px(16));

        TextView title = new TextView(c);
        title.setText("自定义快捷开关");
        Design.type(title, 24f, Theme.ink(), Design.medium(), 0f);
        box.addView(title, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        TextView sub = new TextView(c);
        Design.body(sub, 15f, Theme.inkSecondary());
        sub.setPadding(0, Ui.px(6), 0, Ui.px(6));
        box.addView(sub, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        final boolean[] state = new boolean[ALL_TILES.length];
        for (int i = 0; i < ALL_TILES.length; i++) state[i] = visibleIds.contains(ALL_TILES[i].id);
        final FrameLayout[] checks = new FrameLayout[ALL_TILES.length];
        final IconView[] ticks = new IconView[ALL_TILES.length];

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(true);
        // 常显滚动条（不淡出）+ 滚动暗示：10 项在 620 高的对话框里必然要滚
        scroll.setScrollbarFadingEnabled(false);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        box.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // 滚动暗示：未滚到底时显示一条「共 10 项 · 向下滑动查看其余」的底部小条，滚到底自动隐藏
        final TextView moreHint = new TextView(c);
        Design.label(moreHint, 12f, Theme.inkSecondary());
        moreHint.setGravity(Gravity.CENTER);
        moreHint.setPadding(Ui.px(8), Ui.px(4), Ui.px(8), Ui.px(4));
        moreHint.setBackground(Design.roundRect(Theme.surfaceTop(Theme.LEVEL_PANEL), Ui.px(10)));
        LinearLayout.LayoutParams mhlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        mhlp.topMargin = Ui.px(6);
        box.addView(moreHint, mhlp);

        String currentGroup = null;
        for (int i = 0; i < ALL_TILES.length; i++) {
            final int idx = i;
            final Tile t = ALL_TILES[i];

            // 分组小标题
            if (!t.group.equals(currentGroup)) {
                currentGroup = t.group;
                TextView g = new TextView(c);
                g.setText(t.group);
                Design.label(g, 12f, Theme.inkTertiary());
                g.setLetterSpacing(0.08f);
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                if (i > 0) glp.topMargin = Ui.px(8);
                g.setPadding(Ui.px(4), 0, Ui.px(4), Ui.px(2));
                list.addView(g, glp);
            }

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.px(56)); // 车机触控友好
            row.setPadding(Ui.px(4), 0, Ui.px(4), 0);
            row.setBackground(Design.ripple(
                    Design.roundRect(0x00000000, Ui.px(14)), Ui.px(14), 0x1FFFFFFF));

            IconView icon = new IconView(c);
            icon.icon(t.icon).stroke(1.7f).color(Theme.inkSecondary()).iconScale(0.62f);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.px(24), Ui.px(24)));

            TextView name = new TextView(c);
            name.setText(t.label);
            Design.body(name, 17f, Theme.ink());
            name.setMaxLines(1);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            nameLp.leftMargin = Ui.px(12);
            row.addView(name, nameLp);

            // 自绘勾选章：未选=细描边空框，已选=强调色实心 + 对勾（避免默认 CheckBox 的灰蓝方块）
            FrameLayout check = new FrameLayout(c);
            IconView tick = new IconView(c);
            tick.icon(Icons.CHECK).stroke(2.6f).color(Theme.accentInk()).iconScale(0.58f);
            check.addView(tick, new FrameLayout.LayoutParams(Ui.px(24), Ui.px(24), Gravity.CENTER));
            applyCheck(check, tick, state[i]);
            checks[i] = check;
            ticks[i] = tick;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(24), Ui.px(24));
            clp.leftMargin = Ui.px(8);
            row.addView(check, clp);

            row.setOnClickListener(v -> {
                boolean next = !state[idx];
                if (next && countChecked(state) >= MAX_VISIBLE) {
                    toast("最多显示 " + MAX_VISIBLE + " 个");
                    return;
                }
                state[idx] = next;
                applyCheck(checks[idx], ticks[idx], next);
                updateSub(sub, state);
            });
            Design.press(row, 0.99f);
            list.addView(row, new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            if (i < ALL_TILES.length - 1) {
                View d = new View(c);
                d.setBackgroundColor(Theme.surfaceBorder());
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
                dlp.leftMargin = Ui.px(8);
                dlp.rightMargin = Ui.px(8);
                list.addView(d, dlp);
            }
        }
        updateSub(sub, state);

        final Runnable refreshMore = () -> {
            boolean below = scroll.canScrollVertically(1);
            moreHint.setVisibility(below ? View.VISIBLE : View.GONE);
            moreHint.setText("共 " + ALL_TILES.length + " 项 · 向下滑动查看其余");
        };
        scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> refreshMore.run());
        scroll.post(refreshMore);

        // ---- 底部操作区：全部隐藏 / 恢复默认 / 取消 / 保存 ----
        LinearLayout actions = new LinearLayout(c);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, Ui.px(14), 0, 0);

        final Dialog[] holder = new Dialog[1];

        TextView hideAll = dialogButton(c, "全部隐藏", false);
        hideAll.setOnClickListener(v -> setAll(state, checks, ticks, new String[0], sub));
        actions.addView(hideAll, weighted(1f, 0));

        TextView reset = dialogButton(c, "恢复默认", false);
        reset.setOnClickListener(v -> setAll(state, checks, ticks, DEFAULT_IDS, sub));
        actions.addView(reset, weighted(1f, 8));

        TextView cancel = dialogButton(c, "取消", false);
        cancel.setOnClickListener(v -> { if (holder[0] != null) holder[0].dismiss(); });
        actions.addView(cancel, weighted(1f, 8));

        TextView save = dialogButton(c, "保存", true);
        save.setOnClickListener(v -> {
            saveVisible(collectVisible(state));
            if (holder[0] != null) holder[0].dismiss();
        });
        actions.addView(save, weighted(1f, 8));

        box.addView(actions, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        Dialog d = GlassDialog.content(c, box, 700, 620);
        holder[0] = d;
    }

    private static LinearLayout.LayoutParams weighted(float weight, int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(56), weight);
        if (leftMarginDp > 0) lp.leftMargin = Ui.px(leftMarginDp);
        return lp;
    }

    private void setAll(boolean[] state, FrameLayout[] checks, IconView[] ticks,
                       String[] ids, TextView sub) {
        Set<String> want = new HashSet<>(Arrays.asList(ids));
        for (int i = 0; i < ALL_TILES.length; i++) {
            boolean checked = want.contains(ALL_TILES[i].id);
            state[i] = checked;
            applyCheck(checks[i], ticks[i], checked);
        }
        updateSub(sub, state);
    }

    /** 勾选章：未选=1px 描边空框；已选=强调色实心 + 对勾。 */
    private static void applyCheck(FrameLayout box, IconView tick, boolean on) {
        android.graphics.drawable.GradientDrawable bg =
                Design.roundRect(on ? Theme.accent() : 0x00000000, Ui.px(7));
        if (!on) bg.setStroke(Math.max(1, Ui.px(1)), Theme.inkTertiary());
        box.setBackground(bg);
        tick.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void updateSub(TextView sub, boolean[] state) {
        if (sub == null) return;
        int n = countChecked(state);
        sub.setText("已选 " + n + "/" + MAX_VISIBLE + " · 可全部隐藏，保存后立即生效");
    }

    private static int countChecked(boolean[] state) {
        int n = 0;
        for (boolean b : state) if (b) n++;
        return n;
    }

    private static TextView dialogButton(Context c, String text, boolean primary) {
        TextView b = new TextView(c);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        Design.label(b, 15f, primary ? Theme.accentInk() : Theme.ink());
        b.setBackground(Design.ripple(Design.roundRect(
                primary ? Theme.accent() : Theme.chipBg(), Ui.px(28)), Ui.px(28), 0x33FFFFFF));
        b.setMinimumHeight(Ui.px(56));
        Design.press(b, 0.96f);
        return b;
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
    }

    // ---------------- 持久化 ----------------

    private String prefsKey() {
        return PREFS_PREFIX + fav.id;
    }

    /** 缺省=默认 4 项；空串=全部隐藏；未知/已下线 id 丢弃；最多 {@link #MAX_VISIBLE} 项。 */
    private List<String> loadVisible() {
        String raw;
        try {
            raw = LauncherDb.get(getContext()).getSetting(prefsKey(), null);
        } catch (Throwable t) {
            raw = null;
        }
        if (raw == null) return idsOf(DEFAULT_IDS);
        if (raw.trim().isEmpty()) return new ArrayList<>();
        Set<String> chosen = new HashSet<>(Arrays.asList(raw.split(",")));
        List<String> out = new ArrayList<>();
        for (Tile t : ALL_TILES) if (chosen.contains(t.id)) out.add(t.id);
        if (out.size() > MAX_VISIBLE) out = new ArrayList<>(out.subList(0, MAX_VISIBLE));
        return out;
    }

    private static List<String> idsOf(String[] ids) {
        return new ArrayList<>(Arrays.asList(ids));
    }

    private void saveVisible(List<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        try {
            LauncherDb.get(getContext()).putSetting(prefsKey(), sb.toString());
        } catch (Throwable ignored) {
            // 持久化失败不阻断本次生效；下次进入仍可重试
        }
        visibleIds = ids;
        render(); // 保存后立即生效
    }

    private static List<String> collectVisible(boolean[] state) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < ALL_TILES.length; i++) if (state[i]) out.add(ALL_TILES[i].id);
        return out;
    }

    // ---------------- 渲染 ----------------

    private List<Tile> visibleTiles() {
        if (visibleIds == null || visibleIds.isEmpty()) return Collections.emptyList();
        List<Tile> out = new ArrayList<>();
        for (Tile t : ALL_TILES) if (visibleIds.contains(t.id)) out.add(t);
        return out;
    }

    private void render() {
        Context c = getContext();
        root.removeAllViews();
        List<Tile> vis = visibleTiles();
        if (vis.isEmpty()) {
            renderEmpty(c);
            return;
        }
        renderGrid(c, vis);
    }

    /** 无按钮态：放大组件图标 + 一行说明 + 提示从右上角编辑恢复。 */
    private void renderEmpty(Context c) {
        LinearLayout center = new LinearLayout(c);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);

        IconView iv = new IconView(c);
        iv.icon(COMPONENT_ICON).stroke(1.7f).color(Theme.inkSecondary()).iconScale(0.9f);
        center.addView(iv, new LinearLayout.LayoutParams(
                Ui.px(EMPTY_ICON_DP), Ui.px(EMPTY_ICON_DP)));

        TextView hint = new TextView(c);
        hint.setText("未显示功能按钮");
        Design.label(hint, 15f, Theme.inkSecondary());
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.px(4);
        center.addView(hint, hlp);

        TextView sub = new TextView(c);
        sub.setText("点右上角编辑可恢复");
        Design.body(sub, 12f, Theme.inkTertiary());
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(2);
        center.addView(sub, slp);

        root.addView(center, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, 1f));
    }

    /** 有按钮态：2×2 全宽网格（1/2/3 项自适应），开启态 accent 药丸；不溢出、不裁切。 */
    private void renderGrid(Context c, List<Tile> vis) {
        int n = vis.size();
        int cols = n == 1 ? 1 : 2;
        int rows = (n + cols - 1) / cols;

        // 统一内嵌面板：4 个开关共享一块略亮的玻璃面，靠网格而不是 4 个独立灰盒分组
        FrameLayout panel = new FrameLayout(c);
        panel.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(18)));
        int pad = Ui.px(3);
        panel.setPadding(pad, pad, pad, pad);
        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setBaselineAligned(false);
        panel.addView(grid, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        root.addView(panel, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, 1f));

        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, 0, 1f);
            if (r > 0) rlp.topMargin = Ui.px(TILE_GAP);
            grid.addView(row, rlp);
            for (int col = 0; col < cols; col++) {
                int idx = r * cols + col;
                if (idx >= n) break;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, LayoutParams.MATCH_PARENT, 1f);
                if (col > 0) clp.leftMargin = Ui.px(TILE_GAP);
                row.addView(buildTile(c, vis.get(idx)), clp);
            }
        }
    }

    private View buildTile(Context c, Tile tile) {
        HvacState st = DataHub.get().hvac;
        boolean on = isOn(tile, st);
        String state = stateText(tile, st);

        FrameLayout cell = new FrameLayout(c);
        // 常驻无底色/无灰盒；开启态由「实心强调色图标圆章 + 强调色文字」表达，
        // 不做整格填色（填色会在 2x2 里被单个开启项抢走视觉重心，也压住面板圆角）。
        cell.setBackground(Design.ripple(
                new ColorDrawable(0x00000000), Ui.px(14), 0x22FFFFFF));
        cell.setMinimumWidth(Ui.px(72));
        cell.setMinimumHeight(Ui.px(48));

        LinearLayout inner = new LinearLayout(c);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(Ui.px(6), 0, Ui.px(4), 0);
        cell.addView(inner, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        FrameLayout iconChip = new FrameLayout(c);
        iconChip.setBackground(on
                ? Design.roundRect(Theme.accent(), Ui.px(TILE_ICON_CHIP_DP / 2f))
                : new ColorDrawable(0x00000000));
        IconView iv = new IconView(c);
        iv.icon(tile.icon).stroke(1.9f)
                .color(on ? Theme.accentInk() : Theme.inkSecondary())
                .iconScale(TILE_ICON_SCALE);
        iconChip.addView(iv, new FrameLayout.LayoutParams(
                Ui.px(TILE_ICON_VIEW_DP), Ui.px(TILE_ICON_VIEW_DP), Gravity.CENTER));
        inner.addView(iconChip, new LinearLayout.LayoutParams(
                Ui.px(TILE_ICON_CHIP_DP), Ui.px(TILE_ICON_CHIP_DP)));

        TextView label = new TextView(c);
        label.setText(tile.label);
        Design.type(label, TILE_LABEL_SP, on ? Theme.accent() : Theme.inkSecondary(), Design.medium(), 0f);
        label.setSingleLine(true);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END); // 极端文案兜底
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = Ui.px(5);
        inner.addView(label, llp);

        if (state != null) {
            TextView pill = new TextView(c);
            pill.setText(state);
            pill.setGravity(Gravity.CENTER);
            boolean accentPill = tile.kind == KIND_LEVEL;
            Design.label(pill, 11f, accentPill ? Theme.accentInk() : Theme.inkSecondary());
            pill.setBackground(Design.roundRect(
                    accentPill ? Theme.accent() : Theme.chipBgStrong(), Ui.px(8)));
            pill.setMinWidth(Ui.px(18));
            pill.setMinHeight(Ui.px(18));
            pill.setPadding(Ui.px(3), 0, Ui.px(3), 0);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, Ui.px(18));
            plp.leftMargin = Ui.px(4);
            inner.addView(pill, plp);
        }

        // 状态：不可用 → 整体压暗；空调关闭 → 依赖空调的项淡化（仍可点击，写入会先上电）；
        // 写入中 → 该项淡化，等待回读确认。
        float alpha = 1f;
        if (!st.supported) alpha = 0.35f;
        else if (!st.hvacOn && isClimate(tile)) alpha = 0.55f;
        if (isPending(tile, st)) alpha = Math.min(alpha, 0.55f);
        cell.setAlpha(alpha);

        cell.setContentDescription(describe(tile, on, state));
        cell.setOnClickListener(v -> onTileClick(tile));
        Design.press(cell, 0.95f);
        return cell;
    }

    private static boolean isClimate(Tile t) {
        // 座椅加热/通风独立于空调总开关；除霜/AC/AUTO/循环/双区依赖整机运行
        return t.kind != KIND_LEVEL;
    }

    private boolean isPending(Tile t, HvacState st) {
        String key = bridgeKey(t.id);
        return key != null && key.equals(st.pendingKey);
    }

    private static String bridgeKey(String id) {
        switch (id) {
            case "front_defrost": return HvacBridge.K_FRONT_DEFROST;
            case "rear_defrost": return HvacBridge.K_REAR_DEFROST;
            case "ac": return HvacBridge.K_POWER;
            case "auto": return HvacBridge.K_AUTO;
            case "cycle": return HvacBridge.K_CYCLE;
            case "sync": return HvacBridge.K_DUAL;
            case "seat_heat_d": return HvacBridge.K_SEAT_HEAT_D;
            case "seat_heat_p": return HvacBridge.K_SEAT_HEAT_P;
            case "seat_vent_d": return HvacBridge.K_SEAT_VENT_D;
            case "seat_vent_p": return HvacBridge.K_SEAT_VENT_P;
            default: return null;
        }
    }

    private static boolean isOn(Tile t, HvacState st) {
        switch (t.id) {
            case "front_defrost": return st.frontDefrost;
            case "rear_defrost": return st.rearDefrost;
            case "ac": return st.acOn;
            case "auto": return st.autoMode;
            case "cycle": return st.cycle != 0; // 内循环=常态；外/自动=AQS 时点亮
            case "sync": return st.dualSync;
            case "seat_heat_d": return st.seatHeatDriver > 0;
            case "seat_heat_p": return st.seatHeatPass > 0;
            case "seat_vent_d": return st.seatVentDriver > 0;
            case "seat_vent_p": return st.seatVentPass > 0;
            default: return false;
        }
    }

    private static String stateText(Tile t, HvacState st) {
        if (t.kind == KIND_LEVEL) {
            int lv;
            switch (t.id) {
                case "seat_heat_d": lv = st.seatHeatDriver; break;
                case "seat_heat_p": lv = st.seatHeatPass; break;
                case "seat_vent_d": lv = st.seatVentDriver; break;
                default: lv = st.seatVentPass; break;
            }
            return lv > 0 ? String.valueOf(lv) : null;
        }
        if (t.kind == KIND_CYCLE) {
            if (st.cycle == 0) return "内";
            if (st.cycle == 1) return "外";
            return "A";
        }
        return null;
    }

    private static String describe(Tile t, boolean on, String state) {
        switch (t.kind) {
            case KIND_LEVEL:
                return t.label + (state == null ? "，已关闭" : "，档位 " + state);
            case KIND_CYCLE:
                String cycle = "未知";
                if ("内".equals(state)) cycle = "内循环";
                else if ("外".equals(state)) cycle = "外循环";
                else if ("A".equals(state)) cycle = "自动 AQS";
                return t.label + "，" + cycle;
            default:
                return t.label + (on ? "，已开启" : "，已关闭");
        }
    }

    // ---------------- 交互 ----------------

    private void onTileClick(Tile t) {
        HvacBridge hb = DataHub.get().hvac();
        HvacState st = DataHub.get().hvac;
        switch (t.id) {
            case "front_defrost": hb.toggleFrontDefrost(); break;
            case "rear_defrost": hb.toggleRearDefrost(); break;
            case "ac": hb.setAcOn(!st.acOn); break;
            case "auto": hb.toggleAuto(); break;
            case "cycle": hb.cycleToggle(); break;
            case "sync": hb.setSync(!st.dualSync); break;
            case "seat_heat_d": hb.setSeatHeat(0, (st.seatHeatDriver + 1) % 4); break;
            case "seat_heat_p": hb.setSeatHeat(1, (st.seatHeatPass + 1) % 4); break;
            case "seat_vent_d": hb.setSeatVent(0, (st.seatVentDriver + 1) % 4); break;
            case "seat_vent_p": hb.setSeatVent(1, (st.seatVentPass + 1) % 4); break;
            default: break;
        }
    }

    @Override protected int[] acceptIds() { return new int[]{EventConstant.V3_HVAC_POWER}; }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override public void onThemeChanged() {
        // D3：标题带不在 render() 里重建，切主题时必须同步重着色，否则浅色下白字白底（≈1:1）
        if (eyebrow != null) eyebrow.setTextColor(Theme.ink());
        if (editIcon != null) editIcon.color(editing ? Theme.accent() : Theme.ink());
        render();
    }
}

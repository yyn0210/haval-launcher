package com.janeluo.launcher.widget;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.HvacBridge;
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
import java.util.List;

/**
 * 快捷开关（SMALL，2×2）：除霜 / 座椅加热 / 氛围灯 / 方向盘加热。
 * 图标 + 名称的方形磁贴，开启态用强调色底；点击写 CTL-04 键并等待回读。
 *
 * 2026-11-30 PRODUCT-3 优化：
 * - 图标放大：磁贴图标 18→24dp（占比 0.58→0.72）；当不显示任何功能按钮时，
 *   组件居中显示放大的组件图标（{@link #EMPTY_ICON_DP}dp），不再空白/偏小；
 *   有按钮态保持原布局，仅做必要间距微调，不回归。
 * - 新增编辑入口：打开玻璃对话框勾选要显示的功能按钮，支持「全部隐藏」（仍正常渲染、可再次进入编辑恢复）
 *   与「恢复默认」，保存后立即生效；配置按组件实例（favorites._id）持久化到现有
 *   {@link LauncherDb} settings 表（键 {@code quick_tiles.visible.<id>}，逗号分隔磁贴 id；
 *   空串=全部隐藏；缺省=全部显示），重启车机应用后保持；不新造存储层、不改后端。
 *
 * 2026-11-30 PRODUCT-8 视觉改版（编辑入口重设计，不占磁贴格、不破坏 2×2）：
 * - 原「与磁贴同尺寸的灰色方块」编辑键 + 独立占位列（72px）废除；
 *   4 个功能磁贴始终占满 2×2 完整网格，不再被压缩到 3 格宽；
 * - 编辑入口改为**标题行右侧低干扰小铅笔**（{@link #EDIT_ICON_DP}dp 图标 + {@link #EDIT_HIT_DP}px 命中区，
 *   不占磁贴格、不遮挡磁贴、无灰色块底，与桌面卡片标题行/{@code CardEditChrome} 语言一致）；
 *   与磁贴点击不冲突；不改动 {@link WidgetCard} 的长按全局编辑（仍由卡片基类负责）；
 *   桌面编辑态铅笔着色为强调色，默认态为次级色；
 * - 磁贴内部改为**图标在上 + 名称在下单行**，名称不折行、不省略（窄磁贴下给名称整格宽度）；
 *   「座椅加热」名称恒定，加热档位改由开启态强调色体现，避免后缀把名称撑破；
 * - 深浅色主题全部走 {@link Theme} token；全部隐藏态编辑入口仍可达。
 */
public class QuickTilesWidget extends WidgetCard {

    /** 功能按钮清单（顺序固定；用户只控制显隐，不改排序）。 */
    private static final class Tile {
        final String id, label, icon;
        Tile(String id, String label, String icon) {
            this.id = id; this.label = label; this.icon = icon;
        }
    }

    private static final Tile[] ALL_TILES = {
            new Tile("front_defrost", "前除霜", Icons.DEFROST),
            new Tile("seat_heat_d", "座椅加热", Icons.SEAT),
            new Tile("ambient", "氛围灯", Icons.DROP),
            new Tile("wheel_heat", "方向盘", Icons.TEMP),
    };

    /** 无按钮态组件图标（与小组件画廊 TYPE_QUICK 同一图标语言）。 */
    private static final String COMPONENT_ICON = Icons.SETTINGS;

    /** 磁贴图标：由 18dp/0.58 放大为 24dp/0.72（PRODUCT-3 需求 1）；PRODUCT-8 窄磁贴下收为 20dp 给名称让位。 */
    private static final float TILE_ICON_DP = 20f, TILE_ICON_SCALE = 0.72f;
    /** 磁贴名称字号（单行不折行；PRODUCT-8 噪音下收一档仍保持可读，无省略号兜底才能「完整可读」）。 */
    private static final float TILE_LABEL_SP = 14f;
    /** 无按钮态放大组件图标。 */
    private static final float EMPTY_ICON_DP = 56f, EMPTY_ICON_SCALE = 0.9f;

    /** 持久化：LauncherDb settings 表键前缀（按 favorites._id 区分组件实例）。 */
    private static final String PREFS_PREFIX = "quick_tiles.visible.";

    /** 编辑入口视觉图标尺寸（小而清晰；低干扰，不再与磁贴同权）。 */
    private static final int EDIT_ICON_DP = 24;
    /**
     * 编辑入口命中区（车机触控友好）。
     * PRODUCT-8 取舍：卡片仅 ~196×150px，无法在「不占磁贴格 + 不遮挡磁贴 + 不挤压 2×2」的同时
     * 提供 ≥72px 命中区；选择标题行独立小目标 ≥48dp（本机 density 160 即 ≥48px），不与磁贴点击重叠。
     */
    private static final int EDIT_HIT_DP = 48;
    /** 标题行高度（承载编辑入口；不占磁贴格，仅把网格让出一条薄带）。 */
    private static final int HEADER_DP = 48;

    private final LinearLayout root;
    /** 编辑入口图标（桌面编辑态着色强调色；默认次级色）。 */
    private IconView editIcon;
    /** 当前是否处于桌面编辑态（{@link WidgetCard#setEditDrag(boolean, EditDragCallback)} 注入）。 */
    private boolean editing;
    /** 本地回显态（氛围灯/方向盘加热车辆侧无回读；按磁贴索引，不随显隐变化）。 */
    private final boolean[] localOn = new boolean[ALL_TILES.length];
    /** 当前显示的功能按钮（磁贴 id，按 ALL_TILES 顺序）。 */
    private List<String> visibleIds;

    public QuickTilesWidget(Context c, LauncherDb.Favorite fav) {
        super(c, fav);

        // PRODUCT-8：编辑入口不再占用磁贴列；内容区 = 薄标题行（右侧小编辑钮）+ 4 磁贴 2×2 全宽网格。
        LinearLayout outer = new LinearLayout(c);
        outer.setOrientation(LinearLayout.VERTICAL);
        content.addView(outer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 标题行：仅承载右侧低干扰编辑入口；不占磁贴格、不遮挡磁贴。
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        header.setPadding(Ui.px(12), Ui.px(2), Ui.px(6), 0);
        header.addView(buildEditButton(c),
                new LinearLayout.LayoutParams(Ui.px(EDIT_HIT_DP), Ui.px(EDIT_HIT_DP)));
        outer.addView(header, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(HEADER_DP)));

        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(10), Ui.px(2), Ui.px(10), Ui.px(10));
        outer.addView(root, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        visibleIds = loadVisible();

        showContent();
        render();
    }

    // ---------------- 编辑入口 ----------------

    private View buildEditButton(Context c) {
        FrameLayout edit = new FrameLayout(c);
        int hit = Ui.touch(EDIT_HIT_DP, 48); // 命中区 ≥48dp；见 {@link #EDIT_HIT_DP} 取舍说明
        edit.setMinimumWidth(hit);
        edit.setMinimumHeight(hit);
        // 低干扰：无灰色块底、不与磁贴同尺寸；仅轻涟漪 + 缩放反馈，语义图标「铅笔」
        edit.setBackground(Design.ripple(
                new android.graphics.drawable.ColorDrawable(0x00000000), Ui.px(24), 0x22FFFFFF));
        IconView iv = new IconView(c);
        editIcon = iv;
        iv.icon(Icons.EDIT).stroke(1.8f).color(editing ? Theme.accent() : Theme.inkTertiary())
                .iconScale(0.62f);
        edit.addView(iv, new FrameLayout.LayoutParams(
                Ui.px(EDIT_ICON_DP), Ui.px(EDIT_ICON_DP), Gravity.CENTER));
        edit.setContentDescription("编辑组件：自定义显示的功能按钮");
        edit.setOnClickListener(v -> openEditDialog());
        Design.press(edit, 0.9f);
        return edit;
    }

    /** 桌面编辑态：铅笔着色为强调色；不破坏既有长按全局编辑（仍由 {@link WidgetCard} 处理）。 */
    @Override public void setEditDrag(boolean editing, EditDragCallback cb) {
        super.setEditDrag(editing, cb);
        this.editing = editing;
        if (editIcon != null) editIcon.color(editing ? Theme.accent() : Theme.inkTertiary());
    }

    /** 自定义要显示的功能按钮（勾选/取消 + 全部隐藏 + 恢复默认；保存后立即生效并持久化）。 */
    private void openEditDialog() {
        Context c = getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        // 右侧为 GlassDialog 右上角关闭键让位
        box.setPadding(Ui.px(24), Ui.px(20), Ui.px(24 + 40), Ui.px(16));

        TextView title = new TextView(c);
        title.setText("自定义功能按钮");
        Design.type(title, 24f, Theme.ink(), Design.medium(), 0f);
        box.addView(title, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        TextView sub = new TextView(c);
        sub.setText("选择要在组件中显示的功能按钮；可全部隐藏，保存后立即生效。");
        Design.body(sub, 16f, Theme.inkSecondary());
        sub.setPadding(0, Ui.px(6), 0, Ui.px(10));
        box.addView(sub, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        final boolean[] state = new boolean[ALL_TILES.length];
        for (int i = 0; i < ALL_TILES.length; i++) state[i] = visibleIds.contains(ALL_TILES[i].id);

        final CheckBox[] boxes = new CheckBox[ALL_TILES.length];
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < ALL_TILES.length; i++) {
            final int idx = i;
            Tile t = ALL_TILES[i];
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.px(72)); // 车机触控友好
            row.setPadding(Ui.px(4), 0, Ui.px(4), 0);
            row.setBackground(Design.ripple(
                    Design.roundRect(0x00000000, Ui.px(16)), Ui.px(16), 0x1FFFFFFF));

            IconView icon = new IconView(c);
            icon.icon(t.icon).stroke(1.7f).color(Theme.inkSecondary()).iconScale(0.62f);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.px(28), Ui.px(28)));

            TextView name = new TextView(c);
            name.setText(t.label);
            Design.body(name, 18f, Theme.ink());
            name.setMaxLines(1);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            nameLp.leftMargin = Ui.px(12);
            row.addView(name, nameLp);

            CheckBox cb = new CheckBox(c);
            cb.setChecked(state[i]);
            cb.setMinWidth(Ui.px(48));
            cb.setMinHeight(Ui.px(48));
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> state[idx] = isChecked);
            row.addView(cb, new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

            row.setOnClickListener(v -> {
                CheckBox target = boxes[idx];
                if (target != null) target.setChecked(!target.isChecked());
            });
            Design.press(row, 0.99f);
            boxes[i] = cb;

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
        box.addView(list, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 底部操作区：恢复默认 / 取消 / 保存
        LinearLayout actions = new LinearLayout(c);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, Ui.px(14), 0, 0);

        final Dialog[] holder = new Dialog[1];

        TextView reset = dialogButton(c, "恢复默认", false);
        reset.setOnClickListener(v -> {
            for (CheckBox cb : boxes) if (cb != null) cb.setChecked(true);
        });
        actions.addView(reset, new LinearLayout.LayoutParams(0, Ui.px(56), 1f));

        TextView cancel = dialogButton(c, "取消", false);
        cancel.setOnClickListener(v -> { if (holder[0] != null) holder[0].dismiss(); });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, Ui.px(56), 1f);
        cancelLp.leftMargin = Ui.px(10);
        actions.addView(cancel, cancelLp);

        TextView save = dialogButton(c, "保存", true);
        save.setOnClickListener(v -> {
            saveVisible(collectVisible(state));
            if (holder[0] != null) holder[0].dismiss();
        });
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(0, Ui.px(56), 1f);
        saveLp.leftMargin = Ui.px(10);
        actions.addView(save, saveLp);

        box.addView(actions, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        Dialog d = GlassDialog.content(c, box, 640, 0);
        holder[0] = d;
    }

    private static TextView dialogButton(Context c, String text, boolean primary) {
        TextView b = new TextView(c);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        Design.label(b, 16f, primary ? Theme.accentInk() : Theme.ink());
        b.setBackground(Design.ripple(Design.roundRect(
                primary ? Theme.accent() : Theme.chipBg(), Ui.px(28)), Ui.px(28), 0x33FFFFFF));
        b.setMinimumHeight(Ui.px(56));
        Design.press(b, 0.96f);
        return b;
    }

    // ---------------- 持久化 ----------------

    private String prefsKey() {
        return PREFS_PREFIX + fav.id;
    }

    /** 读取显示的功能按钮；缺省=全部显示；空串=全部隐藏；未知 id 丢弃；按固定顺序输出。 */
    private List<String> loadVisible() {
        String raw;
        try {
            raw = LauncherDb.get(getContext()).getSetting(prefsKey(), null);
        } catch (Throwable t) {
            raw = null;
        }
        if (raw == null) return allIds(); // 无记录：全部显示（向后兼容存量用户）
        if (raw.trim().isEmpty()) return new ArrayList<>(); // 显式全部隐藏
        java.util.Set<String> chosen = new java.util.HashSet<>(Arrays.asList(raw.split(",")));
        List<String> out = new ArrayList<>();
        for (Tile t : ALL_TILES) if (chosen.contains(t.id)) out.add(t.id);
        return out;
    }

    private static List<String> allIds() {
        List<String> out = new ArrayList<>(ALL_TILES.length);
        for (Tile t : ALL_TILES) out.add(t.id);
        return out;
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

    /** 无按钮态：放大组件图标居中 + 提示；编辑入口始终可用，可再次进入编辑恢复。 */
    private void renderEmpty(Context c) {
        LinearLayout center = new LinearLayout(c);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);

        IconView iv = new IconView(c);
        iv.icon(COMPONENT_ICON).stroke(1.7f).color(Theme.inkSecondary()).iconScale(EMPTY_ICON_SCALE);
        int iconPx = Ui.px(EMPTY_ICON_DP);
        center.addView(iv, new LinearLayout.LayoutParams(iconPx, iconPx));

        TextView hint = new TextView(c);
        hint.setText("未显示功能按钮");
        Design.label(hint, 16f, Theme.inkTertiary());
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Ui.px(8), Ui.px(6), Ui.px(8), 0);
        center.addView(hint, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        root.addView(center, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, 1f));
    }

    /** 有按钮态：4 磁贴占满 2×2 完整网格；编辑入口已移到标题行，不占磁贴格；不溢出、不裁切。 */
    private void renderGrid(Context c, List<Tile> vis) {
        int n = vis.size();
        int cols = n == 1 ? 1 : 2;
        int rows = (n + cols - 1) / cols;

        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setBaselineAligned(false);

        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, 0, 1f);
            if (r > 0) rlp.topMargin = Ui.px(6);
            grid.addView(row, rlp);
            for (int col = 0; col < cols; col++) {
                int idx = r * cols + col;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, LayoutParams.MATCH_PARENT, 1f);
                if (col > 0) clp.leftMargin = Ui.px(6);
                if (idx >= n) {
                    // 占位保持对称（3 个按钮时最后一格留白），不产生溢出
                    row.addView(new View(c), clp);
                    continue;
                }
                row.addView(buildTile(c, vis.get(idx)), clp);
            }
        }
        root.addView(grid, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, 1f));
    }

    private View buildTile(Context c, Tile tile) {
        FrameLayout cell = new FrameLayout(c);
        int masterIdx = masterIndex(tile.id);

        // PRODUCT-8：磁贴内部改为「图标在上 + 名称在下」，名称占整格宽，单行不折行、不省略。
        LinearLayout inner = new LinearLayout(c);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        inner.setPadding(Ui.px(4), Ui.px(4), Ui.px(4), Ui.px(4));
        cell.addView(inner, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        IconView iv = new IconView(c);
        iv.icon(tile.icon).stroke(1.7f).color(Theme.inkSecondary()).iconScale(TILE_ICON_SCALE);
        int iconPx = Ui.px(TILE_ICON_DP);
        inner.addView(iv, new LinearLayout.LayoutParams(iconPx, iconPx));

        TextView t = new TextView(c);
        Design.label(t, TILE_LABEL_SP, Theme.inkSecondary());
        t.setMaxLines(1);                                   // 不折行
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END); // 极端文案兜底，不撑破磁贴；常态不触发
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.px(2), 0, 0);
        inner.addView(t, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        boolean on = isOn(tile, masterIdx);
        cell.setBackground(Design.ripple(Design.roundRect(
                on ? Theme.accentSoft(0x2E) : Theme.chipBg(), Ui.px(14)),
                Ui.px(14), 0x22FFFFFF));
        iv.color(on ? Theme.accent() : Theme.inkSecondary());
        t.setTextColor(on ? Theme.accent() : Theme.inkSecondary());
        // 名称恒定，开启态由强调色体现；不再追加后缀，保证「座椅加热」不折行不省略（PRODUCT-8）
        t.setText(tile.label);
        // 车机触控友好：整磁贴可点（磁贴尺寸随网格拉伸，不溢出）
        cell.setMinimumWidth(Ui.px(72));
        cell.setMinimumHeight(Ui.px(72));

        cell.setOnClickListener(v -> toggle(tile.id, masterIdx));
        Design.press(cell, 0.94f);
        return cell;
    }

    private boolean isOn(Tile tile, int masterIdx) {
        switch (tile.id) {
            case "front_defrost": return DataHub.get().hvac.frontDefrost;
            case "seat_heat_d": return DataHub.get().hvac.seatHeatDriver > 0;
            default: return masterIdx >= 0 && localOn[masterIdx];
        }
    }

    private static int masterIndex(String id) {
        for (int i = 0; i < ALL_TILES.length; i++) if (ALL_TILES[i].id.equals(id)) return i;
        return -1;
    }

    // ---------------- 交互 ----------------

    private void toggle(String id, int masterIdx) {
        HvacBridge hb = DataHub.get().hvac();
        switch (id) {
            case "front_defrost":
                hb.toggleFrontDefrost();
                break;
            case "seat_heat_d":
                hb.setSeatHeat(0, (DataHub.get().hvac.seatHeatDriver + 1) % 4);
                break;
            case "ambient":
                if (masterIdx >= 0) localOn[masterIdx] = !localOn[masterIdx];
                hb.request("car.light_setting.ambient_light.enable",
                        (masterIdx >= 0 && localOn[masterIdx]) ? "1" : "0", null);
                render();
                break;
            case "wheel_heat":
                if (masterIdx >= 0) localOn[masterIdx] = !localOn[masterIdx];
                hb.request("car.comfort_setting.steering_wheel_heat",
                        (masterIdx >= 0 && localOn[masterIdx]) ? "1" : "0", null);
                render();
                break;
            default:
                break;
        }
    }

    @Override protected int[] acceptIds() { return new int[]{EventConstant.V3_HVAC_POWER}; }

    @Override protected void onWidgetEvent(int id, Object data) { render(); }

    @Override public void onThemeChanged() { render(); }
}

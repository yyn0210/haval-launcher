package com.janeluo.launcher.ui.voice;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.voice.VoiceAssistant;
import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.wake.HardKeyChannel;
import com.janeluo.launcher.voice.wake.WakeWordSettings;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 语音设置页（Spec §10 / A9 / A12）：开关、六条唤醒通道、唤醒词、后端、播报、演示、诊断。
 *
 * 唤醒词显示的是 {@link WakeWordSettings} 读到的 Settings.System 实时值，
 * 保存后立刻回读校验，因此与原车语音设置页始终一致。
 */
public final class VoiceSettingsPanel extends ScrollView {
    private final Context ctx;
    private final VoiceConfig cfg;
    private final WakeWordSettings wakeWord;
    private final LinearLayout column;
    private final java.util.Map<String, TextView> valueViews = new java.util.HashMap<>();

    public VoiceSettingsPanel(Context c) {
        super(c);
        ctx = c;
        cfg = new VoiceConfig(c);
        wakeWord = new WakeWordSettings(c);
        setFillViewport(false);
        setVerticalScrollBarEnabled(true);

        column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(Ui.px(12), Ui.px(10), Ui.px(12), Ui.px(16));
        column.setBackground(Design.roundRect(0x00000000, Ui.px(24)));
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        header("语音助手");

        toggleRow("总开关", cfg::enabled, cfg::setEnabled);
        toggleRow("屏幕入口", cfg::screenEntry, cfg::setScreenEntry);
        addDivider();

        // 唤醒词
        valueRow("唤醒词", wakeWord.currentWord(), v -> pickWakeWord());
        valueRow("抑制原车语音", cfg.suppressStock() ? "已开启（实验）" : "已关闭", v -> {
            boolean next = !cfg.suppressStock();
            cfg.setSuppressStock(next);
            VoiceAssistant.get().applySuppress(next);
            render();
        });
        addDivider();

        // 六条通道
        for (int i = 1; i <= HardKeyChannel.COUNT; i++) {
            final int index = i;
            String label = "唤醒通道 " + i + "·" + HardKeyChannel.name(i);
            toggleRow(label, () -> cfg.channel(index), v -> VoiceAssistant.get().applyChannel(index, v));
        }
        addDivider();

        // 后端
        valueRow("识别端点", cfg.asrBase(), v -> input("识别端点 baseUrl", cfg.asrBase(), text -> {
            cfg.setAsrBase(text);
            render();
        }));
        valueRow("识别模型", cfg.asrModel(), v -> input("识别模型", cfg.asrModel(), text -> {
            cfg.setAsrModel(text);
            render();
        }));
        valueRow("对话端点", cfg.llmBase(), v -> input("对话端点 baseUrl", cfg.llmBase(), text -> {
            cfg.setLlmBase(text);
            render();
        }));
        valueRow("对话模型", cfg.llmModel(), v -> input("对话模型", cfg.llmModel(), text -> {
            cfg.setLlmModel(text);
            render();
        }));
        valueRow("密钥", cfg.maskedKey(), v -> input("API Key（只显示后四位）", "", text -> {
            if (text.isEmpty()) return;
            cfg.setKey(text);
            render();
        }));
        addDivider();

        // 播报
        toggleRow("语音播报", cfg::ttsEnabled, cfg::setTtsEnabled);
        valueRow("语速", String.valueOf(cfg.ttsRate()), v -> pickRate());
        toggleRow("连续对话", cfg::continuous, v -> {
            cfg.setContinuous(v);
            VoiceProbe.log("设置", "连续对话=" + v);
        });
        toggleRow("建议词", cfg::suggestions, v -> {
            cfg.setSuggestions(v);
            VoiceProbe.log("设置", "建议词=" + v);
        });
        addDivider();

        // 演示与语义
        toggleRow("演示 / 自检模式", cfg::demo, v -> VoiceAssistant.get().setDemoMode(v));
        valueRow("语义组装", semanticLabel(), v -> pickSemanticMode());
        valueRow("语义映射覆盖", cfg.semanticOverride().isEmpty() ? "使用内置默认" : "已自定义",
                v -> com.janeluo.launcher.ui.GlassDialog.menu(ctx, "语义映射覆盖",
                        new String[]{"输入/修改 JSON", "清除覆盖（用内置默认）", "查看当前 JSON"}, -1, which -> {
                            if (which == 0) {
                                input("语义映射覆盖 JSON（{\"mapU\":{...}}）", cfg.semanticOverride(), text -> {
                                    cfg.setSemanticOverride(text.trim());
                                    VoiceAssistant.get().reloadSemantic();
                                    render();
                                });
                            } else if (which == 1) {
                                cfg.setSemanticOverride("");
                                VoiceAssistant.get().reloadSemantic();
                                render();
                            } else {
                                com.janeluo.launcher.ui.GlassDialog.info(ctx, "当前覆盖",
                                        cfg.semanticOverride().isEmpty() ? "（空，使用内置默认）"
                                                : cfg.semanticOverride());
                            }
                        }));
        addDivider();

        // 诊断
        valueRow("诊断日志", VoiceProbe.lines().size() + " 条", v -> showDiagnostics());
        valueRow("清空诊断", "", v -> {
            VoiceProbe.clear();
            render();
        });
        valueRow("恢复默认配置", "", v -> com.janeluo.launcher.ui.GlassDialog.confirm(ctx,
                "恢复默认", "将清空端点/模型/通道等配置（保留密钥与唤醒词）。", "恢复",
                () -> {
                    cfg.resetDefaults();
                    render();
                }));
        render();
    }

    // ---------------- 行构建 ----------------
    private void header(String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        Design.label(t, 14f, Theme.inkTertiary());
        t.setPadding(Ui.px(12), Ui.px(8), Ui.px(12), Ui.px(10));
        column.addView(t);
    }

    private void toggleRow(String label, BoolGetter getter, BoolSetter setter) {
        LinearLayout row = rowBase(label);
        TextView trailing = trailing(getter.get() ? "已开启" : "已关闭");
        row.addView(trailing);
        row.setOnClickListener(v -> {
            boolean next = !getter.get();
            setter.set(next);
            trailing.setText(next ? "已开启" : "已关闭");
            trailing.setTextColor(next ? Theme.accent() : Theme.inkTertiary());
            VoiceProbe.log("设置", label + " -> " + next);
            // 屏幕入口开关要立刻反映到 Dock
            VoiceAssistant va = VoiceAssistant.get();
            va.ui(() -> {
                if (va.home() != null && va.home().dock() != null) va.home().dock().refreshVoiceEntry();
            });
        });
        column.addView(row);
    }

    private void valueRow(String label, String value, OnClickListener l) {
        LinearLayout row = rowBase(label);
        TextView trailing = trailing(value);
        row.addView(trailing);
        row.setOnClickListener(l);
        valueViews.put(label, trailing);
        column.addView(row);
    }

    private LinearLayout rowBase(String label) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        row.setMinimumHeight(Ui.px(64));
        row.setBackground(Design.ripple(Design.roundRect(0x00000000, Ui.px(16)), Ui.px(16), 0x14FFFFFF));
        TextView t = new TextView(ctx);
        t.setText(label);
        Design.body(t, 17f, Theme.ink());
        row.addView(t, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        Design.press(row, 0.985f);
        return row;
    }

    private TextView trailing(String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        Design.label(t, 14f, Theme.accent());
        t.setMaxWidth(Ui.px(280));
        t.setSingleLine(false);
        t.setGravity(Gravity.END);
        t.setPadding(Ui.px(10), Ui.px(4), Ui.px(10), Ui.px(4));
        t.setBackground(Design.roundRect(Theme.accentSoft(0x22), Ui.px(11)));
        return t;
    }

    private void addDivider() {
        View d = new View(ctx);
        d.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
        lp.leftMargin = Ui.px(12);
        lp.rightMargin = Ui.px(12);
        column.addView(d, lp);
    }

    private void render() {
        setValue("唤醒词", wakeWord.currentWord());
        setValue("抑制原车语音", cfg.suppressStock() ? "已开启（实验）" : "已关闭");
        setValue("识别端点", cfg.asrBase());
        setValue("识别模型", cfg.asrModel());
        setValue("对话端点", cfg.llmBase());
        setValue("对话模型", cfg.llmModel());
        setValue("密钥", cfg.maskedKey());
        setValue("语速", String.valueOf(cfg.ttsRate()));
        setValue("语义组装", semanticLabel());
        setValue("语义映射覆盖", cfg.semanticOverride().isEmpty() ? "使用内置默认" : "已自定义");
        setValue("诊断日志", VoiceProbe.lines().size() + " 条");
    }

    private void setValue(String label, String value) {
        TextView t = valueViews.get(label);
        if (t != null) t.setText(value);
    }

    private String semanticLabel() {
        switch (cfg.semanticMode()) {
            case VoiceConfig.SEMANTIC_SLOTS: return "嵌套 slots";
            case VoiceConfig.SEMANTIC_FLAT: return "顶层平铺";
            default: return "两者都带";
        }
    }

    // ---------------- 交互 ----------------
    private void pickWakeWord() {
        String[] items = new String[WakeWordSettings.PRESETS.length + 1];
        System.arraycopy(WakeWordSettings.PRESETS, 0, items, 0, WakeWordSettings.PRESETS.length);
        items[items.length - 1] = "自定义…";
        com.janeluo.launcher.ui.GlassDialog.menu(ctx, "唤醒词", items, -1, which -> {
            if (which < WakeWordSettings.PRESETS.length) {
                String word = WakeWordSettings.PRESETS[which];
                boolean ok = WakeWordSettings.DEFAULT_HELLO.equals(word)
                        ? wakeWord.save(word) && wakeWord.enableHelloPreset(true)
                        : wakeWord.save(word);
                toastSave(ok);
                render();
            } else {
                input("自定义唤醒词", wakeWord.currentWord(), text -> {
                    boolean ok = wakeWord.save(text);
                    toastSave(ok);
                    render();
                });
            }
        });
    }

    private void toastSave(boolean ok) {
        com.janeluo.launcher.ui.GlassDialog.info(ctx, "唤醒词",
                ok ? "已保存，并写入系统设置（与原车语音设置页一致）"
                        : "写入失败：系统可能拒绝修改该设置，原值未改动");
    }

    private void pickRate() {
        String[] items = {"0.8 倍（慢）", "1.0 倍（标准）", "1.2 倍（稍快）", "1.4 倍（快）"};
        float[] values = {0.8f, 1.0f, 1.2f, 1.4f};
        int checked = 1;
        for (int i = 0; i < values.length; i++) if (Math.abs(values[i] - cfg.ttsRate()) < 0.05f) checked = i;
        com.janeluo.launcher.ui.GlassDialog.menu(ctx, "语速", items, checked, which -> {
            cfg.setTtsRate(values[which]);
            VoiceAssistant.get().setTtsRate(values[which]);
            render();
        });
    }

    private void pickSemanticMode() {
        String[] items = {"两者都带（推荐）", "嵌套 slots", "顶层平铺"};
        int checked = cfg.semanticMode().equals(VoiceConfig.SEMANTIC_SLOTS) ? 1
                : cfg.semanticMode().equals(VoiceConfig.SEMANTIC_FLAT) ? 2 : 0;
        com.janeluo.launcher.ui.GlassDialog.menu(ctx, "语义组装模式", items, checked, which -> {
            cfg.setSemanticMode(which == 1 ? VoiceConfig.SEMANTIC_SLOTS
                    : which == 2 ? VoiceConfig.SEMANTIC_FLAT : VoiceConfig.SEMANTIC_BOTH);
            VoiceAssistant.get().reloadSemantic();
            render();
        });
    }

    private void showDiagnostics() {
        String text = VoiceProbe.snapshot();
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("voice", text));
        com.janeluo.launcher.ui.GlassDialog.info(ctx, "语音诊断（已复制）", tail(text, 1400));
    }

    private void input(String title, String initial, TextCallback cb) {
        EditText et = new EditText(ctx);
        et.setText(initial == null ? "" : initial);
        et.setSingleLine(false);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        Design.body(et, 16f, Theme.ink());
        FrameLayout wrap = new FrameLayout(ctx);
        wrap.setPadding(Ui.px(20), Ui.px(8), Ui.px(20), Ui.px(8));
        wrap.addView(et, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("保存", (d, w) -> cb.onText(et.getText().toString().trim()))
                .setNegativeButton("取消", null)
                .show();
    }

    private static String tail(String s, int max) {
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private interface BoolGetter { boolean get(); }
    private interface BoolSetter { void set(boolean v); }
    private interface TextCallback { void onText(String text); }
}

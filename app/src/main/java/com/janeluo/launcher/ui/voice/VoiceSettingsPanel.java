package com.janeluo.launcher.ui.voice;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.ui.settings.SettingsRows;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.voice.VoiceAssistant;
import com.janeluo.launcher.voice.VoiceConfig;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.wake.HardKeyChannel;
import com.janeluo.launcher.voice.wake.WakeWordSettings;

import java.util.HashMap;
import java.util.Map;

/**
 * 语音设置内容（Spec §10 / A9 / A12）：开关、六条唤醒通道、唤醒词、后端、播报、演示、诊断。
 *
 * 2026-11-21 设置页重构：本面板改为「设置页内嵌内容」——去掉自带外框与标题，改用
 * {@link SettingsRows} 的分组卡（行高 84 / 标签 22），由设置页提供 320 导航 + 内容区。
 * 数据读写仍全部走 VoiceConfig / WakeWordSettings / HardKeyChannel / VoiceProbe，
 * 行为与旧版语音设置面板一致。
 */
public final class VoiceSettingsPanel extends ScrollView {
    private final Context ctx;
    private final VoiceConfig cfg;
    private final WakeWordSettings wakeWord;
    private LinearLayout column;
    private final Map<String, SettingsRows.Row> valueRows = new HashMap<>();
    /** 待执行的滚动恢复监听：快速连续 build() 时只保留最后一个，避免叠加。 */
    private View.OnLayoutChangeListener pendingScrollRestore;

    public VoiceSettingsPanel(Context c) {
        super(c);
        ctx = c;
        cfg = new VoiceConfig(c);
        wakeWord = new WakeWordSettings(c);
        setFillViewport(false);
        setVerticalScrollBarEnabled(true);
        setScrollbarFadingEnabled(false);
        build();
    }

    /** 主题切换/局部重建后就地重建行，保留内容区滚动位置。 */
    public void rebuildForTheme() {
        build();
    }

    private void build() {
        final int y = getScrollY();
        clearPendingScrollRestore();
        removeAllViews();
        valueRows.clear();
        column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, 0, Ui.px(16), Ui.px(8));
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout run = SettingsRows.section(ctx, column, "运行");
        SettingsRows.toggle(ctx, run, "总开关", "语音助手总开关", cfg.enabled(), on -> {
            cfg.setEnabled(on);
            refreshDockEntry();
        });
        SettingsRows.toggle(ctx, run, "屏幕入口", "在 Dock 显示语音入口", cfg.screenEntry(), on -> {
            cfg.setScreenEntry(on);
            refreshDockEntry();
        });

        LinearLayout wake = SettingsRows.section(ctx, column, "唤醒");
        valueRow(wake, "唤醒词", wakeWord.currentWord(), v -> pickWakeWord());
        SettingsRows.toggle(ctx, wake, "抑制原车语音", "唤醒时压住原车语音界面（实验）",
                cfg.suppressStock(), on -> {
                    cfg.setSuppressStock(on);
                    VoiceAssistant.get().applySuppress(on);
                });
        for (int i = 1; i <= HardKeyChannel.COUNT; i++) {
            final int index = i;
            SettingsRows.toggle(ctx, wake, "唤醒通道 " + i + "·" + HardKeyChannel.name(i),
                    null, cfg.channel(index), on -> {
                        VoiceAssistant.get().applyChannel(index, on);
                        VoiceProbe.log("设置", "通道 " + index + " -> " + on);
                    });
        }

        LinearLayout backend = SettingsRows.section(ctx, column, "后端");
        valueRow(backend, "识别端点", cfg.asrBase(), v -> input("识别端点 baseUrl", cfg.asrBase(), text -> {
            cfg.setAsrBase(text);
            render();
        }));
        valueRow(backend, "识别模型", cfg.asrModel(), v -> input("识别模型", cfg.asrModel(), text -> {
            cfg.setAsrModel(text);
            build(); // 模型变化可能让「旧识别模型」提示出现/消失，重建行
        }));
        if (cfg.legacyAsrModelInUse() && !cfg.asrModelNoticeDismissed()) {
            // 非阻断提示：只是一行，点开才有动作；「不再提示」后永久隐藏
            SettingsRows.action(ctx, backend, "旧识别模型",
                    "检测到仍在使用 SenseVoice，建议切换（不影响当前使用）",
                    "去切换", v -> GlassDialog.menu(ctx, "旧识别模型",
                            new String[]{"切换到 XingChenASR-V3.2-Ultra", "不再提示"}, -1, which -> {
                                if (which == 0) {
                                    cfg.setAsrModel(VoiceConfig.DEFAULT_ASR_MODEL);
                                    VoiceProbe.log("设置", "识别模型切换到 " + VoiceConfig.DEFAULT_ASR_MODEL);
                                } else {
                                    cfg.dismissAsrModelNotice();
                                    VoiceProbe.log("设置", "旧识别模型提示已关闭");
                                }
                                build();
                            }));
        }
        valueRow(backend, "对话端点", cfg.llmBase(), v -> input("对话端点 baseUrl", cfg.llmBase(), text -> {
            cfg.setLlmBase(text);
            render();
        }));
        valueRow(backend, "对话模型", cfg.llmModel(), v -> input("对话模型", cfg.llmModel(), text -> {
            cfg.setLlmModel(text);
            render();
        }));
        valueRow(backend, "密钥", cfg.maskedKey(), v -> input("API Key（只显示后四位）", "", text -> {
            if (text.isEmpty()) return;
            cfg.setKey(text);
            render();
        }));

        LinearLayout realtime = SettingsRows.section(ctx, column, "实时字幕");
        SettingsRows.toggle(ctx, realtime, "实时字幕", "聆听时边说边显示识别文字（流式 ASR）",
                cfg.realtimeEnabled(), on -> {
                    cfg.setRealtimeEnabled(on);
                    VoiceProbe.log("设置", "实时字幕=" + on);
                });
        valueRow(realtime, "实时端点", cfg.realtimeWs().isEmpty() ? "未配置（使用整句识别）" : cfg.realtimeWs(),
                v -> input("实时识别 WebSocket 地址（wss://…/realtime，留空=整句识别）",
                        cfg.realtimeWs(), text -> {
                            cfg.setRealtimeWs(text);
                            render();
                        }));
        valueRow(realtime, "实时模型", cfg.realtimeModel(), v -> input("实时识别模型（OpenAI Realtime 兼容）",
                cfg.realtimeModel(), text -> {
                    cfg.setRealtimeModel(text);
                    render();
                }));
        valueRow(realtime, "实时语言", cfg.realtimeLanguage(), v -> input("实时识别语言（如 zh）",
                cfg.realtimeLanguage(), text -> {
                    cfg.setRealtimeLanguage(text);
                    render();
                }));

        LinearLayout speech = SettingsRows.section(ctx, column, "播报");        SettingsRows.toggle(ctx, speech, "语音播报", "回答同步播报", cfg.ttsEnabled(), cfg::setTtsEnabled);
        valueRow(speech, "语速", String.valueOf(cfg.ttsRate()), v -> pickRate());
        SettingsRows.toggle(ctx, speech, "连续对话", "回答后 10s 内可继续说话", cfg.continuous(), on -> {
            cfg.setContinuous(on);
            VoiceProbe.log("设置", "连续对话=" + on);
        });
        SettingsRows.toggle(ctx, speech, "建议词", "空态展示可说的话", cfg.suggestions(), on -> {
            cfg.setSuggestions(on);
            VoiceProbe.log("设置", "建议词=" + on);
        });

        LinearLayout motion = SettingsRows.section(ctx, column, "动效");
        SettingsRows.segments(ctx, motion, "动效档位", "低端 SoC 掉帧时自动降级", 
                new String[]{"完整", "精简", "关闭"}, new int[]{0, 1, 2},
                cfg.motionTier(), value -> {
                    cfg.setMotionTier(value);
                    VoiceProbe.log("设置", "动效档位=" + value);
                    VoiceAssistant.get().applyMotionPrefs();
                });
        SettingsRows.toggle(ctx, motion, "自动降级", "连续掉帧时自动降一档（默认开）",
                cfg.autoMotion(), on -> {
                    cfg.setAutoMotion(on);
                    VoiceProbe.log("设置", "自动降级=" + on);
                    VoiceAssistant.get().applyMotionPrefs();
                });

        LinearLayout debug = SettingsRows.section(ctx, column, "调试");
        SettingsRows.toggle(ctx, debug, "演示 / 自检模式", "不接后端也能跑通链路", cfg.demo(),
                on -> VoiceAssistant.get().setDemoMode(on));
        valueRow(debug, "三形态预览", "卡片 / 全屏 / 胶囊（QA 截图入口）",
                v -> GlassDialog.menu(ctx, "三形态预览",
                        new String[]{"卡片 720×512 右对齐", "全屏 1920×720", "胶囊 52 高"}, -1,
                        which -> VoiceAssistant.get().debugShowForm(
                                which == 1 ? VoiceState.FORM_FULL
                                        : which == 2 ? VoiceState.FORM_CAPSULE
                                        : VoiceState.FORM_CARD)));
        valueRow(debug, "语义组装", semanticLabel(), v -> pickSemanticMode());
        valueRow(debug, "语义映射覆盖", cfg.semanticOverride().isEmpty() ? "使用内置默认" : "已自定义",
                v -> GlassDialog.menu(ctx, "语义映射覆盖",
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
                                GlassDialog.info(ctx, "当前覆盖",
                                        cfg.semanticOverride().isEmpty() ? "（空，使用内置默认）"
                                                : cfg.semanticOverride());
                            }
                        }));
        valueRow(debug, "诊断日志", VoiceProbe.lines().size() + " 条", v -> showDiagnostics());
        SettingsRows.action(ctx, debug, "清空诊断", "清除语音链路日志", null, v -> {
            VoiceProbe.clear();
            render();
        });
        SettingsRows.action(ctx, debug, "恢复默认配置", "清空端点/模型/通道（保留密钥与唤醒词）", null,
                v -> GlassDialog.confirm(ctx, "恢复默认",
                        "将清空端点/模型/通道等配置（保留密钥与唤醒词）。", "恢复",
                        () -> {
                            cfg.resetDefaults();
                            build();
                        }));
        render();
        restoreScrollAfterLayout(y);
    }

    /**
     * 重建后恢复滚动位置：必须等新子视图完成测量/布局再 scrollTo，
     * 否则 computeVerticalScrollRange() 仍是 0，恢复会被夹到顶部。
     * 一次性监听，触发后自行移除。
     */
    private void restoreScrollAfterLayout(final int y) {
        if (y <= 0) return;
        clearPendingScrollRestore();
        final View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (pendingScrollRestore != this) return;
                clearPendingScrollRestore();
                int max = Math.max(0, computeVerticalScrollRange() - getHeight());
                scrollTo(0, Math.min(y, max));
            }
        };
        pendingScrollRestore = listener;
        addOnLayoutChangeListener(listener);
        requestLayout();
    }

    private void clearPendingScrollRestore() {
        View.OnLayoutChangeListener l = pendingScrollRestore;
        pendingScrollRestore = null;
        if (l != null) removeOnLayoutChangeListener(l);
    }

    @Override protected void onDetachedFromWindow() {
        clearPendingScrollRestore();
        super.onDetachedFromWindow();
    }

    /** 开关影响 Dock 语音入口时立刻刷新，避免要重开设置页才看到变化。 */
    private void refreshDockEntry() {
        VoiceAssistant va = VoiceAssistant.get();
        va.ui(() -> {
            if (va.home() != null && va.home().dock() != null) va.home().dock().refreshVoiceEntry();
        });
    }

    // ---------------- 行构建 ----------------

    private void valueRow(LinearLayout card, String label, String value, View.OnClickListener l) {
        SettingsRows.Row row = SettingsRows.action(ctx, card, label, null, value, l);
        valueRows.put(label, row);
    }

    private void render() {
        setValue("唤醒词", wakeWord.currentWord());
        setValue("识别端点", cfg.asrBase());
        setValue("识别模型", cfg.asrModel());
        setValue("对话端点", cfg.llmBase());
        setValue("对话模型", cfg.llmModel());
        setValue("密钥", cfg.maskedKey());
        setValue("实时端点", cfg.realtimeWs().isEmpty() ? "未配置（使用整句识别）" : cfg.realtimeWs());
        setValue("实时模型", cfg.realtimeModel());
        setValue("实时语言", cfg.realtimeLanguage());
        setValue("语速", String.valueOf(cfg.ttsRate()));
        setValue("语义组装", semanticLabel());
        setValue("语义映射覆盖", cfg.semanticOverride().isEmpty() ? "使用内置默认" : "已自定义");
        setValue("诊断日志", VoiceProbe.lines().size() + " 条");
    }

    private void setValue(String label, String value) {
        SettingsRows.Row row = valueRows.get(label);
        if (row != null) row.setValue(value);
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
        GlassDialog.menu(ctx, "唤醒词", items, -1, which -> {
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
        GlassDialog.info(ctx, "唤醒词",
                ok ? "已保存，并写入系统设置（与原车语音设置页一致）"
                        : "写入失败：系统可能拒绝修改该设置，原值未改动");
    }

    private void pickRate() {
        String[] items = {"0.8 倍（慢）", "1.0 倍（标准）", "1.2 倍（稍快）", "1.4 倍（快）"};
        float[] values = {0.8f, 1.0f, 1.2f, 1.4f};
        int checked = 1;
        for (int i = 0; i < values.length; i++) if (Math.abs(values[i] - cfg.ttsRate()) < 0.05f) checked = i;
        GlassDialog.menu(ctx, "语速", items, checked, which -> {
            cfg.setTtsRate(values[which]);
            VoiceAssistant.get().setTtsRate(values[which]);
            render();
        });
    }

    private void pickSemanticMode() {
        String[] items = {"两者都带（推荐）", "嵌套 slots", "顶层平铺"};
        int checked = cfg.semanticMode().equals(VoiceConfig.SEMANTIC_SLOTS) ? 1
                : cfg.semanticMode().equals(VoiceConfig.SEMANTIC_FLAT) ? 2 : 0;
        GlassDialog.menu(ctx, "语义组装模式", items, checked, which -> {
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
        GlassDialog.info(ctx, "语音诊断（已复制）", tail(text, 1400));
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
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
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

    private interface TextCallback { void onText(String text); }
}

package com.janeluo.launcher.voice;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.voice.asr.AsrEngine;
import com.janeluo.launcher.voice.asr.CloudAsrEngine;
import com.janeluo.launcher.voice.asr.MockAsrEngine;
import com.janeluo.launcher.voice.audio.AudioFocusHelper;
import com.janeluo.launcher.voice.audio.VoiceRecorder;
import com.janeluo.launcher.voice.intent.IntentFastPath;
import com.janeluo.launcher.voice.llm.ContextBuilder;
import com.janeluo.launcher.voice.llm.LlmClient;
import com.janeluo.launcher.voice.llm.LlmConfig;
import com.janeluo.launcher.voice.sds.PlatformClient;
import com.janeluo.launcher.voice.sds.SemanticBuilder;
import com.janeluo.launcher.voice.skill.ChatSkills;
import com.janeluo.launcher.voice.skill.SkillRegistry;
import com.janeluo.launcher.voice.tts.TtsPlayer;
import com.janeluo.launcher.voice.wake.HardKeyChannel;
import com.janeluo.launcher.voice.wake.HardKeyProbe;
import com.janeluo.launcher.voice.wake.StockWakeBridge;
import com.janeluo.launcher.voice.wake.StockSourceChannel;
import com.janeluo.launcher.voice.wake.WakeManager;
import com.janeluo.launcher.voice.wake.WakeWordSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 语音助手会话状态机（Spec §3）：IDLE → WAKING → LISTENING → THINKING → SPEAKING → IDLE。
 *
 * 单一会话、单路录音：任何时刻只有一个 pipeline 在跑；新唤醒按当前阶段决定
 * "打断播报 / 结束聆听 / 重新开始"。所有重活（录音、网络、TTS）在后台线程，
 * 主线程只做状态广播与 UI。
 */
public final class VoiceAssistant implements WakeManager.Listener {
    private static final VoiceAssistant INSTANCE = new VoiceAssistant();
    public static VoiceAssistant get() { return INSTANCE; }

    /** 浮层淡出时间（回答结束后）。 */
    private static final long AUTO_HIDE_MS = 4000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "voice-pipeline");
        t.setDaemon(true);
        return t;
    });
    private final VoiceState state = new VoiceState();
    private final List<ContextBuilder.Turn> history = new ArrayList<>();

    private Context app;
    private VoiceConfig cfg;
    private AudioFocusHelper focus;
    private VoiceRecorder recorder;
    private AsrEngine cloudAsr;
    private AsrEngine mockAsr;
    private TtsPlayer tts;
    private volatile SkillRegistry skills;
    private volatile IntentFastPath fastPath;
    private HardKeyProbe hardKeyProbe;
    private StockWakeBridge stockWake;
    private StockSourceChannel stockSource;
    private WakeWordSettings wakeWordSettings;
    private android.content.BroadcastReceiver dockReceiver;

    private WeakReference<HomeActivity> homeRef;
    private volatile boolean started;
    private volatile int stage = VoiceState.IDLE;
    private int asrRetry;
    private boolean cancelOnFinish;
    private String lastUserText = "";
    private long sessionId;
    private LlmClient activeLlm;
    private com.janeluo.launcher.voice.net.MockLlmServer mockLlm;
    /** 本轮是否已经把流式文本喂给 TTS（决定 finishTurn 是否要重置重播）。 */
    private volatile boolean ttsStreamed;

    // ---------------- 连续对话（Spec §9 / A16） ----------------
    /** 追加聆听窗口：播报结束后保留 10s，期间说话直接进入同一会话。 */
    private static final long FOLLOW_UP_MS = 10000L;
    /** 单会话最多追加次数与总时长上限，避免误唤醒与长时间占用麦克风。 */
    private static final int FOLLOW_UP_MAX = 3;
    private static final long SESSION_MAX_MS = 90000L;

    private int followUpCount;
    private long sessionStartMs;
    private long followUpEndMs;
    private volatile boolean followUpWindow;
    /** finishTurn 置位：只有"正常回答结束"才允许进入追加聆听，错误提示不进入。 */
    private boolean followUpEligible;
    /** 文本/建议词接管本次会话：录音回调到达时只忽略，不当作"没听清"。 */
    private boolean textOverride;

    private final Runnable followUpTick = new Runnable() {
        @Override public void run() {
            if (!followUpWindow) return;
            if (stage != VoiceState.LISTENING) {
                followUpWindow = false;
                state.followUp = false;
                state.followUpMs = 0L;
                return;
            }
            long left = followUpEndMs - SystemClock.elapsedRealtime();
            state.followUp = true;
            state.followUpMs = Math.max(0L, left);
            pushState();
            if (left <= 0L) {
                endFollowUpWindow();
                return;
            }
            main.postDelayed(this, 250L);
        }
    };

    private VoiceAssistant() {}

    // ---------------- 生命周期 ----------------
    public synchronized void init(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        cfg = new VoiceConfig(app);
        focus = new AudioFocusHelper(app);
        recorder = new VoiceRecorder(app, focus);
        cloudAsr = new CloudAsrEngine(cfg);
        mockAsr = new MockAsrEngine();
        tts = new TtsPlayer(app, focus, cfg.ttsRate());
        tts.setListener(ttsListener);
        skills = new SkillRegistry(app, new SemanticBuilder(cfg));
        fastPath = new IntentFastPath(app, skills);
        wakeWordSettings = new WakeWordSettings(app);
        com.janeluo.launcher.voice.sds.SemanticCatalog.setOverride(cfg.semanticOverride());
        mockLlm = new com.janeluo.launcher.voice.net.MockLlmServer();
        if (cfg.demo()) mockLlm.start();
        PlatformClient.get().attach(app);
        VoiceProbe.log("启动", "配置：mode=" + cfg.semanticMode()
                + " demo=" + cfg.demo() + " tts=" + cfg.ttsEnabled()
                + " key=" + cfg.maskedKey());
    }

    /** 由 LauncherService 调用：注册唤醒通道与 TTS。 */
    public synchronized void start() {
        if (started || app == null) return;
        started = true;
        WakeManager.get().setListener(this);
        hardKeyProbe = new HardKeyProbe(app, cfg);
        stockWake = new StockWakeBridge(app, cfg);
        stockSource = new StockSourceChannel(app, cfg);
        stockWake.setWakeWord(wakeWordSettings.currentWord());
        // 首启就把 ⑤/⑥ 的真实状态接到诊断汇总，避免面板上显示 "?"
        stockWake.setStateListener(() -> hardKeyProbe.setStockFlags(stockWake.channelFlags()));
        if (cfg.demo() && !mockLlm.running()) mockLlm.start();
        worker.execute(() -> {
            hardKeyProbe.start();
            stockWake.start();
            stockSource.start();
            hardKeyProbe.setStockFlags(stockWake.channelFlags());
            tts.init(app);
        });
        registerDockReceiver();
        VoiceProbe.log("启动", "唤醒通道已注册，唤醒词=" + wakeWordSettings.currentWord());
    }

    /**
     * 语音入口广播的运行时接收器。
     *
     * Android 8+ 对清单接收器的隐式广播有限制（"Background execution not allowed"），
     * DOCK_CLICK 这类由 SystemUI/原车桌面发出的无包名广播在清单里收不到；
     * 运行时注册的接收器不受该限制，因此这里并行注册一份（去重由 WakeManager 负责）。
     */
    private void registerDockReceiver() {
        if (dockReceiver != null) return;
        dockReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String action = intent.getAction();
                // 调试入口同样走运行时接收器：清单接收器在 API 26+ 收不到隐式广播
                if ("com.janeluo.launcher.action.VOICE_MOCK_TEXT".equals(action)) {
                    com.janeluo.launcher.voice.asr.MockAsrEngine.setPreset(
                            intent.getStringExtra("text"));
                    return;
                }
                if ("com.janeluo.launcher.action.VOICE_TEXT".equals(action)) {
                    // 诊断/自动化：等价于点建议词，直接走一轮文本对话
                    submitText(intent.getStringExtra("text"));
                    return;
                }
                if ("com.janeluo.launcher.action.VOICE_WAKE".equals(action)) {
                    WakeManager.get().wake(intent.getIntExtra("source", WakeManager.SOURCE_DEBUG),
                            intent.getStringExtra("detail"));
                    return;
                }
                String iconType = intent.getStringExtra("icon_type");
                if (iconType == null) iconType = intent.getStringExtra("iconType");
                wakeFromDock(action, iconType);
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction("com.gwm.voice.action.DOCK_CLICK");
        f.addAction("com.android.systemui.intent.action.DOCK_CLICK");
        f.addAction("com.janeluo.launcher.action.VOICE_WAKE");
        f.addAction("com.janeluo.launcher.action.VOICE_MOCK_TEXT");
        f.addAction("com.janeluo.launcher.action.VOICE_TEXT");
        f.setPriority(600);
        try {
            app.registerReceiver(dockReceiver, f);
            VoiceProbe.log("启动", "DOCK_CLICK 运行时接收器已注册");
        } catch (Throwable t) {
            VoiceProbe.log("启动", "DOCK_CLICK 注册失败: " + t);
        }
    }

    public synchronized void stop() {
        if (!started) return;
        started = false;
        if (hardKeyProbe != null) hardKeyProbe.stop();
        if (stockWake != null) stockWake.stop();
        if (stockSource != null) stockSource.stop();
        if (dockReceiver != null) {
            try { app.unregisterReceiver(dockReceiver); } catch (Throwable ignored) {}
            dockReceiver = null;
        }
        tts.release();
    }

    public void attachHome(HomeActivity a) {
        homeRef = a == null ? null : new WeakReference<>(a);
        // 车机前台变化时同步一次抑制开关（用户在设置里改过）
        if (a != null && hardKeyProbe != null) hardKeyProbe.applySuppress(cfg.suppressStock());
    }

    public void detachHome(HomeActivity a) {
        HomeActivity cur = home();
        if (cur != null && cur == a) homeRef = null;
    }

    public HomeActivity home() {
        WeakReference<HomeActivity> ref = homeRef;
        return ref == null ? null : ref.get();
    }

    /** 主线程执行（技能从后台线程调用 UI 时用）。 */
    public void ui(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else main.post(r);
    }

    /** 抑制原车语音开关变化（设置页调用）。 */
    public void applySuppress(boolean on) {
        if (hardKeyProbe != null) hardKeyProbe.applySuppress(on);
        VoiceProbe.log("设置", "抑制原车语音=" + on);
    }

    /** 演示/自检模式运行时切换：立即启停内置 mock LLM 端点。 */
    public void setDemoMode(boolean on) {
        cfg.setDemo(on);
        if (on) {
            if (!mockLlm.running()) mockLlm.start();
        } else {
            mockLlm.stop();
        }
        VoiceProbe.log("设置", "演示模式=" + on);
    }

    public void setTtsRate(float rate) {
        if (tts != null) tts.setRate(rate);
        VoiceProbe.log("设置", "语速=" + rate);
    }

    /** 通道开关变化：重建唤醒通道（关闭的通道不再订阅/绑定）。 */
    public synchronized void applyChannel(int index, boolean enabled) {
        if (!started || cfg == null) return;
        cfg.setChannel(index, enabled);
        VoiceProbe.log("设置", "通道" + index + " -> " + enabled + "，重建唤醒通道");
        worker.execute(() -> {
            if (hardKeyProbe != null) hardKeyProbe.stop();
            if (stockWake != null) stockWake.stop();
            if (stockSource != null) stockSource.stop();
            hardKeyProbe = new HardKeyProbe(app, cfg);
            stockWake = new StockWakeBridge(app, cfg);
            stockSource = new StockSourceChannel(app, cfg);
            stockWake.setWakeWord(wakeWordSettings.currentWord());
            stockWake.setStateListener(() -> hardKeyProbe.setStockFlags(stockWake.channelFlags()));
            hardKeyProbe.start();
            stockWake.start();
            stockSource.start();
            hardKeyProbe.setStockFlags(stockWake.channelFlags());
        });
    }

    /** 语义组装模式/覆盖变化后重建技能表（无需重启）。 */
    public synchronized void reloadSemantic() {
        if (app == null) return;
        com.janeluo.launcher.voice.sds.SemanticCatalog.setOverride(cfg.semanticOverride());
        skills = new SkillRegistry(app, new SemanticBuilder(cfg));
        fastPath = new IntentFastPath(app, skills);
        VoiceProbe.log("设置", "语义配置已重载 mode=" + cfg.semanticMode());
    }

    // ---------------- 对外状态 ----------------
    public VoiceState state() { return state; }

    public int stage() { return stage; }

    public String stageName() { return VoiceState.stageName(stage); }

    public long sessionId() { return sessionId; }

    public boolean isDemo() { return cfg != null && cfg.demo(); }

    public List<ContextBuilder.Turn> history() { return history; }

    // ---------------- 唤醒入口 ----------------
    @Override public void onWake(int source, String detail) {
        if (cfg == null || !cfg.enabled()) {
            VoiceProbe.log("唤醒", "总开关关闭，忽略 " + WakeManager.name(source));
            return;
        }
        if (source == WakeManager.SOURCE_STOCK_WAKE && cfg.suppressStock()) {
            com.janeluo.launcher.voice.wake.SuppressHelper.dismissStockUi(app);
        }
        int s = stage;
        if (s == VoiceState.LISTENING && cfg.demo()) {
            // 演示模式不跑录音线程，直接重开一轮
            VoiceProbe.log("唤醒", "演示模式聆听中，重新开始会话");
            startSession();
            return;
        }
        if (s == VoiceState.LISTENING) {
            // 聆听中再按一次：结束本次会话（不识别）
            VoiceProbe.log("唤醒", "聆听中，结束本次会话");
            cancelOnFinish = true;
            recorder.stop();
            return;
        }
        if (s == VoiceState.SPEAKING) {
            VoiceProbe.log("唤醒", "播报中，打断并重新聆听");
            tts.stop();
        }
        if (s == VoiceState.THINKING || s == VoiceState.WAKING) {
            VoiceProbe.log("唤醒", "处理中，取消上一轮");
            if (activeLlm != null) activeLlm.cancel();
            cloudAsr.cancel();
            if (recorder.isRunning()) { cancelOnFinish = true; recorder.stop(); }
        }
        startSession();
    }

    /** HomeActivity.dispatchKeyEvent 转发；返回 true 表示已处理。 */
    public boolean onKeyEvent(KeyEvent e) {
        if (e == null || !HardKeyChannel.enabled(cfg, HardKeyChannel.KEY_EVENT)) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (e.getRepeatCount() > 0) return true;
        if (!HardKeyProbe.isWakeKey(e.getKeyCode())) return false;
        VoiceProbe.channel("通道② KeyEvent",
                "keyCode=" + HardKeyProbe.keyName(e.getKeyCode()), "ACTION_DOWN");
        WakeManager.get().wake(WakeManager.SOURCE_KEY,
                HardKeyProbe.keyName(e.getKeyCode()));
        return true;
    }

    /** DockReceiver 转发：DOCK_CLICK 广播。 */
    public void wakeFromDock(String action, String iconType) {
        if (cfg == null) return;
        if (!HardKeyChannel.enabled(cfg, HardKeyChannel.DOCK_BROADCAST)) return;
        VoiceProbe.channel("通道① Dock", action, "icon_type=" + iconType);
        // systemui 的 icon_type 只有语音图标才唤起
        if (action.contains("systemui") && iconType != null
                && !iconType.toLowerCase().contains("voice")) {
            VoiceProbe.log("通道① Dock", "icon_type=" + iconType + " 非语音，忽略");
            return;
        }
        WakeManager.get().wake(WakeManager.SOURCE_DOCK_CLICK, action + " icon_type=" + iconType);
    }

    /** 屏幕入口（Dock 语音按钮）。 */
    public void wakeFromScreen() {
        WakeManager.get().wake(WakeManager.SOURCE_SCREEN, "screen");
    }

    /** 浮层点击空白/BACK：立即退出。 */
    public void dismiss() {
        VoiceProbe.log("会话", "用户退出");
        cancelOnFinish = true;
        followUpWindow = false;
        followUpEligible = false;
        state.followUp = false;
        state.followUpMs = 0L;
        main.removeCallbacks(followUpTick);
        if (activeLlm != null) activeLlm.cancel();
        cloudAsr.cancel();
        if (recorder.isRunning()) { textOverride = true; recorder.stop(); }
        tts.stop();
        PlatformClient.get().abandonFocus();
        setStage(VoiceState.IDLE);
        setVisible(false);
    }

    // ---------------- 会话流程 ----------------
    private void startSession() {
        sessionId++;
        state.sessionId = sessionId;
        state.demo = cfg.demo();
        state.userText = "";
        state.answerText = "";
        state.hint = "";
        state.level = 0f;
        state.followUp = false;
        state.followUpMs = 0L;
        state.streaming = false;
        asrRetry = 0;
        cancelOnFinish = false;
        textOverride = false;
        ttsStreamed = false;
        followUpCount = 0;
        followUpWindow = false;
        followUpEligible = false;
        sessionStartMs = SystemClock.elapsedRealtime();
        main.removeCallbacks(followUpTick);
        tts.reset();
        VoiceProbe.markSessionStart();
        setVisible(true);
        setStage(VoiceState.WAKING);

        if (!VoiceRecorder.hasPermission(app)) {
            VoiceProbe.log("录音", "无麦克风权限");
            sayError("需要麦克风权限，请在设置里授权后再试");
            return;
        }
        worker.execute(() -> {
            PlatformClient.get().requestFocus();
            startListening();
        });
    }

    private void startListening() {
        startListening(false);
    }

    /**
     * @param followUp true = 连续对话的追加聆听：无人声窗口 10s，超时静默收起，
     *                 不走"没听清"重试；演示模式不自动产出预设文本（否则会无限自我对话）。
     */
    private void startListening(final boolean followUp) {
        ui(() -> {
            state.userText = "";
            state.answerText = "";
            state.followUp = followUp;
            state.followUpMs = followUp ? FOLLOW_UP_MS : 0L;
            setStage(VoiceState.LISTENING);
            VoiceProbe.log("会话", (followUp ? "追加聆听 #" + followUpCount : "开始聆听") + " / 会话 " + sessionId);
            if (cfg.demo()) {
                if (followUp) {
                    // 演示模式没有麦克风：窗口保留，由建议词/调试文本继续同一会话
                    return;
                }
                // 演示/自检：不碰麦克风，直接按预设文本产出识别结果
                main.postDelayed(() -> {
                    if (stage != VoiceState.LISTENING) return;
                    setStage(VoiceState.THINKING);
                    mockAsr.recognize(null, new AsrEngine.Callback() {
                        @Override public void onResult(String text) { handleText(text.trim()); }
                        @Override public void onError(String message) { asrFallback(message); }
                    });
                }, 800L);
                return;
            }
            recorder.start(recorderListener, followUp ? (int) FOLLOW_UP_MS : 6000);
        });
    }

    private final VoiceRecorder.Listener recorderListener = new VoiceRecorder.Listener() {
        @Override public void onAmplitude(float level) {
            state.level = level;
            EventCenter.sendEvent(EventConstant.VOICE_LEVEL, level);
        }

        @Override public void onSpeechDetected() {
            // 追加窗口内一旦开口，窗口使命结束，继续走正常识别/回答
            if (followUpWindow) {
                followUpWindow = false;
                state.followUp = false;
                state.followUpMs = 0L;
                main.removeCallbacks(followUpTick);
                VoiceProbe.log("会话", "追加聆听期内检测到人声，转入本轮识别");
                pushState();
            }
        }

        @Override public void onFinished(byte[] wav, int durationMs, boolean hadSpeech) {
            state.level = 0f;
            EventCenter.sendEvent(EventConstant.VOICE_LEVEL, 0f);
            if (textOverride) {
                // 文本/建议词已接管本次会话，忽略录音结果
                textOverride = false;
                return;
            }
            if (cancelOnFinish) {
                cancelOnFinish = false;
                endSession();
                return;
            }
            if (!hadSpeech) {
                if (followUpWindow) {
                    endFollowUpWindow();
                    return;
                }
                VoiceProbe.log("会话", "无人声");
                if (asrRetry == 0) {
                    asrRetry++;
                    say("没听清，请再说一遍", true, VoiceAssistant.this::startListening);
                } else {
                    endSession();
                }
                return;
            }
            followUpWindow = false;
            state.followUp = false;
            main.removeCallbacks(followUpTick);
            recognize(wav, durationMs);
        }

        @Override public void onError(String message) {
            VoiceProbe.log("录音", "错误: " + message);
            sayError(message);
        }
    };

    private void recognize(byte[] wav, int durationMs) {
        setStage(VoiceState.THINKING);
        final AsrEngine engine = cfg.demo() ? mockAsr : cloudAsr;
        VoiceProbe.log("会话", "识别引擎=" + engine.name() + " 时长=" + durationMs + "ms");
        engine.recognize(wav, new AsrEngine.Callback() {
            @Override public void onResult(String text) {
                if (text == null || text.trim().isEmpty()) {
                    if (asrRetry == 0) {
                        asrRetry++;
                        say("没听清，请再说一遍", true, VoiceAssistant.this::startListening);
                    } else {
                        endSession();
                    }
                    return;
                }
                handleText(text.trim());
            }

            @Override public void onError(String message) {
                VoiceProbe.log("ASR", "失败: " + message);
                asrFallback(message);
            }
        });
    }

    /** 识别不可用：演示模式直接给预设回答，否则如实说明。 */
    private void asrFallback(String reason) {
        if (cfg.demo()) {
            String preset = MockAsrEngine.preset();
            if (!preset.isEmpty()) {
                handleText(preset);
                return;
            }
        }
        String hint = reason == null || reason.isEmpty() ? "识别失败" : reason;
        if (hint.contains("未配置")) {
            sayError("还没配置识别服务，可以在设置里填写接口和密钥，或打开演示模式");
        } else {
            sayError("网络或识别服务不稳定，再说一次试试");
        }
    }

    /** 文本 → 快表 → （必要时）LLM。 */
    private void handleText(final String text) {
        lastUserText = text;
        state.userText = text;
        state.hint = "";
        pushState();
        VoiceProbe.log("理解", "用户: " + text);

        worker.execute(() -> {
            // 0) 演示模式：走本地 mock LLM 端点，把 SSE/工具调用/回填整条链路跑通
            if (cfg.demo() && mockLlm.running()) {
                LlmConfig demo = new LlmConfig();
                demo.baseUrl = mockLlm.baseUrl();
                demo.apiKey = "mock-key-demo";
                demo.model = "mock";
                llmTurn(text, demo, 0);
                return;
            }

            // 1) 本地快表：零延迟、断网可用
            String fast;
            try {
                fast = fastPath.handle(text);
            } catch (Throwable t) {
                VoiceProbe.log("快表", "异常: " + t);
                fast = null;
            }
            if (fast != null) {
                finishTurn(text, fast);
                return;
            }

            // 2) 演示模式：本地问答兜底
            if (cfg.demo()) {
                String[] out = {null};
                if (ChatSkills.localAnswer(text, out)) {
                    finishTurn(text, out[0]);
                } else {
                    finishTurn(text, "演示模式下我只演示开空调、切歌、导航这类指令");
                }
                return;
            }

            // 3) 未配置模型：本地问答兜底 + 明确提示
            LlmConfig lc = LlmConfig.from(cfg);
            if (!lc.usable()) {
                String[] out = {null};
                if (ChatSkills.localAnswer(text, out)) {
                    finishTurn(text, out[0]);
                } else {
                    finishTurn(text, "还没配置对话服务，可以去设置里填写，或者直接说开空调、切歌这类指令");
                }
                return;
            }

            // 4) LLM 工具调用
            llmTurn(text, lc, 0);
        });
    }

    private void llmTurn(final String userText, final LlmConfig lc, final int round) {
        setStage(VoiceState.THINKING);
        if (round == 0) ttsStreamed = false;
        final LlmClient client = new LlmClient(lc);
        activeLlm = client;
        JSONArray messages;
        try {
            messages = ContextBuilder.messages(userText, history, DataHub.get().carAvailable());
        } catch (Throwable t) {
            VoiceProbe.log("LLM", "构造消息失败: " + t);
            finishTurn(userText, "刚才没组织好语言，再说一次试试");
            return;
        }
        final String tools = round == 0 ? skills.toolsJson() : null;
        final StringBuilder streamed = new StringBuilder();
        client.chat(messages, tools, new LlmClient.Callback() {
            @Override public void onPartial(String textSoFar) {
                streamed.setLength(0);
                streamed.append(textSoFar);
                state.answerText = textSoFar;
                state.streaming = true;
                pushState();
                if (!cfg.ttsEnabled()) return;
                if (stage != VoiceState.SPEAKING) setStage(VoiceState.SPEAKING);
                ttsStreamed = true;
                tts.feed(textSoFar);
            }

            @Override public void onToolCalls(List<LlmClient.ToolCall> calls, String content) {
                worker.execute(() -> {
                    String results = executeTools(calls);
                    VoiceProbe.log("LLM", "工具结果: " + results.replace('\n', ' '));
                    if (round >= 1) {
                        // 第二轮仍然要求调工具：直接用工具结果作答，避免死循环
                        finishTurn(userText, firstLine(results));
                        return;
                    }
                    llmFollowUp(userText, lc, messages, calls, content, results);
                });
            }

            @Override public void onDone(String content) {
                worker.execute(() -> finishTurn(userText, content.trim()));
            }

            @Override public void onError(String message) {
                worker.execute(() -> {
                    VoiceProbe.log("LLM", "失败: " + message);
                    String[] out = {null};
                    if (ChatSkills.localAnswer(userText, out)) {
                        finishTurn(userText, out[0]);
                        return;
                    }
                    if (message.contains("网络") || message.contains("HTTP") || message.contains("超时")) {
                        sayError("网络不可用，先试试开空调、切歌这类操作");
                    } else {
                        sayError("刚才没处理成功，再说一次试试");
                    }
                });
            }
        });
    }

    /** 工具结果回填后请求第二轮自然语言回复。 */
    private void llmFollowUp(String userText, LlmConfig lc, JSONArray messages,
                             List<LlmClient.ToolCall> calls, String content, String results) {
        try {
            JSONArray arr = new JSONArray(messages.toString());
            JSONObject assistant = new JSONObject();
            assistant.put("role", "assistant");
            assistant.put("content", content == null ? "" : content);
            JSONArray toolCalls = new JSONArray();
            for (LlmClient.ToolCall c : calls) {
                toolCalls.put(new JSONObject()
                        .put("id", c.id)
                        .put("type", "function")
                        .put("function", new JSONObject().put("name", c.name).put("arguments", c.arguments)));
            }
            assistant.put("tool_calls", toolCalls);
            arr.put(assistant);
            for (int i = 0; i < calls.size(); i++) {
                LlmClient.ToolCall c = calls.get(i);
                arr.put(new JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", c.id)
                        .put("content", i == 0 ? results : "已执行"));
            }
            LlmClient client = new LlmClient(lc);
            activeLlm = client;
            final StringBuilder streamed = new StringBuilder();
            client.chat(arr, null, new LlmClient.Callback() {
                @Override public void onPartial(String textSoFar) {
                    streamed.setLength(0);
                    streamed.append(textSoFar);
                    state.answerText = textSoFar;
                    state.streaming = true;
                    pushState();
                    if (!cfg.ttsEnabled()) return;
                    if (stage != VoiceState.SPEAKING) setStage(VoiceState.SPEAKING);
                    ttsStreamed = true;
                    tts.feed(textSoFar);
                }

                @Override public void onToolCalls(List<LlmClient.ToolCall> c2, String content2) {
                    finishTurn(userText, firstLine(results));
                }

                @Override public void onDone(String c2) {
                    worker.execute(() -> finishTurn(userText, c2.trim()));
                }

                @Override public void onError(String message) {
                    worker.execute(() -> finishTurn(userText, firstLine(results)));
                }
            });
        } catch (Throwable t) {
            VoiceProbe.log("LLM", "第二轮构造失败: " + t);
            finishTurn(userText, firstLine(results));
        }
    }

    private String executeTools(List<LlmClient.ToolCall> calls) {
        StringBuilder sb = new StringBuilder();
        for (LlmClient.ToolCall c : calls) {
            String out = skills.execute(c.name, c.arguments);
            if (sb.length() > 0) sb.append('\n');
            sb.append(out);
        }
        return sb.toString();
    }

    /** 一轮结束：写入历史 + 播报。 */
    private void finishTurn(String userText, String answer) {
        state.streaming = false;
        final String text = answer == null || answer.trim().isEmpty() ? "好的" : answer.trim();
        state.answerText = text;
        pushState();
        trimHistory(userText, text);
        VoiceProbe.log("会话", "助手: " + text);
        followUpEligible = true;
        if (!cfg.ttsEnabled()) {
            ackAndEnd();
            return;
        }
        setStage(VoiceState.SPEAKING);
        if (!ttsStreamed) {
            // 非流式（快表/技能直答）：整句喂入
            tts.reset();
            tts.feed(text);
        }
        // 流式已在 onPartial 里喂过，这里只补齐尾句，避免整段重播（A7）
        tts.finish(text);
        ttsStreamed = false;
    }

    private void trimHistory(String user, String answer) {
        synchronized (history) {
            history.add(new ContextBuilder.Turn(user, answer));
            while (history.size() > ContextBuilder.HISTORY_TURNS) history.remove(0);
        }
    }

    /** 最近 3 轮问答快照（成对），供对话卡渲染。 */
    private String[] snapshotTurns() {
        synchronized (history) {
            int n = Math.min(history.size(), ContextBuilder.HISTORY_TURNS);
            String[] out = new String[n * 2];
            int j = 0;
            for (int i = history.size() - n; i < history.size(); i++) {
                ContextBuilder.Turn t = history.get(i);
                out[j++] = t.user;
                out[j++] = t.assistant;
            }
            return out;
        }
    }

    private final TtsPlayer.Listener ttsListener = new TtsPlayer.Listener() {
        @Override public void onSpeakStart(String sentence) {
            if (stage != VoiceState.SPEAKING) setStage(VoiceState.SPEAKING);
        }

        @Override public void onAllDone() { ackAndEnd(); }

        @Override public void onUnavailable(String reason) {
            VoiceProbe.log("TTS", "降级纯文字: " + reason);
            state.hint = "语音播报不可用，已改为文字显示";
            pushState();
            ackAndEnd();
        }
    };

    /** 回答结束：连续对话开启时进入 10s 追加聆听，否则回 IDLE 并在 4s 后收起。 */
    private void ackAndEnd() {
        // 错误态的卡片要留在屏幕上等「再说一次」，不能被 TTS 的收尾回调打断
        if (stage == VoiceState.ERROR) return;
        boolean eligible = followUpEligible;
        followUpEligible = false;
        if (eligible && canFollowUp()) {
            startFollowUpWindow();
            return;
        }
        setStage(VoiceState.IDLE);
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, AUTO_HIDE_MS);
    }

    private boolean canFollowUp() {
        if (cfg == null || !cfg.continuous()) return false;
        if (followUpCount >= FOLLOW_UP_MAX) return false;
        if (SystemClock.elapsedRealtime() - sessionStartMs >= SESSION_MAX_MS) return false;
        return cfg.demo() || VoiceRecorder.hasPermission(app);
    }

    private void startFollowUpWindow() {
        followUpCount++;
        followUpWindow = true;
        followUpEligible = false;
        followUpEndMs = SystemClock.elapsedRealtime() + FOLLOW_UP_MS;
        state.followUp = true;
        state.followUpMs = FOLLOW_UP_MS;
        VoiceProbe.log("会话", "进入追加聆听 #" + followUpCount + "（" + FOLLOW_UP_MS + "ms）");
        main.removeCallbacks(followUpTick);
        main.post(followUpTick);
        startListening(true);
    }

    /** 追加窗口静默结束：不播报收尾语，直接收起（夜间/行驶中不打扰）。 */
    private void endFollowUpWindow() {
        if (!followUpWindow) return;
        followUpWindow = false;
        state.followUp = false;
        state.followUpMs = 0L;
        main.removeCallbacks(followUpTick);
        VoiceProbe.log("会话", "追加聆听静默结束，收起");
        setStage(VoiceState.IDLE);
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, 300L);
    }

    /**
     * 建议词 / 文本直接执行（Spec §9 / A15）：不需要麦克风。
     * 会话已打开时沿用当前会话（上下文生效），否则新开一轮。
     */
    public void submitText(final String raw) {
        if (cfg == null || raw == null || raw.trim().isEmpty()) return;
        final String text = raw.trim();
        VoiceProbe.log("理解", "建议词: " + text);
        followUpWindow = false;
        followUpEligible = false;
        state.followUp = false;
        state.followUpMs = 0L;
        main.removeCallbacks(followUpTick);
        if (stage == VoiceState.SPEAKING) tts.stop();
        if (activeLlm != null) activeLlm.cancel();
        if (recorder.isRunning()) {
            textOverride = true;
            recorder.stop();
        }
        if (stage == VoiceState.IDLE) {
            sessionId++;
            state.sessionId = sessionId;
            state.demo = cfg.demo();
            state.hint = "";
            followUpCount = 0;
            sessionStartMs = SystemClock.elapsedRealtime();
        }
        setVisible(true);
        setStage(VoiceState.THINKING);
        handleText(text);
    }

    /** 关闭按钮在生成期间调用：中止本轮并收起，不再进入追加聆听。 */
    public void stopGenerating() {        VoiceProbe.log("会话", "停止生成");
        if (activeLlm != null) activeLlm.cancel();
        tts.stop();
        followUpWindow = false;
        followUpEligible = false;
        state.followUp = false;
        state.followUpMs = 0L;
        main.removeCallbacks(followUpTick);
        setStage(VoiceState.IDLE);
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, 800L);
    }

    private final Runnable hideRunnable = () -> {
        if (stage == VoiceState.IDLE) setVisible(false);
    };

    /** 直接说一句（不出会话流程）：错误提示、重试引导等。 */
    private void say(String text, boolean endAfter) {
        say(text, endAfter, null);
    }

    private void say(String text, boolean endAfter, Runnable afterSpeak) {
        followUpEligible = false;
        state.streaming = false;
        state.answerText = text;
        pushState();
        VoiceProbe.log("会话", "提示: " + text);
        if (!cfg.ttsEnabled()) {
            if (afterSpeak != null) afterSpeak.run();
            else if (endAfter) ackAndEnd();
            return;
        }
        setStage(VoiceState.SPEAKING);
        tts.reset();
        tts.setListener(new TtsPlayer.Listener() {
            @Override public void onSpeakStart(String sentence) { }

            @Override public void onAllDone() {
                tts.setListener(ttsListener);
                if (afterSpeak != null) afterSpeak.run();
                else if (endAfter) ackAndEnd();
            }

            @Override public void onUnavailable(String reason) {
                tts.setListener(ttsListener);
                if (afterSpeak != null) afterSpeak.run();
                else if (endAfter) ackAndEnd();
            }
        });
        tts.feed(text);
        tts.finish(text);
    }

    /**
     * 错误态（Spec §9 / A15）：气泡给出可读原因并停在 ERROR，
     * 卡片保留「再说一次」，播报结束后不自动收起、不进入追加聆听。
     */
    private void sayError(String text) {
        final String msg = text == null || text.trim().isEmpty() ? "刚才没处理成功" : text.trim();
        followUpEligible = false;
        followUpWindow = false;
        state.followUp = false;
        state.followUpMs = 0L;
        state.streaming = false;
        main.removeCallbacks(followUpTick);
        state.hint = msg;
        setStage(VoiceState.ERROR);
        pushState();
        VoiceProbe.log("会话", "错误态: " + msg);
        dismissErrorLater();
        if (!cfg.ttsEnabled()) return;
        tts.reset();
        tts.setListener(new TtsPlayer.Listener() {
            @Override public void onSpeakStart(String sentence) { }

            @Override public void onAllDone() {
                tts.setListener(ttsListener);
            }

            @Override public void onUnavailable(String reason) {
                tts.setListener(ttsListener);
            }
        });
        tts.feed(msg);
        tts.finish(msg);
    }

    /** 错误态 15s 无人处理则收起，避免一直占着屏幕。 */
    private final Runnable errorHide = () -> {
        if (stage == VoiceState.ERROR) {
            setStage(VoiceState.IDLE);
            setVisible(false);
        }
    };

    private void dismissErrorLater() {
        main.removeCallbacks(errorHide);
        main.postDelayed(errorHide, 15000L);
    }

    /** 错误态「再说一次」：留在同一会话里重新聆听。 */
    public void retryListening() {
        if (cfg == null) return;
        VoiceProbe.log("会话", "错误态重试聆听");
        main.removeCallbacks(errorHide);
        state.hint = "";
        setVisible(true);
        setStage(VoiceState.LISTENING);
        startListening(false);
    }

    private void endSession() {
        followUpWindow = false;
        followUpEligible = false;
        state.followUp = false;
        state.followUpMs = 0L;
        main.removeCallbacks(followUpTick);
        setStage(VoiceState.IDLE);
        setVisible(false);
        PlatformClient.get().abandonFocus();
    }

    // ---------------- 状态广播 ----------------
    private void setStage(int s) {
        stage = s;
        state.stage = s;
        pushState();
        VoiceProbe.log("状态", VoiceState.stageName(s));
    }

    private void pushState() {
        state.turns = snapshotTurns();
        EventCenter.sendEvent(EventConstant.VOICE_STATE, state.copy());
    }

    private void setVisible(boolean visible) {
        EventCenter.sendEvent(EventConstant.VOICE_VISIBLE, visible);
    }

    private static String firstLine(String s) {
        if (s == null) return "好的";
        int i = s.indexOf('\n');
        return (i > 0 ? s.substring(0, i) : s).trim();
    }
}

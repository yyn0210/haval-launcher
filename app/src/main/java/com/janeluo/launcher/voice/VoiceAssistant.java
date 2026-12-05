package com.janeluo.launcher.voice;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.janeluo.launcher.BuildConfig;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.voice.asr.AsrCircuitBreaker;
import com.janeluo.launcher.voice.asr.AsrEngine;
import com.janeluo.launcher.voice.asr.AsrFailure;
import com.janeluo.launcher.voice.asr.CloudAsrEngine;
import com.janeluo.launcher.voice.asr.MockAsrEngine;
import com.janeluo.launcher.voice.asr.MockRealtimeAsrEngine;
import com.janeluo.launcher.voice.asr.OpenAiRealtimeAsrEngine;
import com.janeluo.launcher.voice.asr.StreamingAsrEngine;
import com.janeluo.launcher.voice.audio.AudioFocusHelper;
import com.janeluo.launcher.voice.audio.VoiceRecorder;
import com.janeluo.launcher.voice.intent.IntentFastPath;
import com.janeluo.launcher.voice.llm.ContextBuilder;
import com.janeluo.launcher.voice.llm.LlmClient;
import com.janeluo.launcher.voice.llm.LlmConfig;
import com.janeluo.launcher.voice.net.MockRealtimeServer;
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
    /** 回答结束后胶囊额外保留时间（可点击重开）。 */
    private static final long CAPSULE_HOLD_MS = 8000L;
    /** 录音结束等待流式最终文本的上限；超时回退整句识别。 */
    private static final long STREAM_FINAL_TIMEOUT_MS = 3500L;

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
    private volatile long sessionId;
    private volatile LlmClient activeLlm;
    private com.janeluo.launcher.voice.net.MockLlmServer mockLlm;
    /** 实时字幕：mock 实时服务（演示模式）与当前轮的流式引擎。 */
    private MockRealtimeServer mockRealtime;
    private volatile StreamTurn streamTurn;
    private long streamSeq;
    /** 本轮是否已经把流式文本喂给 TTS（决定 finishTurn 是否要重置重播）。 */
    private volatile boolean ttsStreamed;
    /** 云端 ASR 熔断器：连续网络类失败后跳过云端，避免每轮都等满 2.5s。 */
    private final AsrCircuitBreaker asrBreaker = new AsrCircuitBreaker();
    /** 流式字幕失败时保留的 partial，用于本地快表降级接管车控指令。 */
    private volatile String degradedPartial = "";

    /** 错误态 5s 倒计时；任意用户动作都会 cancel（§7.5 / 项目经理决策）。 */
    private final ErrorDwell errorDwell = new ErrorDwell();

    /** LLM 轮次代号：会话切换/打断时自增，旧回调不得再写状态或执行工具。 */
    private volatile int llmSeq;

    private boolean llmCurrent(int turn, long sid) {
        return turn == llmSeq && sid == sessionId;
    }

    /** 打断在途 LLM：取消网络请求并换代，旧回调直接丢弃。 */
    private void invalidateLlm() {
        llmSeq++;
        if (activeLlm != null) activeLlm.cancel();
    }

    // ---------------- ASR 状态机切点（契约 §5 / §9） ----------------
    /** 识别请求序号：新请求/打断时自增，旧回调一律丢弃。 */
    private int asrSeq;
    /** 识别中至少停留 420ms 才进 THINKING；<400ms 返回则直接跳过中间态。 */
    private static final long THINKING_DELAY_MS = 420L;
    /** 超过 2.5s 的识别给"网络慢"提示，但请求继续跑完。 */
    private static final long SLOW_ASR_HINT_MS = 2500L;

    private final Runnable thinkingRunnable = () -> {
        if (stage == VoiceState.LISTENING) {
            state.hint = "识别中…";
            setStage(VoiceState.THINKING);
        }
    };

    private final Runnable slowAsrHint = () -> {
        if (stage != VoiceState.THINKING) return;
        state.hint = "网络慢，正在重试…";
        pushState();
    };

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
    /** 当前录音所属会话号：旧会话的 onFinished/onError 直接丢弃。 */
    private long recordSessionId;

    private final Runnable followUpTick = new Runnable() {
        @Override public void run() {
            if (!followUpWindow) return;
            if (FollowUpTickPolicy.aborted(stage)) {
                followUpWindow = false;
                state.followUp = false;
                state.followUpMs = 0L;
                return;
            }
            long left = followUpEndMs - SystemClock.elapsedRealtime();
            state.followUp = true;
            state.followUpMs = Math.max(0L, left);
            pushState();
            if (FollowUpTickPolicy.expired(SystemClock.elapsedRealtime(), followUpEndMs)) {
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
        // 只有 debug 构建才允许把厂商 message 打进诊断日志
        AsrFailure.setDebugDetail(BuildConfig.DEBUG);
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
        mockRealtime = new MockRealtimeServer();
        if (cfg.demo()) {
            mockLlm.start();
            mockRealtime.start();
        }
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
        stockSource = createStockSource();
        stockWake.setWakeWord(wakeWordSettings.currentWord());
        // 首启就把 ⑤/⑥ 的真实状态接到诊断汇总，避免面板上显示 "?"
        stockWake.setStateListener(() -> hardKeyProbe.setStockFlags(stockWake.channelFlags()));
        if (cfg.demo() && !mockLlm.running()) mockLlm.start();
        if (cfg.demo() && (mockRealtime == null || !mockRealtime.running())) {
            if (mockRealtime == null) mockRealtime = new MockRealtimeServer();
            mockRealtime.start();
        }
        worker.execute(() -> {
            hardKeyProbe.start();
            stockWake.start();
            if (stockSource != null) stockSource.start();
            hardKeyProbe.setStockFlags(stockWake.channelFlags());
            tts.init(app);
        });
        registerDockReceiver();
        VoiceProbe.log("启动", "唤醒通道已注册 " + LogPrivacy.textHint("wakeWord", wakeWordSettings.currentWord()));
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
                if ("com.janeluo.launcher.action.VOICE_FORM".equals(action)) {
                    String form = intent.getStringExtra("form");
                    int f = "full".equalsIgnoreCase(form) ? VoiceState.FORM_FULL
                            : "capsule".equalsIgnoreCase(form) ? VoiceState.FORM_CAPSULE
                            : VoiceState.FORM_CARD;
                    String stage = intent.getStringExtra("stage");
                    int st = "waking".equalsIgnoreCase(stage) ? VoiceState.WAKING
                            : "listening".equalsIgnoreCase(stage) ? VoiceState.LISTENING
                            : "thinking".equalsIgnoreCase(stage) ? VoiceState.THINKING
                            : "speaking".equalsIgnoreCase(stage) ? VoiceState.SPEAKING
                            : "error".equalsIgnoreCase(stage) ? VoiceState.ERROR : -1;
                    debugShowForm(f, st);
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
        f.addAction("com.janeluo.launcher.action.VOICE_FORM");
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
        cancelStreaming();
        cloudAsr.cancel();
        if (hardKeyProbe != null) hardKeyProbe.stop();
        if (stockWake != null) stockWake.stop();
        if (stockSource != null) stockSource.stop();
        if (mockRealtime != null) mockRealtime.stop();
        if (dockReceiver != null) {
            try { app.unregisterReceiver(dockReceiver); } catch (Throwable ignored) {}
            dockReceiver = null;
        }
        tts.release();
    }

    /** 模拟器没有 aptiv 平台库：类加载失败时降级为“该通道不可用”，不影响其余通道。 */
    private StockSourceChannel createStockSource() {
        try {
            return new StockSourceChannel(app, cfg);
        } catch (Throwable t) {
            VoiceProbe.log("启动", "SSM 原车源通道不可用（无 aptiv 平台库）: " + t);
            return null;
        }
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
            if (mockRealtime == null) mockRealtime = new MockRealtimeServer();
            if (!mockRealtime.running()) mockRealtime.start();
        } else {
            mockLlm.stop();
            if (mockRealtime != null) mockRealtime.stop();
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
            stockSource = createStockSource();
            stockWake.setWakeWord(wakeWordSettings.currentWord());
            stockWake.setStateListener(() -> hardKeyProbe.setStockFlags(stockWake.channelFlags()));
            hardKeyProbe.start();
            stockWake.start();
            if (stockSource != null) stockSource.start();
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

    /** 动效档位/自动降级设置变化：广播给浮层立即重读。 */
    public void applyMotionPrefs() {
        EventCenter.sendEvent(EventConstant.VOICE_MOTION, Boolean.TRUE);
    }

    /**
     * 形态切换（设计基线 §6）：卡片右上角「展开」、全屏「收起」/BACK
     * 都走这里，UI 只读 {@link VoiceState#form}。语音指令触发待 ASR/意图链路确认后再接。
     */
    public void requestForm(int f) {
        interruptErrorDwell();
        int next = f == VoiceState.FORM_FULL || f == VoiceState.FORM_CAPSULE
                || f == VoiceState.FORM_CARD ? f : VoiceState.FORM_CARD;
        if (state.form == next) return;
        state.form = next;
        pushState();
        VoiceProbe.log("会话", "形态切换 -> " + next);
    }

    /** 结构化结果字段重置：技能层未返回时结果卡不显示，避免上一轮的卡残留。 */
    private void clearResult() {
        state.intentLabel = "";
        state.resultTitle = "";
        state.resultSub = "";
        state.resultIcon = "";
        state.undoLabel = "";
    }

    /**
     * 调试/QA 入口：直接打开三形态之一，便于模拟器按固定坐标截图。
     * 不启动录音与 TTS，只填一组静态演示文案；关闭走正常 dismiss。
     *
     * adb：
     *   am broadcast -a com.janeluo.launcher.action.VOICE_FORM --es form card
     *   am broadcast -a com.janeluo.launcher.action.VOICE_FORM --es form full
     *   am broadcast -a com.janeluo.launcher.action.VOICE_FORM --es form capsule
     *   am broadcast ... --es form card --es stage waking|listening|thinking|speaking|error
     */
    public void debugShowForm(int form) {
        debugShowForm(form, -1);
    }

    public void debugShowForm(int form, int forcedStage) {
        if (!BuildConfig.DEBUG) {
            VoiceProbe.log("调试", "非 debug 构建，忽略形态预览");
            return;
        }
        if (cfg == null) return;
        final int f = form == VoiceState.FORM_CAPSULE || form == VoiceState.FORM_FULL
                ? form : VoiceState.FORM_CARD;
        final int stage = forcedStage >= VoiceState.WAKING && forcedStage <= VoiceState.ERROR
                ? forcedStage
                : (f == VoiceState.FORM_CAPSULE ? VoiceState.LISTENING : VoiceState.SPEAKING);
        VoiceProbe.log("调试", "形态预览 form=" + f + " stage=" + stage);
        interruptErrorDwell();
        main.removeCallbacks(hideRunnable);
        main.removeCallbacks(capsuleHoldEnd);
        main.removeCallbacks(followUpTick);
        followUpWindow = false;
        followUpEligible = false;
        invalidateAsr();
        if (cloudAsr != null) cloudAsr.cancel();
        if (recorder.isRunning()) { textOverride = true; recorder.cancel(); }
        tts.stop();
        cancelStreaming();

        sessionId++;
        state.sessionId = sessionId;
        state.demo = cfg.demo();
        state.form = f;
        state.capsuleHold = false;
        state.followUp = false;
        state.followUpMs = 0L;
        state.errorKind = stage == VoiceState.ERROR ? VoiceState.ERR_NET : VoiceState.ERR_NONE;
        state.hint = stage == VoiceState.THINKING ? "识别中…"
                : stage == VoiceState.ERROR ? "当前没有网络" : "";
        clearResult();
        state.userText = "我有点热";
        state.answerText = stage == VoiceState.SPEAKING
                ? "已经把主驾空调调到二十度，风量三档。" : "";
        state.partialText = stage == VoiceState.LISTENING ? "打开空调" : "";
        state.speakSentence = stage == VoiceState.SPEAKING ? state.answerText : "";
        state.speakCharIndex = stage == VoiceState.SPEAKING ? 9 : -1;
        state.level = 0.42f;

        setVisible(true);
        setStage(stage);
    }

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
        // 错误态不阻塞下一次语音：唤醒先作废 5s 倒计时
        interruptErrorDwell();
        int s = stage;
        if (s == VoiceState.LISTENING && cfg.demo()) {
            // 演示模式不跑录音线程，直接重开一轮
            VoiceProbe.log("唤醒", "演示模式聆听中，重新开始会话");
            startSession();
            return;
        }
        if (s == VoiceState.LISTENING) {
            // 契约 §9：手动结束也走 LISTENING → THINKING（识别已说的话），
            // 真正的取消走关闭按钮 / BACK / dismiss。
            VoiceProbe.log("唤醒", "手动结束聆听，提交识别");
            recorder.stopForSubmit();
            return;
        }
        if (s == VoiceState.SPEAKING) {
            VoiceProbe.log("唤醒", "播报中，打断并重新聆听");
            tts.stop();
            state.speakSentence = "";
            state.speakCharIndex = -1;
            invalidateLlm();
            invalidateAsr();
            if (cloudAsr != null) cloudAsr.cancel();
        }
        if (s == VoiceState.ERROR) {
            // 错误提示可能还在播：先停音频并恢复主 listener，再开会话
            VoiceProbe.log("唤醒", "错误态唤醒，停止错误提示");
            tts.stop();
            tts.setListener(ttsListener);
        }
        if (s == VoiceState.THINKING || s == VoiceState.WAKING) {
            VoiceProbe.log("唤醒", "处理中，取消上一轮");
            invalidateLlm();
            invalidateAsr();
            if (cloudAsr != null) cloudAsr.cancel();
            if (recorder.isRunning()) { cancelOnFinish = true; recorder.cancel(); }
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
    public void dismiss() { dismiss("user"); }

    /** @param reason 关闭来源：tap-outside / back / swipe-down / close-button / user */
    public void dismiss(String reason) {
        interruptErrorDwell();
        if (stage == VoiceState.IDLE && !state.capsuleHold
                && streamTurn == null && (recorder == null || !recorder.isRunning())) {
            main.removeCallbacks(hideRunnable);
            setVisible(false);
            return;
        }
        VoiceProbe.log("会话", "用户退出 reason=" + reason);
        cancelOnFinish = true;
        followUpWindow = false;
        followUpEligible = false;
        state.followUp = false;
        state.followUpMs = 0L;
        state.capsuleHold = false;
        state.errorKind = VoiceState.ERR_NONE;
        main.removeCallbacks(followUpTick);
        main.removeCallbacks(capsuleHoldEnd);
        main.removeCallbacks(hideRunnable);
        cancelStreaming();
        invalidateLlm();
        invalidateAsr();
        if (cloudAsr != null) cloudAsr.cancel();
        if (recorder.isRunning()) { textOverride = true; recorder.cancel(); }
        tts.stop();
        tts.setListener(ttsListener);
        state.speakSentence = "";
        state.speakCharIndex = -1;
        PlatformClient.get().abandonFocus();
        setStage(VoiceState.IDLE);
        setVisible(false);
    }

    /**
     * 胶囊保留期点击：重新展开同一会话。连续对话开启时直接进入追加聆听；
     * 否则展示最近一轮内容并保留 8s。
     */
    public void reopenFromCapsule() {
        if (cfg == null || stage != VoiceState.IDLE) return;
        VoiceProbe.log("会话", "胶囊点击重开");
        state.capsuleHold = false;
        main.removeCallbacks(capsuleHoldEnd);
        main.removeCallbacks(hideRunnable);
        main.removeCallbacks(followUpTick);
        state.hint = "";
        state.errorKind = VoiceState.ERR_NONE;
        clearResult();
        state.form = VoiceState.FORM_CARD;
        sessionId++;
        state.sessionId = sessionId;
        followUpCount = 0;
        sessionStartMs = SystemClock.elapsedRealtime();
        setVisible(true);
        if (cfg.continuous() && (cfg.demo() || VoiceRecorder.hasPermission(app))) {
            startFollowUpWindow();
            return;
        }
        state.partialText = "";
        pushState();
        state.capsuleHold = true;
        pushState();
        main.postDelayed(hideRunnable, AUTO_HIDE_MS);
        main.postDelayed(capsuleHoldEnd, CAPSULE_HOLD_MS);
    }

    // ---------------- 会话流程 ----------------
    private void startSession() {
        interruptErrorDwell();
        sessionId++;
        state.sessionId = sessionId;
        state.demo = cfg.demo();
        state.userText = "";
        state.answerText = "";
        state.hint = "";
        state.partialText = "";
        state.capsuleHold = false;
        state.level = 0f;
        state.followUp = false;
        state.followUpMs = 0L;
        state.streaming = false;
        state.form = VoiceState.FORM_CARD;
        state.errorKind = VoiceState.ERR_NONE;
        clearResult();
        asrRetry = 0;
        cancelOnFinish = false;
        textOverride = false;
        ttsStreamed = false;
        degradedPartial = "";
        followUpCount = 0;
        followUpWindow = false;
        followUpEligible = false;
        sessionStartMs = SystemClock.elapsedRealtime();
        main.removeCallbacks(followUpTick);
        main.removeCallbacks(capsuleHoldEnd);
        main.removeCallbacks(hideRunnable);
        clearAsrTimers();
        invalidateAsr();
        invalidateLlm();
        if (cloudAsr != null) cloudAsr.cancel();
        state.speakSentence = "";
        state.speakCharIndex = -1;
        state.speakProgressReal = false;
        cancelStreaming();
        tts.stop();
        tts.setListener(ttsListener);
        tts.reset();
        VoiceProbe.markSessionStart();
        setVisible(true);
        setStage(VoiceState.WAKING);

        if (!VoiceRecorder.hasPermission(app)) {
            VoiceProbe.log("录音", "无麦克风权限");
            sayError("需要麦克风权限，请在设置里授权后再试", VoiceState.ERR_PERM);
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
            recordSessionId = sessionId;
            state.userText = "";
            state.answerText = "";
            state.partialText = "";
            state.followUp = followUp;
            state.followUpMs = followUp ? FOLLOW_UP_MS : 0L;
            degradedPartial = "";
            StreamTurn t = openStreaming();
            state.hint = "";
            // 初次唤醒停在 WAKING，等录音首帧写入后由 onListeningStarted 切 LISTENING；
            // 追加聆听/重试时麦克风已热，直接进 LISTENING。
            if (followUp || stage == VoiceState.LISTENING) setStage(VoiceState.LISTENING);
            VoiceProbe.log("会话", (followUp ? "追加聆听 #" + followUpCount : "开始聆听") + " / 会话 " + sessionId);
            if (cfg.demo()) {
                setStage(VoiceState.LISTENING);
                if (followUp) {
                    // 演示模式没有麦克风：窗口保留，由建议词/调试文本继续同一会话，
                    // 不自动产出预设文本（否则会无限自我对话）
                    if (t != null) cancelStreaming();
                    state.hint = "";
                    pushState();
                    return;
                }
                // 演示/自检：不碰麦克风，直接按预设文本产出识别结果
                main.postDelayed(() -> {
                    if (stage != VoiceState.LISTENING) return;
                    if (t != null) {
                        if (mockRealtime != null) {
                            mockRealtime.setText(MockAsrEngine.preset().isEmpty()
                                    ? "打开空调" : MockAsrEngine.preset());
                        }
                        awaitStreamFinal(t, VoiceAssistant.this::runMockAsrTurn);
                    } else {
                        runMockAsrTurn();
                    }
                }, 800L);
                return;
            }
            recorder.start(recorderListener, followUp ? (int) FOLLOW_UP_MS : 6000);
        });
    }

    /** 演示模式的本地整句兜底（不碰麦克风）。 */
    private void runMockAsrTurn() {
        if (stage != VoiceState.LISTENING) return;
        setStage(VoiceState.THINKING);
        mockAsr.recognize(null, new AsrEngine.Callback() {
            @Override public void onResult(String text) { handleText(text.trim()); }
            @Override public void onError(String message) {
                asrFallback(AsrFailure.of(AsrFailure.Kind.NETWORK, message));
            }
        });
    }

    // ---------------- 实时字幕（流式 ASR） ----------------

    /** 一轮流式识别的上下文：引擎、累计 partial、最终文本与回退动作。 */
    private static final class StreamTurn {
        final long id;
        final StreamingAsrEngine engine;
        final long startedAt = SystemClock.elapsedRealtime();
        final StringBuilder partial = new StringBuilder();
        volatile boolean completed;
        volatile boolean failed;
        volatile boolean finishRequested;
        volatile boolean firstPartialLogged;
        volatile long firstPartialMs;
        volatile int partialCount;
        volatile String finalText = "";
        volatile String fallbackReason = "";
        volatile Runnable fallback;

        StreamTurn(long id, StreamingAsrEngine engine) {
            this.id = id;
            this.engine = engine;
        }
    }

    /**
     * 本轮聆听是否启用流式字幕：演示模式走内置 mock 服务，真实模式要求开关开启且
     * 配置了 WebSocket 地址；否则返回 null，UI 走整句识别并显示「识别中…」。
     */
    private StreamTurn openStreaming() {
        cancelStreaming();
        StreamingAsrEngine engine = null;
        if (cfg.demo() && mockRealtime != null && mockRealtime.running()) {
            engine = new MockRealtimeAsrEngine(mockRealtime);
        } else if (cfg.realtimeEnabled() && !cfg.realtimeWs().isEmpty()) {
            OpenAiRealtimeAsrEngine e = new OpenAiRealtimeAsrEngine(
                    cfg.realtimeWs(), cfg.realtimeModel(), cfg.realtimeLanguage(), cfg.key());
            if (e.isAvailable()) engine = e;
        }
        if (engine == null) return null;

        final StreamTurn t = new StreamTurn(++streamSeq, engine);
        streamTurn = t;
        state.partialText = "";
        recorder.setPcmStreaming(true);
        VoiceProbe.log("实时识别", "本轮启用 " + engine.name() + " / 会话 " + sessionId);
        engine.start(new StreamingAsrEngine.Callback() {
            @Override public void onPartial(String text) {
                if (streamTurn != t || text == null) return;
                synchronized (t.partial) {
                    t.partial.setLength(0);
                    t.partial.append(text);
                }
                state.partialText = text;
                state.hint = "";
                t.partialCount++;
                if (!t.firstPartialLogged) {
                    t.firstPartialLogged = true;
                    t.firstPartialMs = SystemClock.elapsedRealtime() - t.startedAt;
                    VoiceProbe.log("实时识别", "首个 partial +" + t.firstPartialMs + "ms");
                }
                pushState();
            }

            @Override public void onCompleted(String text) {
                if (streamTurn != t) return;
                t.completed = true;
                t.finalText = text == null ? "" : text.trim();
                VoiceProbe.log("实时识别", "最终文本 " + t.finalText.length() + " 字");
                if (t.finishRequested) finishWithStream(t);
            }

            @Override public void onError(String message) {
                if (streamTurn != t) return;
                t.failed = true;
                t.fallbackReason = "error: " + message;
                VoiceProbe.log("实时识别", "本轮失败: " + message);
                if (t.finishRequested) fallbackFromStream(t);
            }
        });
        return t;
    }

    /** 录音结束：先等流式最终文本，超时/失败回退 {@code fallback}（整句识别）。 */
    private void awaitStreamFinal(final StreamTurn t, final Runnable fallback) {
        if (t == null || streamTurn != t) {
            fallback.run();
            return;
        }
        t.fallback = fallback;
        t.finishRequested = true;
        t.engine.finish();
        if (t.completed) {
            finishWithStream(t);
            return;
        }
        main.postDelayed(() -> {
            if (streamTurn == t && !t.completed) {
                t.fallbackReason = "timeout";
                VoiceProbe.log("实时识别", "等待最终文本超时，回退整句识别");
                fallbackFromStream(t);
            }
        }, STREAM_FINAL_TIMEOUT_MS);
    }

    private void finishWithStream(StreamTurn t) {
        if (streamTurn != t) return;
        String text = t.finalText == null ? "" : t.finalText.trim();
        if (text.isEmpty()) {
            t.fallbackReason = "empty-final";
            fallbackFromStream(t);
            return;
        }
        streamTurn = null;
        try { t.engine.cancel(); } catch (Throwable ignored) {}
        recorder.setPcmStreaming(false);
        state.partialText = "";
        VoiceProbe.log("实时识别", "来源=stream partial=" + t.partialCount
                + " 首字=" + t.firstPartialMs + "ms");
        handleText(text);
    }

    private void fallbackFromStream(StreamTurn t) {
        if (streamTurn != t) return;
        streamTurn = null;
        try { t.engine.cancel(); } catch (Throwable ignored) {}
        recorder.setPcmStreaming(false);
        state.partialText = "";
        // 流式失败但已经出了 partial：留给整句失败时的本地降级（快表接管车控）
        synchronized (t.partial) { degradedPartial = t.partial.toString().trim(); }
        VoiceProbe.log("实时识别", "来源=batch reason=" + (t.fallbackReason == null || t.fallbackReason.isEmpty()
                ? "unavailable" : t.fallbackReason)
                + (degradedPartial.isEmpty() ? "" : " partial=" + degradedPartial.length() + "字"));
        Runnable f = t.fallback;
        if (f != null) f.run();
        else endSession();
    }

    private void cancelStreaming() {
        StreamTurn t = streamTurn;
        streamTurn = null;
        if (t != null) {
            try { t.engine.cancel(); } catch (Throwable ignored) {}
        }
        if (recorder != null) recorder.setPcmStreaming(false);
        state.partialText = "";
    }

    private final VoiceRecorder.Listener recorderListener = new VoiceRecorder.Listener() {
        @Override public void onAmplitude(float level) {
            state.level = level;
            EventCenter.sendEvent(EventConstant.VOICE_LEVEL, level);
        }

        @Override public void onListeningStarted() {
            // 契约 §9：录音首帧写入成功才从 WAKING 切 LISTENING
            if (stage == VoiceState.WAKING) {
                setStage(VoiceState.LISTENING);
                VoiceProbe.log("会话", "录音首帧已写入，WAKING -> LISTENING");
            }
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

        @Override public void onPcm(byte[] pcm16le, int length) {
            StreamTurn t = streamTurn;
            if (t != null) {
                try { t.engine.push(pcm16le, length); } catch (Throwable ignored) {}
            }
        }

        @Override public void onFinished(byte[] wav, int durationMs, boolean hadSpeech) {
            if (recordSessionId != sessionId) {
                VoiceProbe.log("录音", "旧会话录音回调丢弃 session=" + recordSessionId);
                return;
            }
            final long endpointAt = SystemClock.elapsedRealtime();
            state.level = 0f;
            EventCenter.sendEvent(EventConstant.VOICE_LEVEL, 0f);
            if (textOverride) {
                // 文本/建议词已接管本次会话，忽略录音结果
                textOverride = false;
                cancelStreaming();
                return;
            }
            if (cancelOnFinish) {
                cancelOnFinish = false;
                cancelStreaming();
                endSession();
                return;
            }
            if (!hadSpeech) {
                cancelStreaming();
                if (FollowUpTickPolicy.silentCloseOnNoSpeech(followUpWindow)) {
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
            // 契约 §9：端点后 200ms 内发 L1 请求。流式 partial 只保留给降级快表，
            // 不阻塞整句上传，也不与最终文本打架。
            final StreamTurn t = streamTurn;
            if (t != null) {
                synchronized (t.partial) {
                    degradedPartial = t.partial.toString().trim();
                }
                cancelStreaming();
            }
            beginRecognition(wav, durationMs, endpointAt);
        }

        @Override public void onError(String message) {
            if (recordSessionId != sessionId) return;
            VoiceProbe.log("录音", "错误: " + message);
            sayError(message, recorderErrorKind(message));
        }

        @Override public void onFailure(com.janeluo.launcher.voice.audio.RecorderFailure failure) {
            if (recordSessionId != sessionId) return;
            VoiceProbe.log("录音", "失败: " + failure);
            sayError(recorderMessage(failure),
                    failure == com.janeluo.launcher.voice.audio.RecorderFailure.NO_PERMISSION
                            ? VoiceState.ERR_PERM : VoiceState.ERR_SERVICE);
        }
    };

    /** VAD 端点：先挂起 420ms 再进 THINKING；<400ms 出结果时跳过这个中间态。 */
    private void beginRecognition(byte[] wav, int durationMs, long endpointAt) {
        final int seq = ++asrSeq;
        main.removeCallbacks(thinkingRunnable);
        main.removeCallbacks(slowAsrHint);
        main.postDelayed(thinkingRunnable, THINKING_DELAY_MS);
        main.postDelayed(() -> {
            if (seq != asrSeq) return;
            slowAsrHint.run();
        }, SLOW_ASR_HINT_MS);
        VoiceProbe.log("ASR", "端点->请求 " + (SystemClock.elapsedRealtime() - endpointAt) + "ms");
        recognize(wav, durationMs, seq);
    }

    private void recognize(byte[] wav, int durationMs, final int seq) {
        final AsrEngine engine = cfg.demo() ? mockAsr : cloudAsr;
        VoiceProbe.log("会话", "识别引擎=" + engine.name() + " 时长=" + durationMs + "ms");
        if (!cfg.demo()) {
            if (!cfg.asrConfigured()) {
                failRecognition(seq, AsrFailure.of(AsrFailure.Kind.UNCONFIGURED));
                return;
            }
            if (asrBreaker.isOpen()) {
                // 跳过分支只读熔断状态，绝不回喂熔断器（否则每试一次就续期 60s）
                AsrFailure recent = asrBreaker.lastFailure();
                VoiceProbe.log("ASR", "熔断中，跳过云端 last="
                        + (recent == null ? "-" : recent.kind().name()));
                failRecognition(seq,
                        recent == null ? AsrFailure.of(AsrFailure.Kind.NETWORK) : recent, false);
                return;
            }
        }
        final long sid = sessionId;
        engine.recognize(wav, new AsrEngine.Callback() {
            @Override public void onResult(String text) {
                if (seq != asrSeq || sid != sessionId) return;
                clearAsrTimers();
                if (text == null || text.trim().isEmpty()) {
                    if (asrRetry == 0) {
                        asrRetry++;
                        say("没听清，请再说一遍", true, VoiceAssistant.this::startListening);
                    } else {
                        endSession();
                    }
                    return;
                }
                asrBreaker.onSuccess();
                handleText(text.trim());
            }

            @Override public void onError(String message) {
                if (seq != asrSeq || sid != sessionId) return;
                VoiceProbe.log("ASR", "失败(无分类): " + message);
                failRecognition(seq, AsrFailure.of(AsrFailure.Kind.NETWORK, message));
            }

            @Override public void onFailure(AsrFailure f) {
                if (seq != asrSeq || sid != sessionId || f == null) return;
                if (f.kind() == AsrFailure.Kind.CANCELLED) return;
                VoiceProbe.log("ASR", "失败 " + LogPrivacy.failure(f) + " -> 提示: " + f.userMessage());
                failRecognition(seq, f);
            }
        });
    }

    private void failRecognition(int seq, AsrFailure f) {
        failRecognition(seq, f, true);
    }

    private void failRecognition(int seq, AsrFailure f, boolean feedBreaker) {
        if (seq != asrSeq) return;
        clearAsrTimers();
        asrFallback(f, feedBreaker);
    }

    private void clearAsrTimers() {
        main.removeCallbacks(thinkingRunnable);
        main.removeCallbacks(slowAsrHint);
    }

    private void invalidateAsr() {
        asrSeq++;
        clearAsrTimers();
    }
    /**
     * 识别失败后的降级阶梯（契约 §7）：
     *  1) 有流式 partial → 本地快表先接管车控指令；
     *  2) 演示模式 → 预设回答；
     *  3) 配置类错误 → 对症提示（不重试、不刷屏）；
     *  4) 网络/服务类 → 按错误码映射的车机提示，熔断器已开始计时。
     */
    private void asrFallback(final AsrFailure failure) {
        asrFallback(failure, true);
    }

    /**
     * @param feedBreaker 只有"真实发起过请求"的失败才喂熔断器；
     *                    熔断跳过分支传 false，避免每次尝试都把它续期 60s。
     */
    private void asrFallback(final AsrFailure failure, boolean feedBreaker) {
        final AsrFailure f = failure == null
                ? AsrFailure.of(AsrFailure.Kind.SERVER, "unknown") : failure;
        final long sid = sessionId;
        final int turn = llmSeq;

        if (!llmCurrent(turn, sid)) return;
        if (cfg.demo()) {
            String preset = MockAsrEngine.preset();
            if (!preset.isEmpty()) {
                handleText(preset);
                return;
            }
        }

        if (feedBreaker && !cfg.demo()) {
            boolean opened = asrBreaker.onFailure(f);
            if (opened) {
                VoiceProbe.log("ASR", "熔断打开：连续 " + asrBreaker.consecutiveFailures()
                        + " 次真实失败，冷却期内跳过云端");
            }
        }

        final String partial = degradedPartial;
        degradedPartial = "";
        if (!partial.isEmpty()) {
            worker.execute(() -> {
                if (!llmCurrent(turn, sid)) return;
                String fast = null;
                try {
                    fast = fastPath.handle(partial);
                } catch (Throwable t) {
                    VoiceProbe.log("ASR", "降级快表异常: " + t);
                }
                if (!llmCurrent(turn, sid)) return;
                if (fast != null) {
                    // 隐私：日志只记命中与长度，不落用户原话
                    VoiceProbe.log("ASR", "degraded=fastpath " + LogPrivacy.textHint("partial", partial));
                    lastUserText = partial;
                    state.userText = partial;
                    state.hint = "";
                    finishTurn(partial, fast);
                } else {
                    main.post(() -> {
                        if (llmCurrent(turn, sid)) showAsrError(f);
                    });
                }
            });
            return;
        }
        showAsrError(f);
    }

    /** 错误态展示：文案统一走 {@link AsrFailure#userMessage()}（≤14 字）。 */
    private void showAsrError(AsrFailure f) {
        switch (f.kind()) {
            case UNCONFIGURED:
                sayError("识别服务未配置", VoiceState.ERR_CONFIG);
                return;
            case AUTH:
                sayError("语音服务未配置", VoiceState.ERR_CONFIG);
                return;
            case EMPTY:
            case TOO_SHORT:
                if (asrRetry == 0) {
                    asrRetry++;
                    say("没听清，请再说一遍", true, VoiceAssistant.this::startListening);
                    return;
                }
                sayError("没听清，再说一次", VoiceState.ERR_ASR);
                return;
            default:
                putHintAndRetry(f);
        }
    }

    private void putHintAndRetry(AsrFailure f) {
        String msg = f.userMessage();
        if (msg == null || msg.isEmpty()) msg = "刚才没听清";
        VoiceProbe.log("ASR", "错误提示: " + msg + " / " + f.kind());
        sayError(msg, failureKind(f));
    }

    /** 文本 → 快表 → （必要时）LLM。 */
    private void handleText(final String text) {
        lastUserText = text;
        state.userText = text;
        state.hint = "";
        state.partialText = "";
        state.capsuleHold = false;
        state.errorKind = VoiceState.ERR_NONE;
        clearResult();
        main.removeCallbacks(capsuleHoldEnd);
        pushState();
        VoiceProbe.log("理解", LogPrivacy.textHint("用户", text));

        final long sid = sessionId;
        final int turn = ++llmSeq; // 快表/本地兜底也纳入代际，barge-in 后旧结果不许落盘
        worker.execute(() -> {
            if (!llmCurrent(turn, sid)) return;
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
            if (!llmCurrent(turn, sid)) return;
            if (fast != null) {
                finishTurn(text, fast);
                return;
            }

            // 2) 演示模式：本地问答兜底
            if (cfg.demo()) {
                String[] out = {null};
                boolean hit = ChatSkills.localAnswer(text, out);
                if (!llmCurrent(turn, sid)) return;
                if (hit) {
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
                boolean hit = ChatSkills.localAnswer(text, out);
                if (!llmCurrent(turn, sid)) return;
                if (hit) {
                    finishTurn(text, out[0]);
                } else {
                    finishTurn(text, "还没配置对话服务，可以去设置里填写，或者直接说开空调、切歌这类指令");
                }
                return;
            }

            // 4) LLM 工具调用
            if (!llmCurrent(turn, sid)) return;
            llmTurn(text, lc, 0);
        });
    }

    private void llmTurn(final String userText, final LlmConfig lc, final int round) {
        setStage(VoiceState.THINKING);
        if (round == 0) ttsStreamed = false;
        final int turn = ++llmSeq;
        final long sid = sessionId;
        final LlmClient client = new LlmClient(lc);
        activeLlm = client;
        JSONArray messages;
        try {
            messages = ContextBuilder.messages(userText, history, DataHub.get().carAvailable());
        } catch (Throwable t) {
            VoiceProbe.log("LLM", "构造消息失败: " + t);
            if (llmCurrent(turn, sid)) {
                finishTurn(userText, "刚才没组织好语言，再说一次试试");
            }
            return;
        }
        final String tools = round == 0 ? skills.toolsJson() : null;
        final StringBuilder streamed = new StringBuilder();
        client.chat(messages, tools, new LlmClient.Callback() {
            @Override public void onPartial(String textSoFar) {
                if (!llmCurrent(turn, sid)) return;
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
                    if (!llmCurrent(turn, sid)) return;
                    String results = executeTools(calls, turn, sid);
                    if (!llmCurrent(turn, sid)) return;
                    VoiceProbe.log("LLM", "工具结果 " + LogPrivacy.textHint("len", results));
                    if (round >= 1) {
                        // 第二轮仍然要求调工具：直接用工具结果作答，避免死循环
                        finishTurn(userText, firstLine(results));
                        return;
                    }
                    llmFollowUp(userText, lc, messages, calls, content, results, turn, sid);
                });
            }

            @Override public void onDone(String content) {
                worker.execute(() -> {
                    if (!llmCurrent(turn, sid)) return;
                    finishTurn(userText, content.trim());
                });
            }

            @Override public void onError(String message) {
                worker.execute(() -> {
                    if (!llmCurrent(turn, sid)) return;
                    VoiceProbe.log("LLM", "失败: " + message);
                    String[] out = {null};
                    boolean hit = ChatSkills.localAnswer(userText, out);
                    if (!llmCurrent(turn, sid)) return; // 本地兜底也算旧回答，不许进新会话
                    if (hit) {
                        finishTurn(userText, out[0]);
                        return;
                    }
                    if (message.contains("网络") || message.contains("HTTP") || message.contains("超时")) {
                        sayError("网络不可用，先试试开空调、切歌这类操作",
                                VoiceState.ERR_NET, turn, sid);
                    } else {
                        sayError("刚才没处理成功，再说一次试试",
                                VoiceState.ERR_SERVICE, turn, sid);
                    }
                });
            }
        });
    }

    /** 工具结果回填后请求第二轮自然语言回复。 */
    private void llmFollowUp(String userText, LlmConfig lc, JSONArray messages,
                             List<LlmClient.ToolCall> calls, String content, String results,
                             final int turn, final long sid) {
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
                    if (!llmCurrent(turn, sid)) return;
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
                    if (!llmCurrent(turn, sid)) return;
                    finishTurn(userText, firstLine(results));
                }

                @Override public void onDone(String c2) {
                    worker.execute(() -> {
                        if (!llmCurrent(turn, sid)) return;
                        finishTurn(userText, c2.trim());
                    });
                }

                @Override public void onError(String message) {
                    worker.execute(() -> {
                        if (!llmCurrent(turn, sid)) return;
                        finishTurn(userText, firstLine(results));
                    });
                }
            });
        } catch (Throwable t) {
            VoiceProbe.log("LLM", "第二轮构造失败: " + t);
            if (llmCurrent(turn, sid)) finishTurn(userText, firstLine(results));
        }
    }

    private String executeTools(List<LlmClient.ToolCall> calls, int turn, long sid) {
        StringBuilder sb = new StringBuilder();
        for (LlmClient.ToolCall c : calls) {
            // 每个工具执行前再查一次代际：旧会话能少执行一个是一个
            if (!llmCurrent(turn, sid)) break;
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
        VoiceProbe.log("会话", LogPrivacy.textHint("助手", text));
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
            state.speakSentence = sentence == null ? "" : sentence;
            state.speakCharIndex = 0;
            state.speakProgressReal = false;
            lastProgressPushMs = 0L;
            if (stage != VoiceState.SPEAKING) setStage(VoiceState.SPEAKING);
            else pushState();
        }

        @Override public void onSentenceProgress(String sentence, int charIndex) {
            if (speakingElsewhere()) return;
            if (!sentence.equals(state.speakSentence)) return; // 迟到的上一句 range
            int idx = Math.max(state.speakCharIndex, Math.max(0, charIndex));
            if (idx == state.speakCharIndex) return;
            state.speakCharIndex = idx;
            long now = SystemClock.elapsedRealtime();
            // 进度 ≤8Hz 推送，避免 90ms tick 触发整包渲染
            if (idx < sentence.length() && now - lastProgressPushMs < 120L) return;
            lastProgressPushMs = now;
            pushState();
        }

        @Override public void onAllDone() {
            state.speakSentence = "";
            state.speakCharIndex = -1;
            state.speakProgressReal = false;
            ackAndEnd();
        }

        @Override public void onUnavailable(String reason) {
            VoiceProbe.log("TTS", "降级纯文字: " + reason);
            state.speakSentence = "";
            state.speakCharIndex = -1;
            state.hint = "语音播报不可用，已改为文字显示";
            pushState();
            ackAndEnd();
        }
    };

    private long lastProgressPushMs;

    /** 错误提示语也走 TTS，但不应该覆盖正文的逐句高亮。 */
    private boolean speakingElsewhere() {
        return stage != VoiceState.SPEAKING && stage != VoiceState.IDLE;
    }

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
        state.capsuleHold = true;
        pushState();
        main.removeCallbacks(hideRunnable);
        main.removeCallbacks(capsuleHoldEnd);
        main.postDelayed(hideRunnable, AUTO_HIDE_MS);
        main.postDelayed(capsuleHoldEnd, CAPSULE_HOLD_MS);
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
        textOverride = false;
        followUpEndMs = SystemClock.elapsedRealtime() + FOLLOW_UP_MS;
        state.followUp = true;
        state.followUpMs = FOLLOW_UP_MS;
        VoiceProbe.log("会话", "进入追加聆听 #" + followUpCount + "（" + FOLLOW_UP_MS + "ms）");
        main.removeCallbacks(followUpTick);
        // 先进入聆听（内部会 setStage），再启动 tick，避免首帧 tick 看到瞬态 THINKING
        startListening(true);
        main.post(followUpTick);
    }

    /** 追加窗口静默结束：不播报收尾语，直接收起（夜间/行驶中不打扰）。 */
    private void endFollowUpWindow() {
        if (!followUpWindow) return;
        followUpWindow = false;
        state.followUp = false;
        state.followUpMs = 0L;
        state.capsuleHold = false;
        main.removeCallbacks(capsuleHoldEnd);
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
        interruptErrorDwell();
        final String text = raw.trim();
        VoiceProbe.log("理解", LogPrivacy.textHint("建议词", text));
        followUpWindow = false;
        followUpEligible = false;
        state.followUp = false;
        state.followUpMs = 0L;
        state.capsuleHold = false;
        state.partialText = "";
        main.removeCallbacks(followUpTick);
        main.removeCallbacks(capsuleHoldEnd);
        main.removeCallbacks(hideRunnable);
        cancelStreaming();
        if (stage == VoiceState.SPEAKING || stage == VoiceState.ERROR) {
            tts.stop();
            tts.setListener(ttsListener);
        }
        invalidateLlm();
        if (recorder.isRunning()) {
            textOverride = true;
            recorder.cancel();
        }
        invalidateLlm();
        ttsStreamed = false;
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
    public void stopGenerating() {
        VoiceProbe.log("会话", "停止生成");
        invalidateLlm();
        tts.stop();
        tts.setListener(ttsListener);
        cancelStreaming();
        followUpWindow = false;
        followUpEligible = false;
        state.followUp = false;
        state.followUpMs = 0L;
        state.capsuleHold = false;
        main.removeCallbacks(followUpTick);
        main.removeCallbacks(capsuleHoldEnd);
        setStage(VoiceState.IDLE);
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, 800L);
    }

    private final Runnable hideRunnable = () -> {
        if (stage == VoiceState.IDLE) setVisible(false);
    };

    /** 胶囊 8s 保留期结束：隐藏顶部胶囊（卡片早已在 4s 时收起）。 */
    private final Runnable capsuleHoldEnd = () -> {
        if (state.capsuleHold) {
            state.capsuleHold = false;
            pushState();
            if (stage == VoiceState.IDLE) setVisible(false);
        }
    };

    /** 直接说一句（不出会话流程）：错误提示、重试引导等。 */
    private void say(String text, boolean endAfter) {
        say(text, endAfter, null);
    }

    private void say(String text, boolean endAfter, Runnable afterSpeak) {
        followUpEligible = false;
        cancelStreaming();
        state.streaming = false;
        state.partialText = "";
        state.answerText = text;
        state.errorKind = VoiceState.ERR_NONE;
        clearResult();
        pushState();
        VoiceProbe.log("会话", "提示 " + LogPrivacy.textHint("text", text));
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
        sayError(text, VoiceState.ERR_SERVICE, llmSeq, sessionId);
    }

    private void sayError(String text, int errorKind) {
        sayError(text, errorKind, llmSeq, sessionId);
    }

    /** @param turn/sid 错误来源的轮次；过期则不展示错也不安装临时 listener。 */
    private void sayError(String text, int errorKind, int turn, long sid) {
        if (!llmCurrent(turn, sid)) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            sayErrorOnMain(text, errorKind, turn, sid);
        } else {
            main.post(() -> sayErrorOnMain(text, errorKind, turn, sid));
        }
    }

    /** 只在主线程执行：状态块整体原子，barge-in 要么在之前（校验失败）要么在之后（新会话覆盖）。 */
    private void sayErrorOnMain(String text, int errorKind, int turn, long sid) {
        if (!llmCurrent(turn, sid)) return;
        final String msg = text == null || text.trim().isEmpty() ? "刚才没处理成功" : text.trim();
        followUpEligible = false;
        followUpWindow = false;
        state.followUp = false;
        state.followUpMs = 0L;
        state.streaming = false;
        state.capsuleHold = false;
        main.removeCallbacks(followUpTick);
        main.removeCallbacks(capsuleHoldEnd);
        cancelStreaming();
        // 状态写入前再确认一次：旧轮次不得把 ERROR 卡写进新会话
        if (!llmCurrent(turn, sid)) return;
        state.hint = msg;
        state.errorKind = errorKind == VoiceState.ERR_NONE
                ? VoiceState.ERR_SERVICE : errorKind;
        clearResult();
        setStage(VoiceState.ERROR);
        pushState();
        VoiceProbe.log("会话", "错误态(" + state.errorKind + "): " + msg);
        dismissErrorLater();
        if (!cfg.ttsEnabled()) return;
        if (!llmCurrent(turn, sid)) return; // 到装 listener 前再确认一次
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

    /** AsrFailure → 车机错误分类（§7.5）。不靠文案猜。 */
    private static int failureKind(AsrFailure f) {
        if (f == null) {
            VoiceProbe.log("ASR", "failureKind: null -> SERVICE");
            return VoiceState.ERR_SERVICE;
        }
        int kind = com.janeluo.launcher.ui.voice.VoiceErrorKind.of(f);
        VoiceProbe.log("ASR", "failureKind " + f.kind() + " -> " + kind);
        return kind;
    }

    /** 旧字符串错误仅作兼容兜底；新路径走结构化 onFailure。 */
    private static int recorderErrorKind(String message) {
        return VoiceState.ERR_SERVICE;
    }

    private static String recorderMessage(
            com.janeluo.launcher.voice.audio.RecorderFailure failure) {
        if (failure == null) return "录音失败";
        switch (failure) {
            case NO_PERMISSION:
                return "需要麦克风权限，请在设置里授权后再试";
            case MIC_UNAVAILABLE:
                return "麦克风不可用";
            case START_FAILED:
                return "无法开始录音";
            default:
                return "录音失败";
        }
    }

    /** 错误态 5s 无人处理则收起；任何用户动作会先作废倒计时。 */
    private final Runnable errorHide = () -> {
        if (stage != VoiceState.ERROR) return;
        if (!errorDwell.shouldDismiss(SystemClock.elapsedRealtime())) return;
        errorDwell.cancel();
        // 界面收起时音频不能继续：错误提示可能还在播
        tts.stop();
        tts.setListener(ttsListener);
        state.speakSentence = "";
        state.speakCharIndex = -1;
        state.capsuleHold = false;
        setStage(VoiceState.IDLE);
        setVisible(false);
    };

    private void dismissErrorLater() {
        main.removeCallbacks(errorHide);
        // 设计基线 §7.5：错误块停留 5s，给驾驶员读完 + 点恢复动作
        errorDwell.start(SystemClock.elapsedRealtime());
        main.postDelayed(errorHide, ErrorDwell.DURATION_MS);
    }

    /** 任意用户动作（唤醒/关闭/新指令/重试）都立即打断错误态倒计时。 */
    private void interruptErrorDwell() {
        errorDwell.cancel();
        main.removeCallbacks(errorHide);
    }

    /** 错误态「再说一次」：留在同一会话里重新聆听。 */
    public void retryListening() {
        if (cfg == null) return;
        VoiceProbe.log("会话", "错误态重试聆听");
        interruptErrorDwell();
        main.removeCallbacks(hideRunnable);
        main.removeCallbacks(capsuleHoldEnd);
        cancelStreaming();
        invalidateLlm();
        tts.stop();
        tts.setListener(ttsListener);
        state.capsuleHold = false;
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
        state.capsuleHold = false;
        main.removeCallbacks(followUpTick);
        main.removeCallbacks(capsuleHoldEnd);
        cancelStreaming();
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

# H6 桌面 AI 语音助手（h6-voice-assistant）完整目标规格

capability: `h6-voice-assistant` — 在已归档能力 `h6-launcher-apk` 之上新增随车 AI 语音助手：接管原车语音唤醒入口，完成「唤醒 → 听懂 → 思考 → 执行 → 播报」闭环。技能执行复用原车同一套 SDS 语义通道（`com.iflytek.platformservice.PlatformService`）与项目已验证的车控/导航/媒体/应用通道。交付形态为 `com.janeluo.launcher` 内模块，不新建 APK。

## 1. 交付形态与边界

Scenario: 语音助手以 `com.janeluo.launcher` 内的 `voice`（逻辑）、`voice/sds`（语义通道）、`ui/voice`（界面）三个包实现，复用现有 `LauncherService`、`HomeActivity.dragLayer`、`EventCenter`、`DataHub` 与各数据桥；不新增 Gradle module、不新增 APK、不改变 `applicationId`/`minSdk`/`targetSdk`/platform 签名方式。验收：A1

Scenario: 新增权限仅 `RECORD_AUDIO`（运行时）与必要的接收器声明；未授权时语音入口显示"需要麦克风权限"提示并提供跳转，不崩溃、不影响桌面其他功能。验收：A1

## 2. 唤醒

Scenario: 屏幕入口——点击 Dock 语音按钮调用 `WakeManager.wake(SOURCE_SCREEN)`；空闲时 300ms 内落下顶部聆听胶囊并弹出居中对话卡、进入聆听，聆听中则结束本次会话，播报中则打断播报并开始新的聆听。验收：A2

Scenario: 广播入口——`DockReceiver` 处理 `com.gwm.voice.action.DOCK_CLICK` 并唤起（来源 SOURCE_DOCK_CLICK）；同时解析 `com.android.systemui.intent.action.DOCK_CLICK` 的 `icon_type` extra 并按配置决定是否唤起；500ms 去重窗口内重复事件只产生一次会话。验收：A3

Scenario: 方向盘硬键——`HardKeyProbe` 同时挂载六条通道：①DOCK_CLICK 广播；②`HomeActivity.dispatchKeyEvent`/MediaButtonReceiver 捕获 `KEYCODE_VOICE_ASSIST`、`KEYCODE_HEADSETHOOK`、`KEYCODE_MEDIA_PLAY_PAUSE`；③adapter 事件 `sys.other.keyevent_notify` 订阅；④`com.gwm.app.hardkey.IHardKeyService` 绑定探测；⑤`com.iflytek.autofly.WAKEUP_PROPERTY` 广播接收；⑥`com.iflytek.auto.speechclient.sdk.ivw.MvwAdapterService` 绑定与 `onMVWWakeup` 回调。任一通道命中即唤起，并记录来源、原始码值、时间戳；单通道异常（绑定失败/权限拒绝/接口不匹配）只记录不影响其他通道；六通道可在设置中单独启停。验收：A4

Scenario: 语音唤醒——`StockWakeBridge` 复用原车讯飞 IVW 引擎：注册 `WAKEUP_PROPERTY` 隐式广播接收器，并尝试 bind `MvwAdapterService` 注册 `ICustomMvwAidlListener`；任一来源收到唤醒即 `wake(SOURCE_STOCK_WAKE)` 并记录唤醒词与来源通道。通道均不可用时记录原始的广播过滤结果与绑定异常，不影响按键唤醒。本变更验收注入真实 action 广播后的唤起、来源/唤醒词记录与失败时的探测日志；实车侧 MVW 连接与说出唤醒词触发原车 IVW 的最终确认列为交付后联调项（后续变更）。验收：A13

Scenario: 唤醒词设置——`WakeWordSettings` 以 `Settings.System` 为唯一权威存储：读取 `def_vr_custom_wake_up_word`（String）与 `def_vr_hello_wakeup_enable`（Int），设置页展示当前值与预设列表（你好，哈弗 / 大狗大狗 / 坦克坦克 / 腾讯唤醒词），支持切换预设或输入自定义词；保存写回同名键，使原车 `com.gwmv3.setting.voiceassistant` 设置页显示同一值。写入失败（无 WRITE_SETTINGS、被策略拒绝）时提示且不改动原值。验收：A12

Scenario: 方向盘硬键路径与诊断——`HardKeyProbe` 六通道探测与 `CarInputKeyChannel`/`dispatchKeyEvent`/`SuppressHelper` 路径完整；模拟器以注入按键事件与调试广播验证「事件 → 唤起胶囊与对话卡 → 进入聆听」同一路径，`VoiceProbe` 明确输出实际通道判读与原始码值；设置中「抑制原车语音」默认关闭，开启后语音助手独占唤醒，关闭后原车语音恢复。实车物理按键确认列为交付后联调项（后续变更）。验收：A11

## 3. 会话状态机

Scenario: 状态机固定六态 IDLE → WAKING → LISTENING → THINKING → SPEAKING → IDLE，任一环节可被新唤醒或取消事件打断回到 LISTENING/IDLE；同一时刻只存在一个会话与一路录音，状态变更同步到浮层动画与 Dock 反馈。验收：A2

Scenario: 超时与端点——开始录音后 6s 无人声自动结束并提示"没听清"；检测到人声后以 800ms 静音为端点结束录音，单次录音上限 15s；THINKING 阶段 LLM 首字超过 8s 或总时长超过 30s 则中止并播报超时。验收：A5

Scenario: 多轮上下文——保存最近 3 轮（用户文本/助手文本）作为 LLM 上下文；新一轮唤醒不清空历史，面板退出后历史保留但不跨会话参与。验收：A5

Scenario: 连续对话中的状态流转——SPEAKING 结束后不直接回 IDLE，而在连续对话开启时进入 10s 追加聆听窗口（仍为 LISTENING 态，`VoiceState.followUp` 标记与剩余秒数）；窗口内说话走 LISTENING → THINKING 的同一会话路径并保留上下文，静默或超时则回 IDLE 并收起；单会话追加不超过 3 次、总时长不超过 90s；连续对话关闭时按原有 4s 自动收起。验收：A16

## 4. 识别（ASR）

Scenario: `CloudAsrEngine` 使用 `AudioRecord` 采集 16kHz/16bit/单声道 PCM，能量 VAD 判定人声起点与端点，结束后以 multipart 上传至 `{asrBaseUrl}/audio/transcriptions`（OpenAI 兼容，字段 `file`/`model`/`language=zh`），解析 `text` 字段；连接超时 5s、读超时 20s，失败重试 1 次。验收：A5

Scenario: 录音前先申请原车 record focus（对照 `AudioRecognition` 的 `RECORDFOCUS_GAIN/LOSS` 语义）；获取失败时仍尝试录音，但记录争抢风险；会话结束必须释放焦点。验收：A5

Scenario: `MockAsrEngine` 供演示/自检模式使用，按调试广播或设置中的预设文本返回识别结果，不访问网络与麦克风；演示模式下浮层与状态标识明确标注"演示"。验收：A5

Scenario: 识别结果为空或仅空白时播报"没听清，请再说一遍"并自动重试一次；连续两次为空则结束会话。验收：A5

## 5. 理解（LLM）

Scenario: `LlmClient` 以 SSE 流式调用 `{llmBaseUrl}/chat/completions`，携带 system prompt、最近 3 轮上下文、实时上下文（时间、车速、续航、胎压摘要、媒体状态）与技能函数定义；解析 `delta.content` 与 `tool_calls`，工具调用执行后以 `tool` 消息回填并请求第二轮自然语言回复。验收：A5

Scenario: system prompt 约束：中文、口语化、回答不超过 40 字、面向播报、不确定时反问、涉及车窗/后备箱等操作先确认、不得编造车况数据（只允许引用工具返回）；需要车控/导航/点歌时优先调用对应工具，不要自行编造语义 JSON。验收：A6

Scenario: `IntentFastPath` 在调用 LLM 前匹配高频确定性指令（空调开关与温度、风量、播放控制、音量、回家/去公司、胎压、续航、打开应用、回桌面/切页、打开设置/空调/控制中心）；命中即本地执行并生成固定播报话术，不访问网络；未命中才走 LLM。验收：A8

## 6. SDS 语义通道（复用原车执行层）

Scenario: `PlatformClient` 绑定 `com.aptiv.sdsservice` 的 `com.iflytek.platformservice.PlatformService`（action `com.iflytek.platformservice.PlatformService`，exported、无权限），注册 `PlatformCallback`，并在执行前申请/释放音频与 UI 焦点；服务不存在（如模拟器）时标记不可用并让技能走本地兜底。验收：A6

Scenario: 语义请求体按 `PlatformAidlService` javadoc 与 `localSematic.cfg` 契约构造，至少支持：`focus=app`（`operation=launch`+`name`）、`focus=cmd`（`category`+`name` 的曲目控制）、`focus=music`（`song`/`artist`/`album`/`category`/`source`）、`focus=mapU`（`slots.endLoc.ori_loc`、`slots.startLoc`、`slots.keyword`、`slots.distanceDescr`）、`focus=carControl`（`slots.name`+`operation`）、`focus=airControl`（`slots.device`+`temperature`）；`SemanticCatalog` 保存默认映射并允许设置页运行时覆盖。验收：A6

Scenario: 调用 `onNLPResult(json)` 后解析返回 `{"status":"success"}` / `{"status":"fail","message":"..."}`；fail 时把 message 作为播报文案并尝试本地兜底通道，禁止静默失败。验收：A6

Scenario: 点歌优先走 `onSearchPlayList({"focus":"music","song"/"artist"/"album":...})` 获取列表（结果经 `PlatformCallback.onSearchPlayListResult` 回调），确认命中后触发播放；SDS 不可用或列表为空时，降级为 `MediaBrowser` 连接 `com.gwmv3.media.usb.service.UsbMediaBrowserService` 等媒体浏览服务执行搜索并 `playFromMediaId`，再降级为打开媒体应用。验收：A6

## 7. 技能

Scenario: 车控技能通过既有本地通道执行：空调开关=功能 7、温度=0.5 步进 16–32 且双区、风量=1–7、风向=0..3、座椅通风/加热=64–67、车窗=`car.basic.window_status`、氛围灯=现有开关与颜色键；执行前校验取值范围，写入后读回确认并以播报反馈实际值；SDS `carControl`/`airControl` 作为本地通道不可用时的兜底。验收：A6

Scenario: 导航技能——任意目的地把 LLM 抽取的目的地写入 `mapU` 语义的 `slots.endLoc.ori_loc` 并附带 `startLoc=CURRENT_ORI_LOC`；回家/去公司除 `mapU` 外还可走已验证的高德 JSON `destType=0/1`；SDS 与高德均不可用时降级为打开高德并播报"已打开高德，请确认目的地"。验收：A6

Scenario: 媒体技能——播放/暂停/上一首/下一首/音量加减/静音走 `MediaSessionClient` 与 `AptivFunctionClient` 音量组；无可控会话时播报"当前没有可控制的媒体"并可打开媒体应用。验收：A6

Scenario: 应用与页面技能——按应用名模糊匹配 `AppRepo` 后启动，或经 SDS `focus=app` 执行；支持"回桌面/第 N 页/打开设置/打开空调/打开控制中心"；匹配不唯一时播报候选名并结束；未安装时播报并提示可用名称。验收：A6

Scenario: 车况技能——胎压（四轮值+单位）、续航/油量/电量、油耗、车速只读取现有桥接数据；无有效数据时明确播报"暂无数据"，不得编造。验收：A6

Scenario: 闲聊技能——天气、时间、百科、闲聊由 LLM 生成；天气优先使用 `V3WeatherClient` 的真实数据注入上下文，避免模型编造。验收：A6

## 8. 播报（TTS）

Scenario: `TtsEngine` 按 `。！？；\n` 切句并排队播报，首句在 LLM 首个分句完成时立即开始；支持 `stop()` 立即打断且不残留队列；播报使用 `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` 类音频属性并申请瞬时焦点，播报期间媒体 duck，结束后恢复。验收：A7

Scenario: 引擎选择顺序——`IflytekTtsEngine`（`com.iflytek.auto.speechclient.sdk.tts.TtsAdapterService`）优先，连接或调用失败时切 `GwmTtsEngine`（`com.gwm.gdc.tts.action`），再失败切 `SystemTtsEngine`；三者均不可用时降级为纯文字气泡且不阻塞会话。验收：A7

## 9. 聆听胶囊与对话卡 UI

Scenario: 形态与栅格——`VoiceOverlay` 挂在 `HomeActivity.dragLayer` 最上层，承载「顶部聆听胶囊 + 居中对话卡 + 透明外部点击层」；胶囊 44 高、圆角 22、水平居中（y=10，会话期覆盖状态轨中段），内含 `VoiceWaveView` 的 5 根动态条与 18px 文案；对话卡 640×440 设计 px、水平居中、y=96、圆角 28，左上角 48px 圆形关闭钮，卡内为会话流（用户气泡 22px 靠右 + 助手长文 24px 靠左带 2px 光标，最多 3 轮自动滚动）、卡底中央「AI 生成中」胶囊（116×34，带转圈）、左下复制/点赞/点踩反馈、右下 12px「内容由AI生成」；无全屏遮罩与暗化，桌面与 Dock 完全可见；正文对比度 ≥ 7:1。验收：A14

Scenario: 动效与状态语言——胶囊进入 220ms（y -16→0 + 淡入）、对话卡进入 240ms（scale .96→1 + 淡入）、退出 160ms；动态条四态为聆听随实时振幅、理解时单根扫光、播报合成包络、待机缓慢呼吸；胶囊文案固定为「你可以继续说话… / 正在理解… / 正在播报… / Ns 后退出」；待机与错误态停止逐帧重绘。验收：A14

Scenario: 对话流与反馈——用户消息以右对齐气泡呈现；助手回答为左对齐长文本，流式追加并在尾部显示 2px 光标，生成期间卡底中央显示「AI 生成中」、结束后隐藏；反馈行的复制按钮把最后一条回答写入剪贴板并显示「已复制」提示，点赞/点踩可切换选中态并写入诊断；空态（无任何轮次）显示问候语与最多 4 枚建议词，首轮对话后建议词隐藏。验收：A15

Scenario: 建议词与错误恢复——`SuggestionProvider` 生成空态建议词（打开空调 / 导航回家 / 来首轻音乐 / 我有点热）；点击建议词调用 `VoiceAssistant.submitText()` 直接执行，不需要麦克风；断网或识别失败时卡内显示可读原因与「再说一次」按钮，点击后重新进入聆听；错误态不关闭对话卡。验收：A15

Scenario: 连续对话——播报结束后进入 10s 追加聆听（胶囊显示「你可以继续说话…」+ 动态条，最后 3s 显示「Ns 后退出」），期间说话进入同一会话并保留上下文；静默 10s 胶囊与对话卡一起收起，不追加播报；单会话最多 3 次追加、总时长 ≤90s；设置关闭后恢复 4s 自动收起；播报中再次唤醒、按语音键或点建议词立即打断并开始新聆听。验收：A16

Scenario: 胶囊与对话卡不改变桌面其他组件状态，不与导航/媒体/空调面板争抢焦点；退出后桌面回到唤醒前的页面与滚动位置。验收：A2

## 10. 设置与持久化

Scenario: `SettingsMenu` 增加「语音助手」入口，打开 `VoiceSettingsPanel`：总开关、屏幕入口开关、六条唤醒通道开关、抑制原车语音开关（默认关，附回滚说明）、唤醒词设置（预设/自定义，写 `Settings.System`）、ASR/LLM 的 baseUrl/key/model、播报开关与语速、连续对话开关（默认开）、建议词开关（默认开）、演示/自检模式、SDS 语义映射校正、诊断入口。验收：A9

Scenario: 配置持久化在 `h6_voice_settings`，修改后立即生效、重启保留；key 以密文或明文存储但界面只显示 `sk-****abcd` 形式，日志中不得出现完整 key；清空配置可恢复到内置默认值。验收：A9

## 11. 降级与健壮性

Scenario: 无网络或 DNS 失败时，`IntentFastPath` 覆盖的指令仍可执行；其他请求播报"网络不可用，先试试开空调、切歌这类操作"，并在恢复网络后无需重启即可重试成功。验收：A8

Scenario: SDS 服务不可用、返回 fail、绑定超时或进程死亡时，技能按「本地直连 → 打开应用/降级提示」顺序兜底，诊断日志标明降级原因，不出现无声失败。验收：A8

Scenario: 录音被占用、权限缺失、TTS 崩溃、LLM 返回非法 JSON、SSE 中断等异常均被捕获，会话回到 IDLE 且浮层给出可读原因；任何异常不得导致桌面进程崩溃或 ANR。验收：A8

Scenario: 语音助手所有工作在线程池或前台服务中执行；主线程只做 UI 更新；连续快速唤醒/取消 20 次不出现 ANR、内存泄漏或残留录音。验收：A8

## 12. 诊断与探针

Scenario: `HardKeyProbe` 维护 200 条环形日志，字段包含时间、来源通道、原始码值/extras、状态机阶段、耗时；`VoiceSettingsPanel` 的「诊断」页可查看与复制；`ProbeServer` 新增 `/voice.txt` 返回同一文本。验收：A10

Scenario: SDS 请求与返回以 `VoiceSds` 标签记录（含请求 JSON、返回 status/message、耗时），点歌的列表命中数与播放目标也一并记录；建议词点击（文本与来源 chip）、连续对话的追加次数与收尾原因写入 `VoiceProbe`；日志与演示模式输出带 `demo=true/false` 标识；日志不写入完整 key。验收：A10

## 13. 构建、安装与回归

Scenario: 保持 `app/build.gradle` 现有 platform 签名流程（`apksigner` + `platform.pk8/x509.pem`）与 `sharedUserId=android.uid.system`；`assembleDebug` 一次构建成功，`apksigner verify` 通过，安装后桌面可正常作为 HOME 启动。验收：A1

Scenario: 回归——现有 Dock、主页网格与组件、空调面板、控制中心、导航卡与 TBT、媒体卡、越野/胎压组件、设置菜单均保持原有行为；新增语音模块不得改变既有事件码、数据键与浮层层级顺序。验收：A1

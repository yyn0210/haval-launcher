# 目标

在 H6 桌面（`com.janeluo.launcher`）内新增一个随车常驻的 **AI 语音助手**，交互与能力对齐鸿蒙座舱 / 理想同学：一声唤醒即进入对话，说完就执行，回答时同步播报。核心闭环为「唤醒 → 听懂 → 思考 → 执行 → 播报」，并**接管原车语音助手的唤醒入口**（方向盘语音键、屏幕/Dock 入口），使原车语音不再抢占桌面。

原车语音的导航、点歌、车控并非自研：`SpeechHMI.apk`（讯飞）只做交互，真正的执行层在 `com.aptiv.sdsservice`（SDS），并通过一个 **exported 且无权限校验** 的 `com.iflytek.platformservice.PlatformService` 接收语义 JSON 执行。本 change 复用这条通道，使助手具备与原生语音同等的导航与点歌能力。

语音唤醒同样复用原车能力：`SpeechHMI` 内置讯飞 IVW 唤醒引擎（`libw_ivw.so`），唤醒词存在 `Settings.System`（`def_vr_custom_wake_up_word` 自定义词、`def_vr_hello_wakeup_enable` 预设开关等），设置页在 `GwmSetting` 的 `com.gwmv3.setting.voiceassistant`。本 change 不自研 KWS，只接管唤醒事件与唤醒词设置。

**UI 二期（本次重做）**：首轮交付的「中央语音球 + 全屏遮罩」只完成了功能闭环，视觉与信息架构达不到鸿蒙座舱 / 理想同学的完成度。

参考用户提供的**新一代鸿蒙座舱实拍（较此前资料更新）**，小艺的语音界面已经演化为三件套：① 屏幕顶部居中的**聆听胶囊**（左侧 5 根彩色动态条 + 文案「你可以继续说话…/你可以随时说」），在整个会话期间常驻，是"还在听"的全局信号；② 屏幕中央偏上的**浮层对话卡**（约 640×440、圆角 28），没有头像、没有底板压暗，桌面/地图/卡片保持完全可见；③ 卡内是**纯对话流**——用户消息右对齐气泡、助手回答左对齐长文本（流式追加），左下角是复制/点赞/点踩反馈，右下角是「内容由AI生成」，生成中在卡底中央出现「AI 生成中」胶囊，左上角是独立圆形关闭钮。此外，一次唤醒后可连续对话、不怕插嘴、可见即可说、唤醒响应 <0.5s。

二期据此把对话界面重做为「**聆听胶囊 + 对话卡**」：不遮全屏、不盖 Dock、不出现头像球；对话以气泡/长文/反馈行为主体，建议词只出现在空态作为引导，并加入**限定连续对话**（10s 追加聆听，最多 3 次）。目标是让「唤醒 → 说 → 看到听懂了 → 看到执行了 → 继续说」这条主链路达到第一梯队完成度，同时不打断桌面上的导航与组件。

# 范围

- 单 change、单 APK：作为桌面模块实现，不新建独立语音 App。
- 后端为「云 ASR + 云 LLM + 本地 TTS」：ASR/LLM 统一走 OpenAI 兼容端点（一个 baseUrl + key 可同时供识别与对话），播报优先原车 TTS、系统 TTS 兜底。
- 技能执行双通道：
  1. **SDS 语义通道**（首选）：bind `PlatformService`，用 `onNLPResult(semanticJson)` 执行导航/点歌/车控等，语义 JSON 结构与 `focus`/`slots` 契约为实测契约；
  2. **本地直连通道**（兜底/低延迟）：空调/座椅/车窗/氛围灯走现有 Aptiv Function 通道，播放控制走 MediaSession，回家/去公司走高德 JSON 协议，应用启动走 AppRepo。
- 唤醒入口：屏幕 Dock 语音入口、`com.gwm.voice.action.DOCK_CLICK` 广播、方向盘硬键多通道探测（IHardKeyService / KeyEvent / adapter 事件 / DOCK_CLICK），以及**原车唤醒引擎事件**（广播 `com.iflytek.autofly.WAKEUP_PROPERTY` 与 `MvwAdapterService.onMVWWakeup` 两条候选通道）；语音唤醒词在语音设置页直接读写 `Settings.System` 的 `def_vr_*` 键，与原车语音设置保持一致，不自研 KWS。
- 无 key / 无网时提供降级：本地意图快表执行高频确定性指令，LLM 与闲聊提示不可用；内置演示/自检模式（mock 识别与 mock LLM），保证无外部账号也能把链路跑通并验收。

## 目录结构

### 新建

- `app/src/main/java/com/janeluo/launcher/voice/` — 语音助手核心（与 UI 解耦，全部后台线程执行）
  - `VoiceAssistant.java` — 会话状态机（idle/waking/listening/thinking/speaking/error）、超时、打断、单实例
  - `VoiceConfig.java` — 后端与行为配置（SharedPreferences `h6_voice_settings`，key 脱敏读写）
  - `wake/WakeManager.java` — 唤醒通道聚合、去重（500ms）、来源记录与分发
  - `wake/HardKeyProbe.java` — 唤醒通道探测：广播 extras、KeyEvent、adapter 事件、IHardKeyService 绑定、WAKEUP_PROPERTY 广播、MVW 唤醒适配器，环形日志 200 条
  - `wake/HardKeyChannel.java` — 通道开关与优先级（实车确认后可单独启停）
  - `wake/StockWakeBridge.java` — 订阅原车唤醒事件：注册 `com.iflytek.autofly.WAKEUP_PROPERTY` 接收器 + 尝试 bind `MvwAdapterService` 并注册 `ICustomMvwAidlListener`（`onMVWWakeup`），任一来源命中即 `wake(SOURCE_STOCK_WAKE)`
  - `wake/WakeWordSettings.java` — 读写 `Settings.System` 的 `def_vr_custom_wake_up_word`/`def_vr_hello_wakeup_enable`/`def_vr_one_shot_enable`/`def_vr_keep_awake_duration` 等唤醒词设置，提供预设列表（你好哈弗/大狗大狗/坦克坦克/腾讯唤醒词）与自定义词
  - `asr/AsrEngine.java` — 识别引擎接口（start/stop/cancel + 回调）
  - `asr/CloudAsrEngine.java` — OpenAI 兼容 `/v1/audio/transcriptions`（multipart WAV）
  - `asr/MockAsrEngine.java` — 演示/自检模式（预设文本回放）
  - `asr/VoiceRecorder.java` — AudioRecord 16k/16bit/单声道、能量 VAD、800ms 端点、最长 15s，含原车 record focus 请求
  - `llm/LlmClient.java` — OpenAI 兼容 `/chat/completions`，SSE 流式，解析 content 与 tool_calls
  - `llm/LlmConfig.java` — baseUrl/key/model/temperature/timeout
  - `llm/ContextBuilder.java` — system prompt + 实时上下文（时间/车况/媒体/位置）+ 最近 3 轮
  - `intent/IntentFastPath.java` — 本地意图快表（无网/低延迟兜底，正则+关键词）
  - `skill/Skill.java`、`skill/SkillRegistry.java` — 技能描述（JSON Schema）、参数校验、确认策略、结果回填
  - `skill/CarControlSkills.java` — 空调/座椅/车窗/氛围灯（本地 Aptiv 通道优先，SDS 兜底）
  - `skill/NavigationSkills.java` — 任意目的地、回家/去公司（SDS `mapU` 语义优先，高德 JSON/打开高德兜底）
  - `skill/MediaSkills.java` — 播放/暂停/上一首/下一首/音量/静音（MediaSession）、点歌（SDS `musicX` / `onSearchPlayList` + MediaBrowser `playFromMediaId`）
  - `skill/AppSkills.java` — 打开应用（模糊名）、回桌面/第 N 页、打开设置/空调/控制中心
  - `skill/VehicleInfoSkills.java` — 胎压、续航/油量/电量、油耗、车速
  - `skill/ChatSkills.java` — 天气、时间、百科与闲聊（LLM）
  - `sds/PlatformClient.java` — bind `PlatformService`，AIDL 调用 `onNLPResult`/`onDoAction`/`onSearchPlayList`/focus 申请，含断连重连
  - `sds/SemanticCatalog.java` — `focus`/`service`/`slots` 枚举、校验与可运行时覆盖的映射表（实车校正用）
  - `sds/SemanticBuilder.java` — LLM/快表输出 → 语义 JSON（含默认 slots 补全）
  - `tts/TtsEngine.java` — 播报接口：句级切分、队列、打断
  - `tts/IflytekTtsEngine.java` — 原车/讯飞 TTS（`TtsAdapterService` AIDL，移植现有 smali 客户端）
  - `tts/GwmTtsEngine.java` — `com.gwm.gdc.tts.action` 通道（备用）
  - `tts/SystemTtsEngine.java` — `android.speech.tts.TextToSpeech` 兜底
  - `audio/AudioFocusHelper.java` — 录音/TTS 焦点、媒体 duck、异常恢复
- `app/src/main/java/com/janeluo/launcher/ui/voice/` — 语音对话 UI（二期重做）
  - `VoiceOverlay.java` — 重写为「聆听胶囊 + 对话卡」编排层：外部点击关闭、生命周期、事件订阅、状态映射、动效调度
  - `VoiceCapsuleView.java` — 顶部居中聆听胶囊：5 根动态条 + 状态文案，会话期常驻
  - `VoiceDialogCard.java` — 对话卡容器：圆形关闭钮、会话流、生成中胶囊、反馈行与「内容由AI生成」
  - `VoiceChatView.java` — 会话流：用户气泡（右）+ 助手流式长文（左、尾部光标、自动滚动、最多 3 轮）
  - `VoiceWaveView.java` — 胶囊里的 5 根动态条（聆听随振幅、理解扫光、播报包络、待机呼吸）
  - `VoiceIconButton.java` — 卡内矢量小图标：关闭/复制/点赞/点踩/生成中转圈（Canvas 自绘，避免 emoji 依赖）
  - `VoiceChips.java` — 空态建议词胶囊组：上限 4 枚、点击即执行
  - `SuggestionProvider.java` — 建议词策略：首轮固定组 + 按上一轮工具/场景替换
  - `VoiceSettingsPanel.java` — 语音设置页（新增「连续对话」「建议词」开关）
- `app/src/main/java/com/janeluo/launcher/data/VoiceState.java` — 运行态与配置的读取/广播（复用 EventCenter）
- `app/src/main/res/drawable/` — 语音球、波形、麦克风、状态图标等自绘资源

### 修改

- `app/src/main/java/com/janeluo/launcher/voice/VoiceAssistant.java` — 新增 `submitText()`（建议词直接执行）、`stopGenerating()`（停止生成）、限定连续对话（10s 追加聆听/静默收起/次数与时长上限）、最近 3 轮会话快照的广播、与新 UI 的打断配合
- `app/src/main/java/com/janeluo/launcher/voice/VoiceConfig.java` — 新增「连续对话」「建议词」两个开关的持久化
- `app/src/main/java/com/janeluo/launcher/data/VoiceState.java` — 新增 `turns`（最近 3 轮问答快照）、`followUp`（追加聆听标记）与 `followUpMs`（剩余毫秒）字段
- `app/src/main/AndroidManifest.xml` — `RECORD_AUDIO`、语音前台服务与广播接收器、媒体按键接收器（按通道探测结论启用）
- `app/src/main/java/com/janeluo/launcher/ui/DockReceiver.java` — 处理 `com.gwm.voice.action.DOCK_CLICK` 与 `DOCK_CLICK` 的 `icon_type`（现状：注册了但 switch 无 case）
- `app/src/main/java/com/janeluo/launcher/ui/Dock.java` — 语音入口按钮、聆听/播报状态反馈
- `app/src/main/java/com/janeluo/launcher/ui/HomeActivity.java` — 挂载语音对话面板、`dispatchKeyEvent` 分发唤醒键、生命周期联动
- `app/src/main/java/com/janeluo/launcher/service/LauncherService.java` — 承载唤醒监听与录音前台服务
- `app/src/main/java/com/janeluo/launcher/ui/SettingsMenu.java` — 新增「语音助手」设置入口
- `app/src/main/java/com/janeluo/launcher/probe/ProbeServer.java` 与 `ui/probe/ProbePanel.java` — 新增 `/voice.txt` 诊断导出与语音链路探测卡片
- `app/build.gradle` — 如确认需要，增加 AIDL 源集配置；不新增三方运行时依赖

### 删除

- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceOrbView.java` — 新版权设计取消头像球，改为顶部胶囊 + 纯对话卡，移除该自绘视图。

### 明确不建

- 独立语音助手 APK / 新 Gradle module — 作为桌面模块复用现有权限、服务与浮层体系，避免双进程和权限重复申请。
- 自研 KWS 唤醒词引擎（native 库 + 模型）— 原车讯飞 IVW 引擎已具备该能力，v1 复用原车唤醒事件与唤醒词设置，不重复造引擎。
- 流式逐字识别 — v1 为整句识别（说完即出文字），不承诺 partial 上屏。
- 自研 ASR 声学模型或本地大模型 — 车机算力与工程成本不允许。
- 新造车控协议 — 车控复用 Aptiv Function/Property 通道与 SDS 语义通道。
- 重新实现 SDS 内部技能（腾讯 TAES 路线规划、媒体库搜索）— 直接把语义 JSON 交给 `PlatformService` 执行，不重复造轮子。

# 非目标

- 不做多音区/副驾屏独立会话（一期单会话）。
- 不做离线全链路：离线仅保证唤醒与本地意图快表内的指令可用，不承诺离线闲聊。
- 不改造原车语音 App 本体；默认只共存，抑制原车语音需用户在设置中显式开启。
- 不做声纹识别；不做跨会话常驻免唤醒（连续对话只发生在单次会话内，最多 3 次追加、总时长 ≤ 90s，静默或超时即结束）。
- 不逆向 `SpeechHMI` 的私有 IVW 引擎，也不替换 `AptivSds`。

# 验收示例

- A1（构建与安装）：`assembleDebug` 一次构建成功，产出 `com.janeluo.launcher` platform 签名 APK（minSdk=targetSdk=28），`apksigner verify` 通过；安装后桌面正常启动进入 HOME，`adb logcat` 无本进程 FATAL；新增权限 `RECORD_AUDIO` 可运行时申请或被 `adb shell pm grant` 授予，未授权时语音入口给出明确提示且不崩溃。
- A2（屏幕入口唤醒）：点击 Dock 语音入口，顶部聆听胶囊在 300ms 内落下（y -16→0 + 淡入）并显示动态条与"你可以继续说话…"，同时居中对话卡以缩放淡入出现；桌面与 Dock 保持完全可见；点击卡外空白区/BACK 立即退出；连续点击不会叠加多个卡或并发录音；退出后桌面回到唤醒前的页面与滚动位置。
- A3（广播唤醒与去重）：`adb shell am broadcast -a com.gwm.voice.action.DOCK_CLICK` 可唤起同一个对话面板并记录来源为 DOCK_CLICK；500ms 内重复发送只产生一次会话；`com.android.systemui.intent.action.DOCK_CLICK` 携带 `icon_type` 时按配置决定是否唤起，且 `icon_type` 写入诊断日志。
- A4（唤醒通道探测）：`HardKeyProbe` 对六条通道（DOCK_CLICK 广播、KeyEvent、adapter 事件、IHardKeyService、`com.iflytek.autofly.WAKEUP_PROPERTY` 广播、MVW 唤醒适配器）分别记录结构化日志并可在设置中单独启停；通过调试广播逐条模拟通道事件，均能唤起语音助手且日志写入来源、原始码值/extras、时间戳；任何单通道连接失败或接口不匹配时只记录不崩溃，且不影响其余通道；探测结果可导出。
- A5（端到端链路）：在演示/自检模式（本地 mock 识别 + mock LLM 端点）下，触发一次会话可完整跑通「唤醒 → 录音与端点检测 → 识别文本 → LLM 工具调用 → 技能执行 → 播报」，诊断日志记录各阶段耗时；切换为真实 OpenAI 兼容端点并填入可用 key 后，同一链路以真实识别与真实模型完成一次问答。
- A6（技能覆盖，八例）：一次会话内分别验证——空调（"我有点热"→主驾温度降 2 度并回显）、车控（"打开天窗"→经 SDS `carControl` 语义或本地通道执行）、导航回家（"回家"→SDS `mapU` 或高德 JSON 发起导航）、任意目的地（"导航去天安门"→SDS `mapU` 语义送达并被平台受理，失败时降级打开高德并语音说明）、点歌（"来一首刘若英的歌"→SDS `musicX`/`onSearchPlayList` 命中并开始播放）、播放控制（"下一首"→MediaSession 切歌）、车况（"胎压多少"→播报四轮胎压）、闲聊（"今天天气怎么样"→返回天气并播报）；每次执行都有气泡文字与语音确认，失败时播报真实原因且不静默。
- A7（播报与打断）：回答按句播报（首句在首个分句生成后即开始），播报中再次唤醒或按语音键可立即停止播报并进入新的聆听；TTS 不可用（原车与系统引擎均失败）时降级为纯文字气泡并提示。
- A8（无网降级）：断开网络后，"打开空调/下一首/回家/胎压多少/打开设置"仍由本地意图快表执行成功；闲聊类请求播报"网络不可用"，不崩溃、不卡死；网络恢复后无需重启即可恢复正常链路；SDS 服务不可用（模拟器）时技能自动走本地兜底通道并在诊断中标注。
- A9（设置与持久化）：设置菜单可进入语音助手设置，修改 ASR/LLM 的 baseUrl、key、model、唤醒开关、播报开关、连续对话开关（默认开）与建议词开关（默认开）后立即生效；重启桌面后配置保留；key 在界面上脱敏展示（如 `sk-****abcd`），不以明文回显或写入日志。
- A10（诊断导出）：语音设置「诊断」页可查看最近 200 条唤醒/识别/LLM/SDS/TTS 事件并一键复制；`ProbeServer` 新增 `/voice.txt` 返回同一份诊断文本；演示模式与真实模式的事件可区分标识。
- A11（方向盘语音键·代码路径与诊断就绪）：`HardKeyProbe` 六通道探测与 `CarInputKeyChannel`/`dispatchKeyEvent`/`SuppressHelper` 路径完整；模拟器上以注入按键事件与调试广播验证「事件 → 唤起胶囊与对话卡 → 进入聆听」同一路径，日志可判读实际通道与原始码值；设置页「抑制原车语音」默认关闭、开启后可独占唤醒、关闭后原车语音恢复。实车物理按键的最终确认列为交付后联调项（见「本变更外的交付后联调」）。
- A12（唤醒词设置）：语音设置页正确显示 `Settings.System` 中的当前唤醒词（自定义词与预设开关），可切换预设"你好，哈弗/大狗大狗/坦克坦克"或输入自定义词；保存后写入对应 `def_vr_*` 键，原车「语音助手」设置页再次打开时显示同一个值（双向一致）；桌面重启后保留；无 `WRITE_SETTINGS` 或写入失败时给出明确提示，不改坏原值。
- A13（语音唤醒·接收链路就绪）：`StockWakeBridge` 同时注册 `WAKEUP_PROPERTY` 广播与 `MvwAdapterService`（`ICustomMvwAidlListener`）两条通道；注入真实 action 的唤醒广播（带唤醒词 extra）后胶囊与对话卡唤起，日志记录来源通道与唤醒词；通道不可用或收不到事件时诊断记录原始广播/绑定结果且不影响按键唤醒。实车侧 MVW 连接与说出唤醒词触发原车 IVW 引擎的最终确认列为交付后联调项（见「本变更外的交付后联调」）。
- A14（胶囊与对话卡视觉）：在 1920×720 下，顶部胶囊为 44 高、圆角 22、水平居中（y=10，会话期覆盖状态轨中段），内含 5 根动态条与 18px 文案；对话卡为 640×440、水平居中、y=96、圆角 28 的玻璃卡，左上角 48px 圆形关闭钮，卡底中央为「AI 生成中」胶囊，左下为复制/点赞/点踩，右下为 12px「内容由AI生成」；无全屏遮罩，桌面与 Dock 完全可见；用户气泡 22px 右对齐、助手正文 24px 行高 1.5、对比度 ≥7:1；进入 240ms（scale .96→1 + 淡入）、退出 160ms，动效无掉帧白块与布局跳动；证据为 1920×720 截图四张（聆听/思考/回答/连续对话）+ 一段抓帧录屏。
- A15（对话流与反馈）：注入"导航去天安门"后，卡内按顺序出现：用户气泡（22px，靠右）→ 助手流式长文（24px，靠左，尾部光标，首字 ≤1s 可见），生成期间卡底显示「AI 生成中」、结束后消失；点击复制按钮可把最后一条回答写入剪贴板并出现"已复制"提示，点赞/点踩可切换选中态；空态显示 4 枚建议词，点击"打开空调"无需麦克风即执行并产生新一轮回答与播报；断网时卡内显示可读原因与「再说一次」；会话流最多保留 3 轮并自动滚动到底部。
- A16（连续对话与打断）：回答播报结束后进入 10s 追加聆听，胶囊文案变为"你可以继续说话…"并保持动态条，最后 3s 显示"Ns 后退出"；期间直接说"再低一点"可继续同一会话（上下文生效，温度继续下调）；静默 10s 后胶囊与对话卡一起收起（不追加播报，避免夜间打扰）；单会话最多 3 次追加、总时长 ≤90s；关闭「连续对话」后恢复回答结束 4s 自动收起；播报中再次唤醒、按语音键或点建议词会立即打断并开始新的聆听。

# 本变更外的交付后联调（后续变更）

- A11 的实车方向盘物理按键确认：含 system-uid 正式包安装、按一次语音键后的通道判读与「抑制原车语音」实车开关对比。
- A13 的实车唤醒词确认：在实车上说出当前唤醒词，由原车讯飞 IVW 引擎实际识别并发出事件。
- 两项于 2026-11-19 由用户决定从本变更的验收口径中分离：本变更只验收「代码路径完整 + 接收/分发链路已在模拟器与实车注入事件下验证 + 诊断可判读」；实车联调结果与由此产生的修复由后续变更跟踪。

# Constraints and invariants

- 仅 Android 9（API 28）可用 API；1920×720、密度按实车；零 AndroidX，沿用纯 `android.*` + 传统 View 体系；不新增三方运行时依赖。
- 对话卡的可读性下限：正文 ≥18 设计 px、助手回答 ≥24 设计 px、触控目标 ≥48dp；状态不得只靠颜色区分，必须有文案、图标或动态条；卡内栅格固定（关闭钮/会话流/生成中/反馈行），内容变化只允许文本省略、会话流滚动与动态条重绘，不允许整块布局跳动；对话卡不得遮挡底部 Dock 与车况/空调状态条；胶囊覆盖状态轨中段是会话期的预期行为，退出后恢复。
- 动效预算：胶囊进入 ≤220ms、卡片进入 ≤240ms、退出 ≤160ms，动效只作用于 `translationY`/`scale`/`alpha` 与自绘 Canvas；不使用模糊、位图缩放或逐帧新建 `Shader` 以外的重对象；`postInvalidateOnAnimation` 仅在聆听/播报/思考态运行，待机与错误态停止重绘。
- 保持 `app/build.gradle` 的 platform 签名流程与 `sharedUserId=android.uid.system` 不变；`applicationId`、`minSdk`、`targetSdk` 不变。
- 语音链路不阻塞主线程；录音、网络、TTS 全部在后台线程或前台服务内完成；会话同一时刻只允许一个。
- 行驶中（`DataHub.drivingLocked()`）语音交互本身可用，但不得强迫用户进入文字输入；车窗/后备箱等高影响操作必须先语音二次确认。
- 「抑制原车语音」必须默认关闭、需用户显式开启，并在设置页展示回滚方法；不得在用户未开启时悄悄禁用系统应用。
- SDS 语义契约以 `PlatformAidlService.aidl` + `PlatformClientListener` javadoc + `localSematic.cfg` 样本为准；`focus`/`slots` 的最终取值以实车实测为准，`SemanticCatalog` 必须支持运行时覆盖，避免把推断写死。
- 真实云端 key 由用户在验收阶段提供；未提供时 A1–A4、A7–A11 用演示/自检模式验收，A5/A6 以本地 mock 端点验证协议与链路，并在交付说明中记录真实联调步骤。
- 麦克风授权：`RECORD_AUDIO` 为运行时权限，system uid 不自动授予；未授权时语音入口提示并给出 `adb shell pm grant com.janeluo.launcher android.permission.RECORD_AUDIO` 兜底。
- 录音需先获取原车 record focus（参考 `AudioRecognition` 的 `RECORDFOCUS_GAIN/LOSS` 语义），避免与原车语音/识曲争抢麦克风。
- 唤醒词设置的权威存储是 `Settings.System`（`def_vr_custom_wake_up_word`、`def_vr_hello_wakeup_enable`、`def_vr_one_shot_enable`、`def_vr_keep_awake_duration`）；语音设置页只做读写代理，不另存副本，避免与原车设置页冲突。
- 唤醒事件通道以实车探测为准：`com.iflytek.autofly.WAKEUP_PROPERTY` 可能被显式指定包名，`MvwAdapterService` 的 AIDL 事务号需实车校验；两条都不可用时必须在交付说明中写明原因与后续方案（AccessibilityService 检测原车语音 UI 或自研 KWS），并保证按键唤醒仍可用。

# Decisions

- D1 交付形态：作为 `com.janeluo.launcher` 内模块（`voice` + `ui/voice`），不新建 APK。
- D2 链路组合：云 ASR + 云 LLM + 本地 TTS（用户 Q1:A）。ASR 与 LLM 统一走 OpenAI 兼容协议，默认一个 baseUrl + key；供应商可在设置页替换（推荐预设：硅基流动 SenseVoiceSmall + Qwen/DeepSeek，或任意兼容网关）。
- D3 唤醒：不自研 KWS。语音唤醒复用原车讯飞 IVW 引擎，`StockWakeBridge` 订阅 `com.iflytek.autofly.WAKEUP_PROPERTY` 广播与 `MvwAdapterService.onMVWWakeup` 两条候选通道；唤醒词读写 `Settings.System` 的 `def_vr_*` 键，与原车设置页共用同一份数据（用户 Q2:B 的落地方式，经反编译确认后升级为可用能力）。
- D4 方向盘键：多通道探测 + 兼容，不预设禁用原车语音；实车确认后收敛到可用通道，并提供默认关闭的「抑制原车语音」开关（用户 Q3:A）。
- D5 技能范围：车控 + 导航 + 媒体 + 应用与页面 + 车况问答 + 闲聊全选（用户 Q4:A+B+C+D+E+F）。经反编译确认原车能力后，**导航任意目的地与点歌纳入 v1**：优先走 SDS `PlatformService.onNLPResult` 语义通道，本地通道兜底。
- D6 UI（二期修订）：以「**顶部聆听胶囊 + 居中对话卡**」替代首轮的「中央大球 + 全屏遮罩」，依据用户提供的新版鸿蒙座舱实拍：胶囊在顶部居中常驻（5 根动态条 + "你可以继续说话…"），对话卡 640×440 居中、无头无像、纯对话流（用户气泡 + 助手长文 + 反馈行 + 内容由AI生成 + 生成中胶囊 + 圆形关闭钮）。不做头像/拟人形象，不做服务结果卡（新版界面已取消），不做全屏暗化；挂在 `HomeActivity.dragLayer` 最上层，全屏容器只做「点击外部关闭」。
- D10 视觉语言：不使用高斯模糊（API 28 无 `RenderEffect`），以「半透明玻璃 + 发丝高光 + 柔和外阴影 + 强调色动态条」表达层次；胶囊与卡片全部自绘/渐变实现，单次绘制不超过 5 根动态条 + 2 层渐变，避免车机 GPU 掉帧。
- D11 连续对话：默认开启、可在设置关闭；只发生在单次会话内（播报结束后 6s 追加聆听，最多 3 次追加、会话 ≤90s），静默或超时即收尾，不做常驻免唤醒，避免误唤醒与耗电。
- D12 建议词：可点击执行（等价于说出该句），既是新用户的引导，也是麦克风不可用/嘈杂环境下的输入兜底；由 `SuggestionProvider` 按首轮固定组与上一轮工具动态生成，上限 4 枚。
- D7 ASR 形态：整句识别（录音 + VAD + 一次上传），不做流式 partial；以此换取零 WebSocket 依赖与可验收的稳定性。
- D8 TTS：讯飞 `TtsAdapterService` 优先（移植现有 smali 客户端），`android.speech.tts.TextToSpeech` 兜底，均不可用时纯文字。
- D9 技能执行优先级：确定性高频指令先走本地快表 + 本地直连通道（零延迟、无网可用），复杂/开放语义走 LLM → SDS 语义 JSON；SDS 不可用或返回 fail 时回退本地通道，并在气泡与播报中说明。

# Verification expectations

- A1–A10 在 Android 9 模拟器（AVD h6_28，1920×720）或实车上由验收方执行；A5 的 mock 端点、A3/A4/A8 的调试广播、A10 的导出均为可脚本化证据。
- A11 本变更内以「模拟器注入按键事件与调试广播的唤醒日志 + 六通道判读日志 + 设置页「抑制原车语音」开关截图」为证据；实车物理按键确认列为交付后联调项（新变更）。
- A12 可在模拟器或实车验证：写入后用 `adb shell settings get system def_vr_custom_wake_up_word` 读取核对，再打开原车语音设置页截图比对；模拟器无原车设置页时以 `settings get` 为证据。
- A13 本变更内以「注入 `WAKEUP_PROPERTY` 广播后的唤醒日志与截图 + 实车 MVW 服务连接日志 + 两条通道均无事件时的探测日志」为证据；实车唤醒词触发原车 IVW 引擎的确认列为交付后联调项（新变更）。
- A6 中 SDS 语义通道（任意目的地、点歌）在模拟器上无 `PlatformService`，按「服务不可用 → 本地兜底 + 诊断标注」路径验证；真实 SDS 受理结果在实车联调时补验，证据为 `VoiceSds` 日志中的请求 JSON 与返回 `{"status":...}`。
- 真实云端 key 联调（A5 后半段）需要用户提供 key；未提供时验收方以本地 mock 端点验证协议与链路。
- 回归验证：现有桌面启动、Dock、空调面板、控制中心、导航卡、媒体卡、越野/胎压组件不得回归（至少冒烟）。
- 已知环境限制：模拟器无麦克风输入，录音相关验收需用演示/自检模式或实车；模拟器无高德/SDS 时相关技能按降级路径验证。

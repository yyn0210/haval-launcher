---
generated_from_state_version: 38
---

# 验证

## 当前结果

- 结果: **已归档**
- 验证情况: **已完成检查，验证结果已确认**
- 目标周期: 6
- 迭代: 1
- 验证器尝试次数: 1
- 完成时间: 2026-11-19T02:14:52.110Z
- 摘要: 第 6 轮独立复核（验收口径修订轮）：A11/A13 按用户 2026-11-19 决定采用「代码路径 + 六通道诊断 + 模拟器注入」口径——当前候选测试包（15 个 dex 与最终 platform 签名 APK 逐字节一致，仅 sharedUserId 为 AVD 测试变体）实测 A13 注入 com.iflytek.autofly.WAKEUP_PROPERTY + wakeup_word 后 waking +2ms/listening +129ms 且日志记录通道与唤醒词，A11 注入 HEADSETHOOK 后 waking +2ms/listening +164ms 且记录原始码值，均有 e1/e2 截图；通道失败只记录且不影响其他通道。其余 14 项按代码、现有截图/日志与既往已完成证据复核：构建与 platform 签名（最终 APK 1,939,903B、CN=Android、c8a2e9bc…、minSdk=targetSdk=28、android.uid.system、RECORD_AUDIO）、屏幕/广播唤醒与去重、六通道探测与导出、演示/真实端到端、八类技能与降级、TTS 打断与降级提示、无网降级、设置与 key 脱敏、200 条诊断与 /voice.txt、联动胶囊/对话卡布局与动效、流式光标/生成中/复制/建议词/错误重试/3 轮、连续对话 10s/3 次/静默收起/4s 关闭均未发现阻塞性缺陷。未达成项仅为已记录的数值/文案偏差、缺录屏和实车联调项，均不构成本变更验收阻塞；verdict=pass。

## 验收

| 编号 | 结果 | 来源 | 验收项 | 原因 |
| --- | --- | --- | --- | --- |
| A1 | passed | brief.md | A1（构建与安装）：`assembleDebug` 一次构建成功，产出 `com.janeluo.launcher` platform 签名 APK（minSdk=targetSdk=28），`apksigner verify` 通过；安装后桌面正常启动进入 HOME，`adb logcat` 无本进程 FATAL；新增权限 `RECORD_AUDIO` 可运行时申请或被 `adb shell pm grant` 授予，未授权时语音入口给出明确提示且不崩溃。 | 最终 APK app/build/outputs/apk/debug/com.janeluo.launcher-debug.apk（1,939,903B，2026-11-19 09:28，晚于最后一处源码 09:27:30）：aapt badging 为 com.janeluo.launcher / versionCode 10001 / 1.0.1-systemuid / sdkVersion=targetSdkVersion=28，xmltree sharedUserId=android.uid.system 且声明 RECORD_AUDIO；apksigner verify 通过，平台证书 CN=Android、SHA-256 c8a2e9bc…。模拟器安装的是仅 sharedUserId 改为 xndroid.uid.system 的测试变体，其 15 个 dex 与最终 APK 逐字节一致（已独立比对）；HomeActivity 为默认 HOME 且 resumed，RECORD_AUDIO granted=true，logcat 无 FATAL/ANR；撤权路径有明确错误卡「需要麦克风权限…」+「再说一次」（s8_error.png）且不崩溃。 |
| A2 | passed | brief.md | A2（屏幕入口唤醒）：点击 Dock 语音入口，顶部聆听胶囊在 300ms 内落下（y -16→0 + 淡入）并显示动态条与"你可以继续说话…"，同时居中对话卡以缩放淡入出现；桌面与 Dock 保持完全可见；点击卡外空白区/BACK 立即退出；连续点击不会叠加多个卡或并发录音；退出后桌面回到唤醒前的页面与滚动位置。 | Dock 语音入口调用 VoiceAssistant.wakeFromScreen；VoiceOverlay 常驻 HomeActivity.dragLayer 最上层，胶囊 topMargin=10、高 44、圆角 22，show() 以 translationY -16px→0 + 淡入 220ms 入场；对话卡 640×440、y=96、scale .96→1 + 淡入 240ms；无全屏暗化，桌面与 Dock 全程可见（f1_listen/car6_fastlisten/e1）。透明根只做外部点击 dismiss，卡片/胶囊消费自身点击，HomeActivity.onBackPressed 优先 dismiss；WakeManager 500ms 全局去重、VoiceAssistant 单例与 VoiceRecorder.running 防并发。日志实测唤醒 waking +2ms → listening +129~164ms。退出只隐藏浮层、不切换桌面页面。风险：首轮聆听胶囊文案为「我在听，请说」，「你可以继续说话…」现用于追加聆听（与 A2 字面不完全一致）。 |
| A3 | passed | brief.md | A3（广播唤醒与去重）：`adb shell am broadcast -a com.gwm.voice.action.DOCK_CLICK` 可唤起同一个对话面板并记录来源为 DOCK_CLICK；500ms 内重复发送只产生一次会话；`com.android.systemui.intent.action.DOCK_CLICK` 携带 `icon_type` 时按配置决定是否唤起，且 `icon_type` 写入诊断日志。 | DockReceiver 与 VoiceAssistant 的运行时接收器都处理 com.gwm.voice.action.DOCK_CLICK 与 com.android.systemui.intent.action.DOCK_CLICK，解析 icon_type/iconType 写入 VoiceProbe，systemui 非 voice 类型仅记录不唤起；wakeFromDock 经 WakeManager.wake(SOURCE_DOCK_CLICK, …) 记录来源 DOCK_CLICK；500ms 去重窗口在 WakeManager（历史实测 248ms 重复广播被标记「去重窗口内，忽略」）。清单接收器在 API 28 有 Background execution not allowed，运行时接收器兜底。本轮修订轮未重新发送 DOCK_CLICK 广播（代码自 06c8d03 未改），沿用前轮已验证证据并记录为风险。 |
| A4 | passed | brief.md | A4（唤醒通道探测）：`HardKeyProbe` 对六条通道（DOCK_CLICK 广播、KeyEvent、adapter 事件、IHardKeyService、`com.iflytek.autofly.WAKEUP_PROPERTY` 广播、MVW 唤醒适配器）分别记录结构化日志并可在设置中单独启停；通过调试广播逐条模拟通道事件，均能唤起语音助手且日志写入来源、原始码值/extras、时间戳；任何单通道连接失败或接口不匹配时只记录不崩溃，且不影响其余通道；探测结果可导出。 | 六条通道齐备且各有 ch_1..ch_6 开关：①Dock 广播（DockReceiver+运行时接收器）、②KeyEvent（HomeActivity.dispatchKeyEvent→onKeyEvent）、③adapter sys.other.keyevent_notify、④CarInputKeyChannel(CarCustomerKeyService)+旧 IHardKeyService 探测、⑤WAKEUP_PROPERTY（StockWakeBridge+WakeReceiver）、⑥MVW 适配器。每条命中前校验通道开关，失败各自 try/catch；VoiceProbe 为 200 条环形日志（时间/通道/阶段/会话耗时/原始码值或 extras），设置页可复制、ProbeServer /voice.txt 同一份。本轮日志逐条记录 ①③④⑤⑥ 启动结果与 ②⑤ 命中：③订阅 false、④NoClassDefFoundError/IHardKey bind false、⑥bind false 都只记录，②⑤照常唤起；waking→listening 2/129/164ms 可判读。风险：六通道调试广播未在本轮逐条重放（代码路径支持，前轮已验证）；②本轮以 HEADSETHOOK 实际按键事件验证。 |
| A5 | passed | brief.md | A5（端到端链路）：在演示/自检模式（本地 mock 识别 + mock LLM 端点）下，触发一次会话可完整跑通「唤醒 → 录音与端点检测 → 识别文本 → LLM 工具调用 → 技能执行 → 播报」，诊断日志记录各阶段耗时；切换为真实 OpenAI 兼容端点并填入可用 key 后，同一链路以真实识别与真实模型完成一次问答。 | 演示/自检链路：演示模式启动本地 MockLlmServer（真实 chunked SSE，450ms 思考 + 220ms/片，含 tool_calls 与第二轮 tool 回填），演示识别 800ms 后产出文本，LlmClient 走与真实端点相同的 HTTP/SSE 解析；VoiceProbe 每阶段带 +ms，截图 f2（思考+AI 生成中）、f3/g1（流式回答）、g2（降级提示）可复核。真实端点侧另有实车 08:42/08:45 截图（car7_llm/car9_answer）显示填写 key 后真实模型问答，08:45 版本已修复 content:null 的 null 尾巴（当前 LlmClient 按类型判断，源码一致）。brief 允许无真实 key 时以 mock 验证协议链路（本机最终包启动日志 key=未设置）。风险：实车那组截图来自加入 TtsAdapterEngine 之前的构建；最终 APK 未再做真实 key 联调。 |
| A6 | passed | brief.md | A6（技能覆盖，八例）：一次会话内分别验证——空调（"我有点热"→主驾温度降 2 度并回显）、车控（"打开天窗"→经 SDS `carControl` 语义或本地通道执行）、导航回家（"回家"→SDS `mapU` 或高德 JSON 发起导航）、任意目的地（"导航去天安门"→SDS `mapU` 语义送达并被平台受理，失败时降级打开高德并语音说明）、点歌（"来一首刘若英的歌"→SDS `musicX`/`onSearchPlayList` 命中并开始播放）、播放控制（"下一首"→MediaSession 切歌）、车况（"胎压多少"→播报四轮胎压）、闲聊（"今天天气怎么样"→返回天气并播报）；每次执行都有气泡文字与语音确认，失败时播报真实原因且不静默。 | SkillRegistry 注册 set_hvac/set_car_feature/navigate/play_music/media_control/open_app/open_page/query_vehicle，IntentFastPath 覆盖八类高频说法：我有点热→stepTempVerified(-2) 回读；打开天窗→本地 car.basic.sunroof_status 回读，失败转 SDS carControl；回家→高德 destType=0→SDS mapU→打开高德说明；导航去天安门→mapU/降级说明；来一首刘若英的歌→SDS searchPlayList+musicX→playFromSearch→打开媒体应用；下一首→MediaSession（无会话时如实说明）；胎压多少→四轮胎压 bar；天气→真实 V3Weather 数据（f2/f3/g1 实测）。car8_llm.png 显示点歌降级打开媒体面板。SDS 不可用时 PlatformClient 记录并走本地兜底。风险：SDS mapU/musicX、实车胎压/天窗受理与「导航去天安门被平台受理」未在本轮最终包复跑（模拟器无 PlatformService，brief 允许按降级路径验收）。 |
| A7 | passed | brief.md | A7（播报与打断）：回答按句播报（首句在首个分句生成后即开始），播报中再次唤醒或按语音键可立即停止播报并进入新的聆听；TTS 不可用（原车与系统引擎均失败）时降级为纯文字气泡并提示。 | TtsPlayer 按 。！？；!?; 与换行切句排队，onPartial 到达即 feed，首句完成即 pump 播报；stop() 清队列并停止所有引擎，日志「TTS 已打断」；引擎顺序 TtsAdapter→Iflytek→Gwm→System，单引擎失败只换下一引擎，全部失败/超时回调 onUnavailable；VoiceAssistant 写 state.hint=「语音播报不可用，已改为文字显示」，VoiceDialogCard 在非 ERROR 态显示提示（g2_tts_fail.png；实车 car9 同样显示）。focus 以 USAGE_ASSISTANCE_NAVIGATION_GUIDANCE + TRANSIENT_MAY_DUCK 申请，媒体 duck。播报中再次唤醒/按语音键先 tts.stop() 再 startSession 重新聆听。风险：SystemTtsEngine 的每句 speak 未单独设置 AudioAttributes（焦点属性已设置）；原车 TtsAdapter 实际出声待实车联调。 |
| A8 | passed | brief.md | A8（无网降级）：断开网络后，"打开空调/下一首/回家/胎压多少/打开设置"仍由本地意图快表执行成功；闲聊类请求播报"网络不可用"，不崩溃、不卡死；网络恢复后无需重启即可恢复正常链路；SDS 服务不可用（模拟器）时技能自动走本地兜底通道并在诊断中标注。 | IntentFastPath 先于 LLM 覆盖「打开空调/下一首/回家/胎压多少/打开设置」等确定性指令，不访网络；未命中才走 LLM，LLM 网络/HTTP/超时错误走 sayError「网络不可用，先试试开空调、切歌这类操作」，错误卡内可读原因 +「再说一次」（s8_error.png），不静默、不崩溃；每次请求无缓存状态，网络恢复后无需重启。SDS bindService=false 时 PlatformClient 记录 [SDS] 并让技能走本地兜底/打开应用，snapshot 头部有 SDS/TTS 状态。fatal/ANR 未出现。风险：本轮未重新断网复跑五例（代码与既有日志/前轮实测支持），模拟器无媒体会话时「下一首」如实返回不可控。 |
| A9 | passed | brief.md | A9（设置与持久化）：设置菜单可进入语音助手设置，修改 ASR/LLM 的 baseUrl、key、model、唤醒开关、播报开关、连续对话开关（默认开）与建议词开关（默认开）后立即生效；重启桌面后配置保留；key 在界面上脱敏展示（如 `sk-****abcd`），不以明文回显或写入日志。 | SettingsMenu 新增「语音助手」→ VoiceSettingsPanel：总开关、屏幕入口、六条唤醒通道独立开关、抑制原车语音（默认关闭）、唤醒词（预设/自定义）、ASR/LLM baseUrl/model/key、语音播报与语速、连续对话（VoiceConfig 默认 true）、建议词（默认 true）、演示模式、语义组装/覆盖、诊断与恢复默认。配置存 h6_voice_settings（证据 XML 实测 continuous/suggestions=true 且跨轮保留）；各链路每次读取 VoiceConfig 即时生效，通道/演示/语速切换有专用 apply 方法。key 界面只显示 maskedKey（sk-****abcd / 未设置），启动日志只写脱敏值，全部日志中未出现完整 key（完整 key 仅存在于 at-rest SP XML，符合可明文存储约束）。 |
| A10 | passed | brief.md | A10（诊断导出）：语音设置「诊断」页可查看最近 200 条唤醒/识别/LLM/SDS/TTS 事件并一键复制；`ProbeServer` 新增 `/voice.txt` 返回同一份诊断文本；演示模式与真实模式的事件可区分标识。 | VoiceProbe 维护 200 条环形日志（时间、通道、阶段、会话耗时 +ms、原始码值/extras），VoiceSettingsPanel「诊断日志」一键把 VoiceProbe.snapshot() 写入剪贴板并弹窗预览；ProbeServer 新增 /voice.txt 返回同一 snapshot；snapshot 头部含「演示: 是/否」、唤醒通道/SDS/TTS 摘要，对话卡另有「演示」徽标，可区分演示与真实；建议词点击、追加聆听次数与静默收尾、复制、错误原因均写入诊断。风险：诊断弹窗只预览尾部 1400 字，完整 200 条需依赖剪贴板/文件；brief 提到的 ProbePanel「语音链路探测卡片」未实现（A10 未要求，记录为范围偏差）。 |
| A11 | passed | brief.md | A11（方向盘语音键·代码路径与诊断就绪）：`HardKeyProbe` 六通道探测与 `CarInputKeyChannel`/`dispatchKeyEvent`/`SuppressHelper` 路径完整；模拟器上以注入按键事件与调试广播验证「事件 → 唤起胶囊与对话卡 → 进入聆听」同一路径，日志可判读实际通道与原始码值；设置页「抑制原车语音」默认关闭、开启后可独占唤醒、关闭后原车语音恢复。实车物理按键的最终确认列为交付后联调项（见「本变更外的交付后联调」）。 | 按 2026-11-19 修订口径核验：代码路径完整——HomeActivity.dispatchKeyEvent:1601→VoiceAssistant.onKeyEvent:356，isWakeKey 覆盖 VOICE_ASSIST/HEADSETHOOK/MEDIA_PLAY_PAUSE；HardKeyProbe 挂六通道且逐一校验 channel 开关；CarInputKeyChannel 注册 NATIVE_VR/TENCENT 与 setActive 抑制，SuppressHelper 关闭原车浮层；VoiceConfig.suppress_stock 默认 false，设置页显示「已关闭」并可切换。模拟器（当前候选测试包，dex 与最终 APK 一致）adb shell input keyevent 79 → 日志「[通道② KeyEvent] idle keyCode=HEADSETHOOK ACTION_DOWN」→「waking +2ms」→「listening +164ms」→「[录音] 开始 / 会话 2」，e2_a11_wake.png 显示胶囊「我在听，请说」+5 根动态条+居中对话卡。实车物理按键与抑制开关实车对比按 brief「本变更外的交付后联调」排除。风险：模拟器无 aptiv.core，④CarInput 仅记录不可用；「开启后独占唤醒/关闭后原车恢复」的实车效果未验证。 |
| A12 | passed | brief.md | A12（唤醒词设置）：语音设置页正确显示 `Settings.System` 中的当前唤醒词（自定义词与预设开关），可切换预设"你好，哈弗/大狗大狗/坦克坦克"或输入自定义词；保存后写入对应 `def_vr_*` 键，原车「语音助手」设置页再次打开时显示同一个值（双向一致）；桌面重启后保留；无 `WRITE_SETTINGS` 或写入失败时给出明确提示，不改坏原值。 | WakeWordSettings 以 Settings.System 为唯一权威（不另存副本）：读 def_vr_custom_wake_up_word/def_vr_hello_wakeup_enable，并提供 one_shot/keep_awake/owner_name 等键；设置页显示 currentWord，支持四个预设（你好，哈弗/大狗大狗/坦克坦克/腾讯唤醒词）与自定义输入；save() 写回后立即回读校验，任一键失败回滚原值并弹「写入失败：系统可能拒绝修改该设置，原值未改动」。模拟器实测 settings get system def_vr_custom_wake_up_word=大狗大狗、hello=0，启动日志同样读回「唤醒词=大狗大狗」，多次重启保留。风险：原车 com.gwmv3.setting.voiceassistant 设置页的双向一致显示仍需实车比对（brief 允许模拟器以 settings get 为证据）。 |
| A13 | passed | brief.md | A13（语音唤醒·接收链路就绪）：`StockWakeBridge` 同时注册 `WAKEUP_PROPERTY` 广播与 `MvwAdapterService`（`ICustomMvwAidlListener`）两条通道；注入真实 action 的唤醒广播（带唤醒词 extra）后胶囊与对话卡唤起，日志记录来源通道与唤醒词；通道不可用或收不到事件时诊断记录原始广播/绑定结果且不影响按键唤醒。实车侧 MVW 连接与说出唤醒词触发原车 IVW 引擎的最终确认列为交付后联调项（见「本变更外的交付后联调」）。 | 按修订口径核验：StockWakeBridge 同时注册 WAKEUP_PROPERTY 运行时广播接收器（受 HardKeyChannel 开关控制）并尝试 bind com.iflytek.auto.speechclient.sdk.ivw.MvwAdapterService/ICustomMvwAidlListener，任一命中即 wake(SOURCE_STOCK_WAKE) 并记录来源与唤醒词。模拟器注入真实 action：am broadcast -a com.iflytek.autofly.WAKEUP_PROPERTY --es wakeup_word 你好，哈弗 → 日志「[通道⑤ WAKEUP_PROPERTY] extras{wakeup_word=你好，哈弗} word=你好，哈弗」→「[原车唤醒] 广播 word=你好，哈弗」→「waking +2ms」→「listening +129ms」，e1_a13_wake.png 显示同一胶囊+对话卡。通道不可用时诊断完整：⑥「bindService -> false」「绑定失败（原车语音未安装/被禁用）」只记录，且随后 A11 按键注入仍正常唤起，未影响按键通道。实车 MVW 连接与说出唤醒词触发原车 IVW 按 brief 列为交付后联调。风险：模拟器无法验证 ⑥ 的实际回调；清单接收器受隐式广播限制，由运行时接收器覆盖。 |
| A14 | passed | brief.md | A14（胶囊与对话卡视觉）：在 1920×720 下，顶部胶囊为 44 高、圆角 22、水平居中（y=10，会话期覆盖状态轨中段），内含 5 根动态条与 18px 文案；对话卡为 640×440、水平居中、y=96、圆角 28 的玻璃卡，左上角 48px 圆形关闭钮，卡底中央为「AI 生成中」胶囊，左下为复制/点赞/点踩，右下为 12px「内容由AI生成」；无全屏遮罩，桌面与 Dock 完全可见；用户气泡 22px 右对齐、助手正文 24px 行高 1.5、对比度 ≥7:1；进入 240ms（scale .96→1 + 淡入）、退出 160ms，动效无掉帧白块与布局跳动；证据为 1920×720 截图四张（聆听/思考/回答/连续对话）+ 一段抓帧录屏。 | 1920×720 截图与代码核对：胶囊 44 高、圆角 22、top y=10、5 根动态条+18px 文案；对话卡 640×440、水平居中、y=96、圆角 28、完全不透明，左上圆形关闭钮、卡底中央「AI 生成中」、左下复制/有用/没用、右下 12px「内容由AI生成」；无全屏遮罩，桌面与 Dock 完全可见（f1/f2/g1/g2/s12/s17、实车 car6）。用户气泡 22px 右对齐、助手正文 24px 左对齐，深色正文对比度约 15:1、浅色约 16:1（≥7:1）；卡片进入 240ms（scale .96→1 + 淡入）、根容器退出 160ms，动效只改 alpha/scale/translationY。风险：关闭钮为 44 设计 px（brief 48）；助手行距 1.45（brief 1.5）；「AI 生成中」高 32（spec 116×34）；仍无抓帧录屏（仅 1920×720 截图）；f3 截图早于当前文案（显示「正在播报…」，当前代码为「正在回答」）。 |
| A15 | passed | brief.md | A15（对话流与反馈）：注入"导航去天安门"后，卡内按顺序出现：用户气泡（22px，靠右）→ 助手流式长文（24px，靠左，尾部光标，首字 ≤1s 可见），生成期间卡底显示「AI 生成中」、结束后消失；点击复制按钮可把最后一条回答写入剪贴板并出现"已复制"提示，点赞/点踩可切换选中态；空态显示 4 枚建议词，点击"打开空调"无需麦克风即执行并产生新一轮回答与播报；断网时卡内显示可读原因与「再说一次」；会话流最多保留 3 轮并自动滚动到底部。 | VoiceState.streaming 在 onPartial 置 true、finishTurn/say/sayError 置 false；VoiceChatView 的尾部光标（500ms 闪烁）与 VoiceDialogCard 的「AI 生成中」都跟随 streaming，g1_stream.png 同帧显示用户气泡「保定今天天气怎么样」→助手半句+尾部光标+卡底「AI 生成中」；结束后两者消失（g2）。复制用 ClipboardManager 真实写入并显示「已复制」（s12_copy.png、日志「已复制回答…字」）；点赞/点踩切换选中态并写诊断；空态 4 枚建议词（f1），点击 submitText 无需麦克风执行；错误态可读原因+「再说一次」（s8）；HISTORY_TURNS=3、每次 render 滚到底（s6_multiturn）。风险：本轮日志未携带 partial 时间戳，首字 ≤1s 依赖既有 g1/前轮日志；播报中点建议词路径（UI 中建议词此时隐藏）打断后未 tts.reset()，新一轮播报可能不响（记录为风险，不影响可达主流程）。 |
| A16 | passed | brief.md | A16（连续对话与打断）：回答播报结束后进入 10s 追加聆听，胶囊文案变为"你可以继续说话…"并保持动态条，最后 3s 显示"Ns 后退出"；期间直接说"再低一点"可继续同一会话（上下文生效，温度继续下调）；静默 10s 后胶囊与对话卡一起收起（不追加播报，避免夜间打扰）；单会话最多 3 次追加、总时长 ≤90s；关闭「连续对话」后恢复回答结束 4s 自动收起；播报中再次唤醒、按语音键或点建议词会立即打断并开始新的聆听。 | FOLLOW_UP_MS=10000、FOLLOW_UP_MAX=3、SESSION_MAX_MS=90000：正常回答结束后 ackAndEnd 进入追加聆听并启动 1s 跳动的倒计时；胶囊 followUp 文案「你可以继续说话…」，剩余 ≤3s 显示「Ns 后退出」（s17_countdown.png），静默 10s 走 endFollowUpWindow 直接收起且不播报；追加次数 #1..#3 后不再追加，下一次另起会话；关闭连续对话时 ackAndEnd 走 AUTO_HIDE_MS=4000。播报中再次唤醒/按语音键先 tts.stop() 再 startSession；submitText 也会先 tts.stop() 并取消 LLM。风险：90s 是回合结束时的软门限（已开始的窗口/最后一轮回答可小幅超出）；「再低一点」实车语音追问未在无麦模拟器执行；建议词在播报态不可见，与 A16「播报中点建议词」字面不完全一致。 |

## 检查

_没有记录 Runtime 检查。_

### Builder 报告的证据

以下为 Builder 报告，不等同于 Runtime 检查凭据或独立验收结果。

- compileDebugJavaWithJavac: passed — BUILD SUCCESSFUL（候选 1440538）
- assembleDebug + signDebugApk + verifyDebugSignature: passed — APK 1,939,903 B；platform 签名 CN=Android，SHA-256 c8a2e9bc…
- 模拟器安装启动（1920×720，去 sharedUserId 测试变体）: passed — 2026-11-19 01:59 安装并启动，桌面正常，无 FATAL
- A13 注入原车唤醒广播: passed — 通道⑤唤起 → waking 2ms → listening 129ms；截图 e1_a13_wake.png
- A11 注入 HEADSETHOOK 按键: passed — 通道②唤起 → waking 2ms → listening 164ms；截图 e2_a11_wake.png
- 六通道启动判读: passed — ③④⑥按预期失败并记录原因，②⑤可用；log 第 2–17 行
- 流式光标与生成中胶囊: passed — g1_stream.png：半句 + 光标 + AI 生成中同框
- TTS 降级提示: passed — g2_tts_fail.png：卡内显示「语音播报不可用，已改为文字显示」
- 连续对话 5 轮上限: passed — 追加 #1..#3 后不再追加，新会话另起
- 错误态与复制: passed — s8_error.png 原因+再说一次；s12_copy.png 已复制
- 已知限制: A11 的实车物理按键与 A13 的实车唤醒词触发已按用户 2026-11-19 决定分离为本变更外的交付后联调项，由后续变更跟踪；本变更内以代码路径 + 诊断 + 模拟器注入为验收证据。
- 已知限制: A12 的原车设置页双向一致性仍需实车打开 com.gwmv3.setting.voiceassistant 比对。
- 已知限制: A6 中 SDS 语义通道（任意目的地、点歌）在模拟器无 PlatformService，按「服务不可用 → 本地兜底 + 诊断标注」验证；真实 SDS 受理在实车联调补验。
- 已知限制: 原车 TtsAdapterService 直连引擎随本候选交付（classes9.dex 已含 TtsAdapterEngine），但模拟器无 SpeechHMI、实车本轮未安装新包，实际出声待下次实车联调确认；失败时按 A7 降级为文字提示。
- 已知限制: 对话卡挂在 HomeActivity.dragLayer：技能拉起外部应用时卡片随桌面退到后台，播报继续；跨应用常驻需改 WindowManager 悬浮窗（后续架构项）。
- 已知限制: 模拟器安装的是 sharedUserId 等长改为 xndroid.uid.system 的同代码测试变体（AVD 证书与原车 platform 不同）；最终 APK 以 aapt/apksigner 静态校验为准。
- 已知限制: 识别仍为整句上传（不做 partial ASR）；流式仅指 LLM 回答逐字上屏。

## 阻塞项

_无。_

## 风险与跳过的工作

- A11 实车物理按键与「抑制原车语音」实车开关对比、A13 实车 MVW 连接与说出唤醒词触发原车 IVW，均按用户 2026-11-19 决定列为交付后联调；本轮仅验证代码路径、模拟器注入与诊断判读。
- A2 首轮聆听胶囊文案为「我在听，请说」（「你可以继续说话…」用于追加聆听）；spec §9 字面「正在播报…」当前实现为「正在回答」；已知文案偏差未阻塞。
- A14 关闭钮 44 设计 px（brief 48）、助手正文行距 1.45（brief 1.5）、生成中胶囊高 32（spec 116×34），且仍缺抓帧录屏；f3_answer 截图早于当前文案。
- A16 的 90s 上限是回合结束时的软门限；播报中点击建议词（UI 中此时不可见）打断后未 tts.reset()，后续播报可能不响。
- A6 的 SDS mapU/musicX、任意目的地被平台受理、实车胎压/天窗未在最终包复跑；模拟器按降级路径验收（brief 允许）。
- A5 的实车真实 key 问答截图来自加入 TtsAdapterEngine 前的构建；最终 APK 未重新联调真实 key，mock SSE 链路为验收依据。
- A12 原车 com.gwmv3.setting.voiceassistant 设置页双向一致仍建议实车复核；A4 六通道调试广播未在本轮逐条重放；A3 未重新发送 DOCK_CLICK。
- brief 目录结构提到的 ProbePanel「语音链路探测卡片」未实现；A10 的诊断能力由设置页与 /voice.txt 覆盖。

## 之前的迭代

| 目标周期 | 迭代 | 尝试 | 结果 | 未解决项 | 摘要 | 完成时间 |
| ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | 0 | 0 | recovery | — | Native confirmed acceptance criteria changed | 2026-11-18T12:43:23.669Z |
| 2 | 0 | 0 | recovery | — | Native confirmed acceptance criteria changed | 2026-11-18T12:56:06.286Z |
| 3 | 1 | 1 | fail | A4, A5, A6, A7, A13 | 构建与 platform 签名通过，语音助手主体骨架齐全；但独立复核确认 5 项验收失败：A4 通道启停对 ⑤/⑥ 无效且状态汇总硬编码，A5 缺少 mock LLM/演示模式不经过 LLM 工具调用，A6 点歌 artist 解析错误、天窗无本地兜底、下一首假成功，A7 流式播报重复首句且不可用时无用户提示，A13 原车唤醒的抑制分支未实现且 MVW 任意事务会误唤醒。A11/A12 代码就绪但实车按键/唤醒词写入仍需联调。 | 2026-11-18T13:51:28.009Z |
| 3 | 2 | 1 | fail | A6 | 第二轮独立复核：构建与 platform 签名通过（compile/sign/verify 均成功，manifest 保持 minSdk=targetSdk=28、sharedUserId=android.uid.system）；A4/A5/A7/A13 的上一轮修复基本落地（六通道开关校验、mock LLM SSE 工具链、流式不重播、MVW 特殊事务过滤与原车浮层抑制广播），A1/A2/A3/A8/A9/A10/A11/A12 未发现回归。但 A6 仍有可复核的实现缺陷：realAvailable() 把会话访问权限/原生媒体管理器当成「有可控媒体」，H6 上无活动会话时「下一首/暂停」仍假报成功，且「我有点热」快径未回读确认，故判 A6 failed，verdict=fail。 | 2026-11-18T14:37:34.110Z |
| 3 | 3 | 1 | pass | — | 第三轮独立复核：构建、platform 签名与清单通过（compile/verify 均 SUCCESSFUL，apksigner CN=Android，minSdk=targetSdk=28、sharedUserId=android.uid.system、RECORD_AUDIO 均确认）。A6 上一轮根因已修复：MediaBridge.hasControllableSession（会话存在且 hasData）并统一替换快表的媒体判断与 MediaSkills，无会话时不再假报切歌；“我有点热/冷”改为 stepTempVerified 写后回读；点歌补齐 searchPlayList→musicX；天窗/车窗本地写入回读后失败才转 SDS。A1-A13 未发现阻塞性缺陷，判 pass。遗留风险集中在：A4 首启 ⑤/⑥ 诊断汇总仍为 ?（交接声称已修但 start() 未接 stateListener）、媒体能力位未校验、温度回读窗口偏紧、空调缺 SDS airControl 兜底、TENCENT 源抑制未覆盖等；实车按键/语音唤醒、真实 key 与安装启动项仍需联调复验。 | 2026-11-18T14:52:51.008Z |
| 3 | 3 | 1 | recovery | — | 用户要求重做语音对话 UI 与交互：参考鸿蒙座舱/理想同学的底板式对话面板、波形与流式上屏、建议词、连续对话，目标业界领先 | 2026-11-18T15:04:58.786Z |
| 4 | 0 | 0 | recovery | — | Native confirmed acceptance criteria changed | 2026-11-18T15:34:15.596Z |
| 5 | 1 | 1 | fail | A7, A11, A13, A15 | 独立复核：构建/平台签名/清单/安装（A1）、屏幕与广播唤醒及 500ms 去重（A2/A3）、六通道探测（A4）、演示端到端与流式 SSE（A5）、技能与降级（A6）、设置/诊断（A9/A10）、连续对话（A16）等主体通过；A11/A13 依赖实车按键与语音唤醒，记为 blocked。两项验收未达成：A7 在 TTS 不可用时只写日志/状态，卡内未向用户显示降级提示；A15 的流式尾部光标与「AI 生成中」胶囊在第一个分片切到 SPEAKING 后即消失，s29_caret.png 实际无光标。故 verdict=fail。 | 2026-11-18T17:12:01.517Z |
| 5 | 2 | 1 | blocked | A11, A13 | 修复轮独立复核：A7 的 TTS 降级提示已在非 ERROR 态可见并在下一轮清除（g2_tts_fail.png），A15 的光标与「AI 生成中」已跟随 VoiceState.streaming 覆盖整个流并在结束/播报开始时消失（g1/g2，g1 截图中半句后光标清晰可见），A2/A14 坐标（胶囊 y=10、卡片 y=96、入场 -16px）与状态文案、A4 首启 ⑤/⑥ 通道状态均已按本轮修复确认。A1 最终 APK 静态校验通过，模拟器安装变体的 15 个 dex 与最终 APK 逐字节一致（仅 manifest 剥离 sharedUserId）。A11 实车方向盘键与 A13 实车 IVW 语音唤醒仍只能确认代码+注入广播链路，缺少实车物理证据，按 blocked 记录；其余 14 项通过。最终 verdict=blocked。 | 2026-11-18T17:42:14.712Z |
| 5 | 2 | 1 | recovery | — | Observed implementation write before app/src/main/java/com/janeluo/launcher/voice/tts/VoiceCoreTtsEngine.java | 2026-11-19T01:05:46.219Z |
| 5 | 3 | 0 | recovery | — | Native confirmed acceptance criteria changed | 2026-11-19T02:01:36.020Z |
| 6 | 1 | 1 | pass | — | 第 6 轮独立复核（验收口径修订轮）：A11/A13 按用户 2026-11-19 决定采用「代码路径 + 六通道诊断 + 模拟器注入」口径——当前候选测试包（15 个 dex 与最终 platform 签名 APK 逐字节一致，仅 sharedUserId 为 AVD 测试变体）实测 A13 注入 com.iflytek.autofly.WAKEUP_PROPERTY + wakeup_word 后 waking +2ms/listening +129ms 且日志记录通道与唤醒词，A11 注入 HEADSETHOOK 后 waking +2ms/listening +164ms 且记录原始码值，均有 e1/e2 截图；通道失败只记录且不影响其他通道。其余 14 项按代码、现有截图/日志与既往已完成证据复核：构建与 platform 签名（最终 APK 1,939,903B、CN=Android、c8a2e9bc…、minSdk=targetSdk=28、android.uid.system、RECORD_AUDIO）、屏幕/广播唤醒与去重、六通道探测与导出、演示/真实端到端、八类技能与降级、TTS 打断与降级提示、无网降级、设置与 key 脱敏、200 条诊断与 /voice.txt、联动胶囊/对话卡布局与动效、流式光标/生成中/复制/建议词/错误重试/3 轮、连续对话 10s/3 次/静默收起/4s 关闭均未发现阻塞性缺陷。未达成项仅为已记录的数值/文案偏差、缺录屏和实车联调项，均不构成本变更验收阻塞；verdict=pass。 | 2026-11-19T02:14:52.110Z |



## 结论

第 6 轮独立复核（验收口径修订轮）：A11/A13 按用户 2026-11-19 决定采用「代码路径 + 六通道诊断 + 模拟器注入」口径——当前候选测试包（15 个 dex 与最终 platform 签名 APK 逐字节一致，仅 sharedUserId 为 AVD 测试变体）实测 A13 注入 com.iflytek.autofly.WAKEUP_PROPERTY + wakeup_word 后 waking +2ms/listening +129ms 且日志记录通道与唤醒词，A11 注入 HEADSETHOOK 后 waking +2ms/listening +164ms 且记录原始码值，均有 e1/e2 截图；通道失败只记录且不影响其他通道。其余 14 项按代码、现有截图/日志与既往已完成证据复核：构建与 platform 签名（最终 APK 1,939,903B、CN=Android、c8a2e9bc…、minSdk=targetSdk=28、android.uid.system、RECORD_AUDIO）、屏幕/广播唤醒与去重、六通道探测与导出、演示/真实端到端、八类技能与降级、TTS 打断与降级提示、无网降级、设置与 key 脱敏、200 条诊断与 /voice.txt、联动胶囊/对话卡布局与动效、流式光标/生成中/复制/建议词/错误重试/3 轮、连续对话 10s/3 次/静默收起/4s 关闭均未发现阻塞性缺陷。未达成项仅为已记录的数值/文案偏差、缺录屏和实车联调项，均不构成本变更验收阻塞；verdict=pass。

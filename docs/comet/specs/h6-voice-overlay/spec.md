# H6 语音助手系统级悬浮层（h6-voice-overlay）完整目标规格

capability: `h6-voice-overlay` — 已归档能力 `h6-voice-assistant` 的**界面承载与识别输入升级**：把语音胶囊与对话卡从桌面 Activity 内的视图改为常驻服务持有的系统级悬浮窗，使任意前台应用上都能唤起；同时增加长回答自适应高度、胶囊点击重开、下滑/返回/卡外点击关闭与实时字幕。语音助手的唤醒、意图、技能、LLM、SDS、TTS 与连续对话语义保持不变。

本规格取代 `h6-voice-assistant` 中「浮层挂载于 `HomeActivity.dragLayer`、桌面内定位与退出」的界面承载与几何描述；其余章节继续有效。设计基准 1920×720 横屏，所有尺寸经 `Ui.px()` 等比缩放。

## 1. 交付形态与边界

Scenario: 悬浮层以 `com.janeluo.launcher` 内的 `ui/voice`（界面与窗口）、`voice/asr`（流式识别）、`voice/net`（WebSocket 与 mock 服务）三个包实现，复用 `LauncherService`、`EventCenter`、`VoiceAssistant`、`VoiceConfig` 与现有语音状态机；不新增 Gradle module、不新增 APK、不改变 `applicationId`/`minSdk`/`targetSdk`/platform 签名方式。验收：A1

Scenario: 唤醒、意图快表、LLM 工具调用、SDS 语义、TTS 播报、连续对话（10s 追加聆听、最多 3 次、单会话 ≤90s）与建议词等既有能力保持 `h6-voice-assistant` 已归档行为；本能力只替换视图宿主与识别输入，不改变技能范围与状态机。验收：A7

Scenario: `HomeActivity` 不再创建或持有 `VoiceOverlay`；Dock 语音键、`DOCK_CLICK`/`Voiceassistant` 广播、方向盘键与 `showVoiceSettings()` 等入口保持不变，点击后仍走同一个 `VoiceAssistant` 会话。验收：A7

## 2. 系统窗口承载

Scenario: 悬浮窗由常驻 `LauncherService` 在 `VoiceAssistant.init/start` 之后创建，随服务销毁而移除；窗口添加失败时记录诊断（窗口类型、异常、时间戳），语音状态机、TTS 与日志继续工作，不崩溃、不影响桌面启动。验收：A1

Scenario: 窗口类型按 `TYPE_APPLICATION_OVERLAY` → `TYPE_PHONE` → `TYPE_SYSTEM_ALERT` 顺序尝试；每一步只捕获 `SecurityException`/`BadTokenException`/厂商策略异常并继续下一个，成功后记录实际类型；清单声明 `SYSTEM_ALERT_WINDOW`，并保留 `INTERNAL_SYSTEM_WINDOW` 以支撑后两种类型。验收：A1

Scenario: 卡片态窗口为 `MATCH_PARENT` 透明窗口，`PixelFormat.TRANSLUCENT`，`FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_HARDWARE_ACCELERATED`，不加 `FLAG_NOT_FOCUSABLE`、不加 `FLAG_DIM_BEHIND`；根视图 `setClickable(true)` 吞掉卡外点击并关闭，卡片自身吃掉点击与滚动。验收：A1

Scenario: 胶囊态窗口改为 `WRAP_CONTENT`、`Gravity.TOP | Gravity.CENTER_HORIZONTAL`，附加 `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`；窗口只占胶囊区域，屏幕其他位置的触摸继续交给下方应用，不出现整屏吞触摸或焦点被抢。验收：A1

Scenario: 悬浮窗显示期间不启动 Activity、不 `startActivity`、不切换任务栈、不触发 HOME；从桌面、系统设置、导航、媒体或第三方应用前台唤起时都停留在原应用之上，关闭后原应用保持原页面与焦点。验收：A1

Scenario: 关闭时先移除窗口再清理引用；`dumpsys window` 中不再出现本应用的语音窗口，`WindowManager` 异常（重复添加、移除未添加的视图）只记录不崩溃；连续 10 次唤醒/关闭后窗口数不增长。验收：A7

## 3. 视觉与几何（无遮罩）

Scenario: 不绘制全屏暗化遮罩、不改变下方应用亮度；对话卡保持完全不透明玻璃底（深色 `0xFF12161C`、浅色 `0xFFF2F4F8`）、1px 描边、elevation 24、圆角 28，在浅色/深色/高亮/复杂背景的应用上都可清晰阅读。验收：A2

Scenario: 卡片基准 640×440、水平居中、距屏幕顶 96，胶囊 44 高、圆角 22、水平居中、距顶 10；桌面与所有其他应用使用同一套几何，不再因 Activity 内容区/状态栏而变化。验收：A2

Scenario: 深/浅主题跟随现有 `Theme.isDark()`；用户气泡 22px、助手正文 24px、行距 ≥1.45、正文对比度 ≥7:1；关闭钮、复制/有用/没用、建议词在深/浅主题下都可见且可点。验收：A2

Scenario: 卡片进入 240ms（scale 0.96→1 + 淡入）、退出 150~160ms（淡出 + scale 0.97），胶囊淡入 220ms、淡出 140ms；动画只改 alpha/translation/scale，不出现白块、黑闪或布局跳动。验收：A2

## 4. 长回答自适应高度

Scenario: 回答文本超过 90 字，或对话区内容高度超过基准 236 时，卡片从 440 平滑加高到 560；仍超出则到 600 上限，对话区同步增高，超出部分由对话流滚动承载；底部复制/有用/没用、「内容由AI生成」与左上关闭钮保持原位可达。验收：A2

Scenario: 高度过渡 ≤240ms，使用 `easeOut`，只改卡片与对话区高度及中部元素的 topMargin，不重建对话流；新会话/空态回到 440；短回答保持 440，不出现空白拉伸。验收：A2

Scenario: 卡片最大 600 高时，顶部 96 + 600 = 696 < 720，底部仍留 24px；1280×480 等比缩放后不裁切、不越过屏幕。验收：A2

## 5. 胶囊保留与点击重开

Scenario: 回答正常结束（播报完成或纯文字回答完成）后，卡片按既有 4s 自动收起；顶部胶囊继续保留，显示「你可以继续说话…」或当前状态文案，8s 后淡出并移除。验收：A3

Scenario: 胶囊在保留期内整颗可点（≥48dp 热区，含按压反馈）；点击后取消隐藏计时、重新展开同一会话的卡片；连续对话开启且会话未超限时进入追加聆听（10s 窗口），否则以最近一轮内容展示并保持 IDLE，等待用户再次说话或关闭。验收：A3

Scenario: 胶囊点击不新开会话、不清空最近 3 轮上下文；连续点击只展开一次，不叠加窗口、不重复录音；8s 过期后点击无响应。验收：A3

## 6. 关闭与手势

Scenario: 点卡外空白、按 BACK、点左上关闭钮任一方式立即关闭本轮（停止录音/LLM/TTS、释放音频焦点、回到 IDLE），卡片 150ms 淡出后窗口移除或切到胶囊态。验收：A4

Scenario: 卡片顶部提供下滑把手（位于关闭钮右侧、避开对话区滚动）；按住向下拖动时卡片跟随手指 `translationY` 位移并降低 alpha，位移 ≥120px 且竖直方向占优时判定关闭，未达阈值回弹到原位。验收：A4

Scenario: 对话区自身的上下滚动不被下滑手势劫持；关闭钮、建议词、复制/反馈按钮的点击不被手势层吞掉。验收：A4

## 7. 实时字幕

Scenario: 聆听开始且流式识别可用时，卡片在 500ms 内出现用户侧「识别中」占位；录音期间持续接收 partial 文本，以半透明用户气泡（约 70% 不透明度）实时更新，尾部带闪烁光标或呼吸点，最多显示 2 行并随文字增长自动上滚。验收：A5

Scenario: 说话结束/端点检测后，最终识别文本替换同一气泡并恢复正常不透明样式，随后进入 THINKING；过程中不产生重复气泡、不出现旧 partial 残留、不因高频更新重建整个对话流。验收：A5

Scenario: 流式识别未配置、连接失败、401/429/超时或空音频时，自动回退现有整句 `CloudAsrEngine`；聆听期卡片显示「识别中…」占位，最终文本到达后一次性显示；不弹错误对话框，只在诊断日志记录回退原因。验收：A5

Scenario: 实时字幕不参与 LLM 上下文，只作为「用户说过什么」的中间展示；最终文本仍按现有规则写入历史与 `state.userText`，不会把 partial 文本发给 LLM 或 TTS。验收：A5

## 8. 流式 ASR 协议与配置

Scenario: 新增 `StreamingAsrEngine` 接口与 OpenAI Realtime 兼容实现；配置 `realtime_ws`（WebSocket 地址）、`realtime_model`、`realtime_language`，复用现有 `key`（`Authorization: Bearer`，界面脱敏）；地址为空或开关关闭时不启动流式，直接走整句识别。验收：A6

Scenario: 连接成功后发送 `session.update`，声明 `type=transcription`、`audio/pcm`、采样率 24000、模型与中文语言；录音 16kHz PCM16 在客户端线性重采样到 24kHz，按块以 `input_audio_buffer.append`（base64）发送；结束时发送 `input_audio_buffer.commit` 并等待 `conversation.item.input_audio_transcription.completed`。验收：A6

Scenario: 解析 `conversation.item.input_audio_transcription.delta` 作为 partial、`.completed` 作为最终文本；收到最终文本后优先用它进入 THINKING，不再重复上传整句；未收到最终文本或连接失败时用整句 `CloudAsrEngine` 兜底，诊断记录 `stream`/`batch` 来源与首字延迟。验收：A6

Scenario: 取消/关闭会话时发送取消语义（若协议支持）或直接关闭 socket，停止发送并释放线程；socket 超时（连接 5s、空闲 15s）、服务端 `error` 事件与非法 JSON 都只记录并回退，不崩溃、不卡住主线程。验收：A6

Scenario: 演示/自检模式启动内置 `MockRealtimeServer`（仅监听 127.0.0.1），按预设文本每约 250ms 产出一个 partial，最终 completed；模拟器无需真实密钥即可看到逐字效果；mock 服务随演示模式启停，不对外开放端口。验收：A6

Scenario: 语音设置页在「后端」之后新增「实时字幕」分组：开关、WebSocket 地址、模型、语言；保存立即生效并写诊断日志；地址为空时开关显示为不可用/自动回退提示，不阻塞保存其他设置。验收：A6

## 9. 诊断与回归

Scenario: `VoiceProbe` 记录窗口类型/添加结果、胶囊态与卡片态切换、关闭原因（空白/BACK/下滑/按钮）、流式首字延迟、partial 次数、最终来源（stream/batch）与回退原因；诊断导出与 `/voice.txt` 继续可用，敏感 key 不落日志。验收：A7

Scenario: 既有桌面行为不回归：Dock 语音键与广播仍能唤起；连续对话 10s 追加窗口与倒计时仍生效；建议词、复制、有用/没用、错误态「再说一次」、TTS 不可用提示与 4s 自动收起保持不变；`HomeActivity` 的 BACK 不再消费语音浮层事件，但桌面其他 BACK 语义不变。验收：A7

Scenario: 模拟器连续 10 次「唤醒 → 不同应用前台 → 关闭」循环后无重复窗口、无窗口泄漏、无 FATAL/ANR；`adb logcat` 无本进程 FATAL；WiFi ADB 与探针服务不受影响。验收：A7

## 10. 构建与交付

Scenario: `./gradlew assembleDebug signDebugApk verifyDebugSignature` 一次构建成功，产出 `com.janeluo.launcher` platform 签名 APK（minSdk=targetSdk=28），`apksigner verify` 通过；`aapt2 dump xmltree` 可见 `SYSTEM_ALERT_WINDOW` 与既有权限声明。验收：A8

Scenario: 模拟器 h6_28（1920×720）安装去掉 `sharedUserId` 的测试变体并用 `adb shell appops set com.janeluo.launcher SYSTEM_ALERT_WINDOW allow` 授权后，桌面与系统设置/浏览器前台均可唤起悬浮层；截图覆盖聆听、实时字幕、长回答展开、胶囊重开、下滑关闭。验收：A8

Scenario: `dist/` 输出最终 platform 签名 APK 与实车安装说明（安装/覆盖、`SYSTEM_ALERT_WINDOW` 与窗口类型说明、唤醒广播验证命令、实时字幕配置示例）；说明不包含明文密钥。验收：A8

# 目标

把 AI 语音助手的界面从「只挂在桌面 `HomeActivity.dragLayer` 里的普通 View」升级为**系统级悬浮窗**：无论当前前台是桌面、设置、导航还是第三方应用，唤醒后顶部聆听胶囊与居中对话卡都显示在该应用之上；关闭后窗口立即移除，不残留、不吞触摸。

同时按已确认的决定优化易用性：

- 不做全屏暗化遮罩，保持「不打断当前应用」的观感，靠不透明玻璃卡 + 细描边 + 投影在任意应用背景上保持可读；
- 长回答时对话卡从 440 平滑加高（上限 600），短回答保持紧凑；
- 回答结束后卡片 4s 收起，顶部胶囊保留 8s 且可点击重新展开同一会话；
- 支持点卡外空白、BACK、卡片顶部下滑 ≥120px、关闭钮四种关闭方式；
- 聆听时**边说边显示识别文字**：接入 OpenAI Realtime 兼容的流式 ASR（PCM16 分片 + partial/completed），演示模式用内置本地 mock 实时流验证逐字效果；流式不可用时回退现有整句识别。

交付形态仍是 `com.janeluo.launcher` 内模块，不新建 APK/Activity；最终产出 platform 签名 APK 放入 `dist/` 供实车安装复核。

# 范围

- **悬浮窗宿主**：新建系统窗口控制器，由常驻 `LauncherService` 创建/销毁；`HomeActivity.dragLayer` 不再承载语音浮层，但 Dock 语音键、广播、方向盘键等入口与 `showVoiceSettings()` 等调用保持不变。
- **窗口类型**：优先 `TYPE_APPLICATION_OVERLAY`（API 28 标准应用悬浮窗），失败时依次回退 `TYPE_PHONE` / `TYPE_SYSTEM_ALERT`（platform 签名 + `INTERNAL_SYSTEM_WINDOW` 已在清单声明）。新增 `SYSTEM_ALERT_WINDOW` 清单权限。
- **两种窗口形态**：
  - 卡片态：全屏透明窗口、可聚焦（接收 BACK），卡片吃掉点击，卡外空白点击关闭；
  - 胶囊态：顶部居中的 `WRAP_CONTENT` 小窗，`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`，只占胶囊区域，不拦截其他应用触摸。
- **视觉**：保持 640×440 基准、y=96、圆角 28、无遮罩；加强跨应用可读性（不透明底、描边、elevation）；深浅主题跟随现有 `Theme`。
- **自适应高度**：回答文本 > 90 字或对话内容超出 236 高时，卡片 440→560（最多 600），对话区同步增高，底部操作区/版权/关闭钮仍可达；新会话回到 440；过渡 ≤240ms。
- **胶囊重开**：卡片 4s 自动收起后胶囊保留 8s（可点）；点击后重新展开卡片并进入追加聆听（连续对话开启时）或展示最近会话；8s 后胶囊淡出。
- **关闭手势**：卡外空白、BACK、顶部下滑 ≥120px、关闭钮；下滑时卡片跟随手指位移并淡出。
- **实时字幕**：新增 `StreamingAsrEngine` 抽象、OpenAI Realtime 兼容客户端（手写最小 RFC 6455 WebSocket，零三方依赖）、演示用本地 mock 实时流；`VoiceRecorder` 增加录音分片回调；`VoiceState` 增加 partial 文本；`VoiceChatView` 显示半透明实时用户气泡，最终结果到达后替换为正常气泡。
- **设置与配置**：语音设置页新增「实时字幕」分组：开关、WebSocket 地址、模型、语言；复用现有 key（脱敏），未配置或连接失败时回退整句识别并在诊断日志记录原因。
- **文档**：更新 `docs/design/page-design.md` 的语音浮层章节，写明系统级承载、无遮罩、胶囊重开、手势关闭与实时字幕。

## 目录结构

### 新建

- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceOverlayWindow.java` — 系统悬浮窗控制器：窗口添加/移除、卡片态与胶囊态布局切换、焦点/触摸标志、窗口类型回退链、BACK 与卡外点击分发、泄漏兜底。
- `app/src/main/java/com/janeluo/launcher/voice/asr/StreamingAsrEngine.java` — 流式识别接口：start/push/stop/cancel、partial/completed/error 回调、可用性判断。
- `app/src/main/java/com/janeluo/launcher/voice/asr/OpenAiRealtimeAsrEngine.java` — OpenAI Realtime 兼容转写适配器：session.update、PCM16 重采样与 append、delta/completed 解析、commit/cancel、错误映射与超时。
- `app/src/main/java/com/janeluo/launcher/voice/asr/MockRealtimeAsrEngine.java` — 演示/自检用流式引擎：连接内置本地 mock 服务，按预设文本定时产出 partial 与 completed。
- `app/src/main/java/com/janeluo/launcher/voice/net/WebSocketLite.java` — 最小 RFC 6455 客户端：HTTP Upgrade、掩码帧编解码、分片、ping/pong、close、TLS，零三方依赖。
- `app/src/main/java/com/janeluo/launcher/voice/net/MockRealtimeServer.java` — 127.0.0.1 上的极小 WebSocket mock 服务：接受 Realtime 转写会话，按预设文本回流 partial/completed，仅用于演示与模拟器验收。
- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceDragHandle.java` — 卡片顶部下滑关闭把手：触摸跟踪、位移反馈与阈值回调，避免与对话区滚动冲突。

### 修改

- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceOverlay.java` — 去掉 Activity 承载假设；新增胶囊态/卡片态切换、卡外点击关闭、BACK 分发、胶囊点击回调；不再持有遮罩语义。
- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceCapsuleView.java` — 胶囊可点击（≥48dp 热区）、8s 保留态文案与按压反馈；保留动态条与状态文案。
- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceDialogCard.java` — 自适应高度（440/560/600）、顶部下滑把手、长回答展开与收起、实时字幕气泡的布局配合。
- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceChatView.java` — 实时 partial 用户气泡（半透明 + 尾部光标/呼吸点），最终结果替换同一气泡，不重复、不跳布局。
- `app/src/main/java/com/janeluo/launcher/ui/HomeActivity.java` — 移除 `dragLayer` 中的 `VoiceOverlay` 创建与 `onBackPressed`/`dispatchKeyEvent` 的浮层分支；保留语音设置入口与 `attachHome`。
- `app/src/main/java/com/janeluo/launcher/service/LauncherService.java` — 创建/销毁 `VoiceOverlayWindow`，把 `EventCenter` 的语音事件接到窗口控制器。
- `app/src/main/java/com/janeluo/launcher/voice/VoiceAssistant.java` — 接入 `StreamingAsrEngine`：录音分片推送、partial 状态广播、最终结果接管；新增胶囊重开 API 与 8s 保留计时；窗口可见性事件保持不变。
- `app/src/main/java/com/janeluo/launcher/voice/audio/VoiceRecorder.java` — 增加录音 PCM 分片回调（不改变现有 VAD/端点/最长 15s 语义），供流式识别使用。
- `app/src/main/java/com/janeluo/launcher/data/VoiceState.java` — 增加 `partialText`（实时识别文本）与会话内标记，`copy()` 同步。
- `app/src/main/java/com/janeluo/launcher/voice/VoiceConfig.java` — 新增 `realtime_enabled`、`realtime_ws`、`realtime_model`、`realtime_language` 配置与默认值；保留现有 key 复用与脱敏。
- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceSettingsPanel.java` — 新增「实时字幕」分组：开关、地址、模型、语言；保存立即生效并写诊断日志。
- `app/src/main/AndroidManifest.xml` — 新增 `SYSTEM_ALERT_WINDOW` 权限说明；确认 `INTERNAL_SYSTEM_WINDOW`/`STATUS_BAR_SERVICE` 等已声明权限可支撑窗口类型回退。
- `docs/design/page-design.md` — 语音浮层章节改为系统级悬浮窗语义（跨应用、无遮罩、胶囊重开、手势关闭、实时字幕）。

### 删除

无（`HomeActivity` 内的浮层挂载代码随修改移除，不删除文件）。

### 明确不建

- 不新建独立语音 App、Activity 或 Gradle module — 继续复用 `com.janeluo.launcher` 与 `LauncherService`。
- 不做全屏遮罩/沉浸暗化 — 用户明确选择「无遮罩」。
- 不做卡片内键盘文字输入 — 本次只做语音与手势；键盘输入需要可聚焦 IME 窗口与输入法协同，另行评估。
- 不接入原车 SpeechHMI 的私有 ASR/EventBus — 逆向确认其识别为进程内 `ISrEngine`，无导出文本通道；不修改/替换原车应用。
- 不引入 OkHttp/Java-WebSocket 等三方库 — 手写最小 WebSocket 客户端，保持零第三方运行时依赖。
- 不改唤醒通道、技能、LLM、SDS、TTS 与连续对话的既有语义 — 只改界面承载与识别输入链路。
- 不做横竖屏/多屏适配 — 只针对 1920×720 及其 `Ui.px` 等比缩放。

# 非目标

- 不改变语音助手的唤醒、意图识别、技能执行、播报与连续对话规则。
- 不改变设置页整体信息架构，只在「语音」分类内新增分组。
- 不实现实车专属窗口类型的最终确认；本次交付 APK 与安装说明，实车联调另行进行。
- 不把实时字幕用于 LLM 回答文本的流式显示（回答流式已存在，保持不变）。
- 不实现语音输入时的本地关键词/声纹识别。

# 关键决定

- **系统悬浮窗由 `LauncherService` 持有**：唤醒通道本来就在常驻服务里注册，浮层跟随服务生命周期可保证桌面不在前台时仍能显示；`HomeActivity` 只保留入口，不承载视图。
- **窗口类型回退链**：`TYPE_APPLICATION_OVERLAY` → `TYPE_PHONE` → `TYPE_SYSTEM_ALERT`；依次捕获 `SecurityException`/`BadTokenException`，全部失败时记录诊断并保持语音流程（TTS/日志）可用，不崩溃。
- **胶囊与卡片同窗、动态布局**：卡片态用 `MATCH_PARENT` + 可聚焦；胶囊态用 `WRAP_CONTENT` + 顶部居中 + 不可聚焦/非触摸模态，避免整屏吞触摸。
- **无遮罩**：用户选择保持现有「不打断应用」的观感；跨应用可读性由不透明卡底、1px 描边、elevation 24 与高对比文字保证。
- **实时字幕协议**：采用 OpenAI Realtime 兼容转写（`input_audio_buffer.append` + `transcription.delta/completed`），因为项目已有 OpenAI 兼容配置体系；录音 16kHz 在客户端线性重采样到 24kHz PCM16。流式端点未配置/失败时自动回退现有整句 `CloudAsrEngine`。
- **演示流**：内置 `MockRealtimeServer` 跑完整 WebSocket/Realtime 协议，而不是在 UI 层伪造 partial，确保模拟器验收覆盖协议链路；只监听 `127.0.0.1`。
- **胶囊保留 8s、卡片 4s 收起**：沿用现有 4s 卡片收起；胶囊多留 4s 供点击重开，8s 后彻底消失，避免长期占用屏幕。
- **长回答阈值**：回答文本 > 90 字或对话区内容超出 236 高时展开到 560；仍超出则到 600 上限，超出部分滚动。

# 验证预期

- 模拟器：AVD `h6_28`（Android 9，1920×720）。安装 `sharedUserId` 等长替换的测试变体（AVD 平台证书与原车不同），`adb shell appops set com.janeluo.launcher SYSTEM_ALERT_WINDOW allow` 授予悬浮窗；前台切到系统设置或自带浏览器后注入唤醒广播，截图证明卡片与胶囊位于该应用之上。
- 视觉：1920×720 截图覆盖聆听/实时字幕/长回答展开/胶囊重开/下滑关闭；深浅主题各一组。
- 手势与窗口：关闭后 `dumpsys window` 无残留窗口、桌面与第三方应用触摸正常；连续 10 次唤醒/关闭无泄漏。
- 流式：演示模式内置 mock 实时流验证 partial→completed；真实端点以配置项+错误回退路径验证（无可用密钥时只验证回退与日志）。
- 构建：`./gradlew assembleDebug signDebugApk verifyDebugSignature`；APK 与 `apksigner verify` 输出归档；`dist/` 提供最终 APK 与实车安装说明。

# 验收示例

- A1（系统级置顶）：在桌面、系统设置、导航/媒体等任意前台应用上注入唤醒（Dock 广播或 `com.janeluo.launcher.action.VOICE_WAKE`），顶部胶囊与对话卡都显示在该应用界面之上，不被应用内容遮挡；关闭后窗口从 `dumpsys window` 消失，应用恢复可触摸；不启动新 Activity、不切换任务栈。
- A2（视觉与自适应高度）：对话卡保持无全屏遮罩、完全不透明、640×440 基准、y=96、圆角 28、细描边；深/浅主题下文字与操作区对比度 ≥7:1；回答超过 90 字或内容超出对话区时卡片平滑加高到 560（最多 600），底部复制/反馈/「内容由AI生成」与关闭钮仍可达；新会话回到 440。
- A3（胶囊重开）：回答结束后卡片 4s 收起，顶部胶囊保留 8s；点击胶囊重新展开卡片并进入追加聆听（连续对话开启时）或显示最近会话；8s 后胶囊淡出且不可再点；连续点击不叠加窗口。
- A4（关闭手势）：点卡外空白、按 BACK、在卡片顶部下滑 ≥120px、点关闭钮四种方式都能关闭；下滑时卡片跟随手指位移并淡出；关闭后不吞触摸、不残留窗口。
- A5（实时字幕）：聆听开始后卡片出现「识别中」占位，说话过程中半透明用户气泡持续更新 partial 文本；说话结束/端点检测后用最终文本替换同一气泡并进入 THINKING；流式不可用时回退整句识别，卡片显示可读提示且不崩溃。
- A6（流式协议与演示流）：演示模式下内置本地 WebSocket mock 服务按预设文本每约 250ms 产出 partial，最终 completed；真实配置支持 OpenAI Realtime 兼容端点（WS 地址、模型、语言，key 复用并脱敏），连接失败/401/429/超时/空音频映射为可读原因并回退；取消/关闭时 socket 正确关闭，无泄漏。
- A7（回归）：桌面 Dock 语音键、DOCK_CLICK/唤醒广播、六通道唤醒、连续对话、建议词、复制/反馈、TTS 播报、错误态「再说一次」与 4s 自动收起行为保持不变；`HomeActivity` 不再承载浮层但入口与设置页不变；连续 10 次唤醒/关闭无重复窗口、无 FATAL/ANR。
- A8（构建与交付）：`assembleDebug` + `signDebugApk` 成功，`apksigner verify` 通过（platform 证书），模拟器 h6_28 安装测试变体后桌面与其他应用前台均可唤起，`logcat` 无本进程 FATAL；`dist/` 输出 platform 签名 APK 与实车安装/窗口权限说明。

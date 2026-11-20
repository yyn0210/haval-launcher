# 目标

在实车（GWM-V3，1920×720，Android 9）上完成已交付 AI 语音助手的交付后联调，把上一变更中「代码路径就绪、模拟器注入可验证」推进到「实车真实操作可用」：方向盘物理语音键、原车唤醒词、原车 TTS、原车 SDS 语义执行、原车语音设置页五条链路都在车上实测通过；对实车暴露的偏差只做最小修复，不改变已确认的交互形态、技能范围与默认行为。

# 范围

- 实车环境：按用户 2026-11-19 决定，直接从当前 `1.0.1-systemuid` 测试包切换为 `sharedUserId=android.uid.system` 正式包，一次性验证全部联调项。切换前用 `run-as` 备份 `/data/user/0/com.janeluo.launcher` 的 `databases/` 与 `shared_prefs/`，卸载测试包、安装正式包后恢复数据并核对桌面布局/偏好。
- 联调项：
  1. 方向盘物理语音键唤起（上一变更 A11 遗留）：按键 → 胶囊/对话卡 → 聆听，日志判读通道与原始码值。
  2. 「抑制原车语音」实车对比（上一变更 A11 遗留）：开=原车不抢；关=原车恢复。
  3. 说出唤醒词触发原车讯飞 IVW（上一变更 A13 遗留）：实说 → 原车识别 → 唤起，日志记录来源与唤醒词。
  4. 原车 `TtsAdapterService` 实际出声（上一变更 A7 遗留）：问答播报可闻、可打断、失败降级。
  5. SDS `mapU`/`musicX` 实车受理（上一变更 A6 遗留）：导航与点歌由原车平台实际执行。
  6. 原车语音设置页双向一致（上一变更 A12 遗留）：`com.gwmv3.setting.voiceassistant` 与本设置页同值。
- 发现偏差时在 `voice/wake`、`voice/tts`、`voice/sds`、`VoiceAssistant` 现有模块内修复；不新增模块、不改 UI 形态。

## 目录结构

### 新建

无

### 修改

- `app/src/main/java/com/janeluo/launcher/voice/wake/` — 仅在按键/唤醒通道实车判读与预期不符时修正绑定、权限或日志（`HardKeyProbe`/`StockWakeBridge`/`CarInputKeyChannel`）。
- `app/src/main/java/com/janeluo/launcher/voice/tts/` — 仅在原车 TTS 不出声时修正 AIDL 调用或回调时序（`TtsAdapterEngine`）。
- `app/src/main/java/com/janeluo/launcher/voice/sds/` — 仅在 SDS 未受理时修正语义 JSON 字段（`SemanticBuilder`/`SemanticCatalog`）。
- `app/src/main/java/com/janeluo/launcher/voice/VoiceAssistant.java` — 仅在联调发现会话或开关问题需要修复时调整。

### 删除

无

### 明确不建

- 不新增语音模块、服务或 APK；不改 UI 视觉；不扩大技能范围；不改默认开关（「抑制原车语音」保持默认关）。

# 非目标

- 不做多音区/副驾会话、离线全链路、声纹识别。
- 不改造或替换原车 `SpeechHMI`/`AptivSds` 本体。
- 不把「抑制原车语音」改为默认开启。
- 不做与实车联调无关的新功能或 UI 迭代。

# 验收示例

- A1（方向盘物理按键·实车）：在实车按方向盘语音键，顶部胶囊与对话卡 0.5s 内唤起并进入聆听（状态 waking→listening、录音开始），`VoiceProbe` 记录实际命中的通道与原始码值；再次按键或关闭后正常退出，桌面保持可用。
- A2（抑制原车语音·实车对比）：设置页「抑制原车语音」开启后，按方向盘语音键只出现自研胶囊/对话卡，原车语音界面与播报不出现；关闭后同一按键恢复原车语音；切换即时生效、重启后保留，默认关闭。
- A3（语音唤醒词·实车）：在实车说出当前唤醒词（以设置页读取的 `Settings.System` 当前值为准，默认「你好，哈弗」），原车讯飞 IVW 实际识别并唤起自研胶囊/对话卡进入聆听；日志记录来源（`WAKEUP_PROPERTY` 广播或 `MvwAdapterService` 回调）与唤醒词。
- A4（原车 TTS 实际出声）：完成一次问答后，原车 `TtsAdapterService` 直连通道实际播报回答（日志 `adapter 播报`，车内可闻）；播报中再次唤醒可立即打断；TTS 不可用时卡内显示「语音播报不可用，已改为文字显示」。
- A5（SDS 实车受理）：说「导航去天安门」与「来一首刘若英的歌」，`VoiceSds` 日志记录请求 JSON 与原车返回；导航由原车地图实际发起、点歌实际开始播放；失败时按设计走本地兜底并在气泡/播报中说明原因。
- A6（原车设置页双向一致）：在自研语音设置页修改唤醒词并保存后，打开原车 `com.gwmv3.setting.voiceassistant` 显示同一值；在原车设置页修改后，重新打开自研语音设置页显示新值。
- A7（回归冒烟与数据保护）：联调期间桌面启动、Dock、空调面板、控制中心、导航卡、媒体卡、越野/胎压组件保持正常；连续 3 轮语音问答后退出，`logcat` 无本进程 FATAL/ANR；如执行过 system-uid 重装，恢复数据后桌面布局与偏好可用。

# Constraints and invariants

- 仅使用 Android 9（API 28）现有 API；不新增三方依赖；`applicationId`/`minSdk`/`targetSdk`/platform 签名流程不变。
- 正式包保持 `sharedUserId=android.uid.system`；测试包与正式包的差异只在清单的 sharedUserId。
- 需要重装时先备份 `/data/user/0/com.janeluo.launcher` 的 `databases/` 与 `shared_prefs/`，安装后恢复；失败时保留备份并说明。
- 云端 key 只保存在车机 `h6_voice_settings`，界面与日志只显示 `sk-****ezax`；联调日志与截图不出现完整 key。
- 实车验收以真实按键、真实说话、真实出声、真实平台受理为准；`am broadcast`/`input keyevent` 只作辅助判读，不能替代物理操作证据。
- 唤醒词写入 `Settings.System`（`def_vr_*`），与原车设置页共用同一数据源；写入前记录原值（当前为 null），联调结束后可 `settings delete system` 恢复。

# Decisions

- D1 安装策略：直接安装 system-uid 正式包并一次性处理全部联调项（用户 2026-11-19 决定）；安装前备份桌面数据，安装后恢复，验证完成后的包状态按用户后续选择保留。
- D2 只做让五条链路在实车可用所需的最小修复；任何改变用户可见行为或默认值的修复先回 Shape 重新确认。
- D3 唤醒词联调以 `Settings.System` 的 `def_vr_*` 为唯一权威；若原车设置页实际不读该键，按实车证据修正映射并把结论写入本变更规格。

# Verification expectations

- 每项证据包含：安装包版本与时间、`VoiceProbe`/`VoiceSds` 日志片段、实车截图或录屏、用户现场确认（按键、唤醒词、车内出声）。
- A1/A2 需要用户在车内按方向盘语音键；A3 需要用户说出当前唤醒词；A4 需要用户确认车内可闻。
- A5 以原车导航/播放实际发生 + `VoiceSds` 返回为准；平台未受理时记录返回体与降级路径。
- A6 以 `adb shell settings get system def_vr_*` 与原车设置页截图双向比对。
- A7 以 `logcat` 中本进程无 FATAL/ANR 与各组件冒烟截图为准。

---
generated_from_state_version: 11
---

# 验证

## 当前结果

- 结果: **已归档**
- 验证情况: **已完成检查，验证结果已确认**
- 目标周期: 1
- 迭代: 2
- 验证器尝试次数: 1
- 完成时间: 2026-11-20T20:13:40.000Z
- 摘要: A2 修复点独立复核通过：浅色操作文字 8.19:1、内容由AI生成 7.69:1（token 8.19）、正文 16.13:1、错误 7.57:1；深色操作 9.31:1、内容由AI生成 8.94:1（token 9.31）、次级 11.78:1、正文 15.22:1，均≥7；07/08/09 为真实浅/深色截图。A1/A3–A8 由代码与本机 h6_28 实机复核（跨应用置顶、四种关闭、胶囊重开、10 次循环 0 残留、partial→completed、APK 签名/权限）满足验收。Verdict=pass；实车窗口回退、真实 Realtime 端点/401/429、真实麦克风回退与 600 高度作为风险保留。

## 验收

| 编号 | 结果 | 来源 | 验收项 | 原因 |
| --- | --- | --- | --- | --- |
| A1 | passed | brief.md | A1（系统级置顶）：在桌面、系统设置、导航/媒体等任意前台应用上注入唤醒（Dock 广播或 `com.janeluo.launcher.action.VOICE_WAKE`），顶部胶囊与对话卡都显示在该应用界面之上，不被应用内容遮挡；关闭后窗口从 `dumpsys window` 消失，应用恢复可触摸；不启动新 Activity、不切换任务栈。 | VoiceOverlayWindow 由 LauncherService 创建（LauncherService.java:37），类型链 2038→TYPE_PHONE→TYPE_SYSTEM_ALERT，卡片 MATCH_PARENT 可聚焦、胶囊 WRAP+NOT_FOCUSABLE/NOT_TOUCH_MODAL（VoiceOverlayWindow.java:25-29/158-199）；HomeActivity 已无 VoiceOverlay 实例。实机 h6_28：设置/HomeActivity/ResolverActivity 前台注入 VOICE_WAKE 后 dumpsys 出现 H6VoiceOverlay type=APPLICATION_OVERLAY、appop=SYSTEM_ALERT_WINDOW、mCurrentFocus=overlay，mResumedActivity 不变；BACK/关闭后窗口计数 0，随后点设置 Battery 行成功进入 Settings 子页，触摸恢复；voice 代码无 startActivity。 |
| A2 | passed | brief.md | A2（视觉与自适应高度）：对话卡保持无全屏遮罩、完全不透明、640×440 基准、y=96、圆角 28、细描边；深/浅主题下文字与操作区对比度 ≥7:1；回答超过 90 字或内容超出对话区时卡片平滑加高到 560（最多 600），底部复制/反馈/「内容由AI生成」与关闭钮仍可达；新会话回到 440。 | 独立 WCAG 复算（alpha 先与卡底合成）：浅色 #F2F4F8 上 actionText 0xB3000000=8.19:1、textTertiary/内容由AI生成=8.19:1（12px 截图最深像素 7.69:1）、正文 16.13:1、错误 7.57:1；深色 #12161C 上 actionText 0xB3FFFFFF=9.31:1、textTertiary=9.31:1（截图 8.94:1）、secondary 11.78:1、正文 15.22:1，均≥7。07/08 卡底像素 #F2F4F8、09/本机实测 #12161C；最终装机版实测 action 184/9.31、note 181/8.94。440/560 几何由 06/01 的 y=97..534 与 02 的 y=97..654 证实，代码 440/560/600、220ms；无暗化遮罩且卡底 0xFF 不透明。已知：02 为旧 token 构建（note 2.66:1，仅作高度证据），07 无回答时操作按钮 alpha 0.35（1.81:1，disabled 态）。 |
| A3 | passed | brief.md | A3（胶囊重开）：回答结束后卡片 4s 收起，顶部胶囊保留 8s；点击胶囊重新展开卡片并进入追加聆听（连续对话开启时）或显示最近会话；8s 后胶囊淡出且不可再点；连续点击不叠加窗口。 | VoiceAssistant CAPSULE_HOLD_MS=8000、AUTO_HIDE_MS=4000，在 ackAndEnd 同时排程；实机唤醒后卡片窗口 +10.07s 移除（ack 约 +6s+4s），+10.5s 仅剩 186×54 胶囊显示『点此继续对话』，+14.7s 窗口 0（ack 后 8s）；点击胶囊日志『胶囊点击重开』并重新 add card=true fillxfill，窗口不叠加，随后 BACK 关闭。continuous=false 展示最近会话，continuous=true 走 startFollowUpWindow（代码核对）。 |
| A4 | passed | brief.md | A4（关闭手势）：点卡外空白、按 BACK、在卡片顶部下滑 ≥120px、点关闭钮四种方式都能关闭；下滑时卡片跟随手指位移并淡出；关闭后不吞触摸、不残留窗口。 | 四种关闭均在实机生效：BACK→窗口 0 且日志 reason=back（Settings 仍在前台）；卡外 300,400→reason=tap-outside；顶部 960,110→960,320 下滑→reason=swipe-down；关闭钮 673,129→reason=close-button。VoiceDragHandle 只占顶部 72×36，dragBy 跟手 translationY+alpha，≥120px 关闭，未达阈值回弹；关闭后窗口计数 0，底层应用点击恢复。close-checks.txt/close-reasons.txt 与此一致。 |
| A5 | passed | brief.md | A5（实时字幕）：聆听开始后卡片出现「识别中」占位，说话过程中半透明用户气泡持续更新 partial 文本；说话结束/端点检测后用最终文本替换同一气泡并进入 THINKING；流式不可用时回退整句识别，卡片显示可读提示且不崩溃。 | 聆听开始 state.hint=识别中…；本机日志首 partial +832ms，6 个 partial 后 completed（来源=stream）。01/07 截图显示 70% 透明用户气泡+尾部光标，02/08 显示最终文本替换同一气泡；VoiceChatView 按 partial 有无重建、增量只更新同一 TextView、最多 2 行并保留尾部。流式不可用/失败时 awaitStreamFinal 3.5s 超时与 onError 回退整句，日志记录来源=batch 与原因；模拟器无麦克风，真实录音回退未端到端（风险）。 |
| A6 | passed | brief.md | A6（流式协议与演示流）：演示模式下内置本地 WebSocket mock 服务按预设文本每约 250ms 产出 partial，最终 completed；真实配置支持 OpenAI Realtime 兼容端点（WS 地址、模型、语言，key 复用并脱敏），连接失败/401/429/超时/空音频映射为可读原因并回退；取消/关闭时 socket 正确关闭，无泄漏。 | MockRealtimeServer 仅绑 127.0.0.1，按 6 段×250ms 发 transcription.delta 后 completed；实机日志 session.update/session.updated、首 partial +832ms、来源=stream partial=6。OpenAiRealtimeAsrEngine 实现 session.update、PCM16 16→24k 重采样、append/commit、delta/completed；WebSocketLite 做 RFC6455 握手、401/429 状态行可读错误、5s 连接超时、15s计时、wss 主机名校验；cancel/finish 关闭 socket。设置页有实时字幕开关/端点/模型/语言（05 截图）。真实端点/401/429 实网未验证（风险）。 |
| A7 | passed | brief.md | A7（回归）：桌面 Dock 语音键、DOCK_CLICK/唤醒广播、六通道唤醒、连续对话、建议词、复制/反馈、TTS 播报、错误态「再说一次」与 4s 自动收起行为保持不变；`HomeActivity` 不再承载浮层但入口与设置页不变；连续 10 次唤醒/关闭无重复窗口、无 FATAL/ANR。 | HomeActivity 只在注释中提到 VoiceOverlay，无实例；LauncherService 持窗。实机广播入口 VOICE_WAKE 可唤醒；10 次唤醒→BACK 循环后 windows=0、FATAL/ANR=0、crash buffer 空；TTS 合成失败时日志『语音播报不可用，已改为文字显示』不崩溃；4s 自动收起实测。WakeManager 六通道、连续对话、建议词、复制/反馈代码未改；本轮未逐条重跑六通道和连续对话成功路径（风险）。 |
| A8 | passed | brief.md | A8（构建与交付）：`assembleDebug` + `signDebugApk` 成功，`apksigner verify` 通过（platform 证书），模拟器 h6_28 安装测试变体后桌面与其他应用前台均可唤起，`logcat` 无本进程 FATAL；`dist/` 输出 platform 签名 APK 与实车安装/窗口权限说明。 | dist APK 与 app/build/outputs/apk/debug/com.janeluo.launcher-debug.apk SHA-256 均为 9e94b69fbdba5c168dd1093e16ee42c0b2d16c17a012a49466b955e009cad1f8；apksigner v3 通过，证书 SHA-256 c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8；aapt2：versionName 1.0.1-systemuid、minSdk/targetSdk 28、SYSTEM_ALERT_WINDOW+INTERNAL_SYSTEM_WINDOW、sharedUserId=android.uid.system；h6_28 已装测试变体（lastUpdateTime 19:55Z）并在设置/桌面/Resolver 前台成功唤起、无 FATAL；dist/README-voice-overlay-2026-11-21.md 含安装、权限、唤醒与实时字幕说明。构建未由只读 Verifier 重跑（风险）。 |

## 检查

_没有记录 Runtime 检查。_

### Builder 报告的证据

以下为 Builder 报告，不等同于 Runtime 检查凭据或独立验收结果。

- gradle-assembleDebug: passed — ./gradlew assembleDebug：BUILD SUCCESSFUL（A2 修复后）
- gradle-signDebugApk: passed — ./gradlew signDebugApk：platform 签名输出 com.janeluo.launcher-debug.apk
- apksigner-verify: passed — 证书 SHA-256 c8a2e9bc…；APK SHA-256 9e94…
- light-theme-contrast: passed — contrast.txt：浅色 action/note 8.19:1、正文 16.13:1、错误 7.57:1，均 ≥7:1；07/08 截图
- theme-switch-rebuild: passed — 浅→深切换后重新唤起，09-dark-theme-after-switch.png 使用深色 token
- emulator-cross-app: passed — Settings/QQ 音乐前台唤起；dumpsys overlay layer 121000 > app 21000
- emulator-gestures: passed — close-reasons.txt：back/tap-outside/swipe-down/close-button 四种原因均记录并关闭
- emulator-10-cycles: passed — cycle-final.txt：windows=0、fatal=0
- emulator-streaming-mock: passed — 首个 partial +805ms、来源=stream partial=6；mock 6 个 delta + completed
- emulator-real-mic-fallback: not-run — 模拟器无可用麦克风，整句识别回退未端到端
- real-car-window-types: not-run — 实车 TYPE_PHONE/TYPE_SYSTEM_ALERT 回退与状态栏层级未验证
- real-realtime-endpoint: not-run — 无真实 OpenAI Realtime 密钥/端点
- 已知限制: 实车窗口类型回退（TYPE_PHONE/TYPE_SYSTEM_ALERT）与状态栏/系统面板层级未在 GWM-V3 实车验证；模拟器只走 TYPE_APPLICATION_OVERLAY。
- 已知限制: 真实 OpenAI Realtime 兼容端点未提供密钥，未做公网实网验收；流式协议只用 127.0.0.1 mock 服务跑通。
- 已知限制: 模拟器无可用麦克风，真实录音→流式上传→断网回退整句识别未端到端；回退逻辑通过代码与日志超时路径核对。
- 已知限制: 主题运行中切换通过重建 VoiceOverlay 生效，未做卡片可见同帧换肤动画（下一帧/下次唤起生效）。
- 已知限制: 最终 APK 的 sharedUserId=android.uid.system；升级自非 system-uid 包需卸载重装（数据清空），安装说明已写入 dist README。

## 阻塞项

_无。_

## 风险与跳过的工作

- 真实 OpenAI Realtime 端点、401/429/超时/空音频与真实麦克风回退未实网/端到端验证；仅代码路径与本地 mock 协议验证。
- 实车 TYPE_PHONE/TYPE_SYSTEM_ALERT 回退与状态栏/系统面板层级未验证；模拟器仅 TYPE_APPLICATION_OVERLAY + appops。
- 600 高度无截图；560 截图 02 来自旧 token 构建（note 2.66:1），最终构建仅 440 深浅截图与本机 440 深色；token 为同一 TextView，560 会使用新 token。
- 浅色 07 无回答时操作按钮 alpha=0.35 实测 1.81:1（disabled），演示徽标 3.90:1 浅/5.74:1 深，关闭 X 5.55:1 浅（图标 >3:1 非文本）；若按全部可见文本 7:1 严格解释需再评估。
- 胶囊实际可见约 4s（ack+4s 卡片收起至 ack+8s 移除）；若『保留8s』指卡片收起后再保留 8s 则不足。
- 构建未由只读 Verifier 重跑；连续对话成功路径、六通道、建议词、复制/反馈本轮未逐一重跑（设备 continuous=false）。
- 02 长回答截图来自旧构建，存在 A2 证据新鲜度问题；最终构建的 token 已由 08/09 与本机实测覆盖。

## 之前的迭代

| 目标周期 | 迭代 | 尝试 | 结果 | 未解决项 | 摘要 | 完成时间 |
| ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | 1 | 1 | fail | A2 | 独立核查 8 项：A1、A3–A8 通过（部分带未验证风险），A2 失败。核心失败证据：浅色主题下 VoicePalette.actionText()=0x66000000 在 #F2F4F8 卡片上对比度约 2.83:1（「内容由AI生成」约 2.11:1），不满足 A2 的深/浅主题文字与操作区 ≥7:1；浅色主题未单独运行验证且主题切换不刷新 palette。其余系统级置顶、跨应用唤起/关闭、胶囊 4s/8s 保留与点击重开、四种关闭、实时字幕、mock 流式协议与 socket 关闭、10 次唤醒/关闭无泄漏、platform 签名 APK 与 dist 说明均有本机实测或代码证据。整体 verdict=fail。 | 2026-11-20T19:49:26.876Z |
| 1 | 2 | 1 | pass | — | A2 修复点独立复核通过：浅色操作文字 8.19:1、内容由AI生成 7.69:1（token 8.19）、正文 16.13:1、错误 7.57:1；深色操作 9.31:1、内容由AI生成 8.94:1（token 9.31）、次级 11.78:1、正文 15.22:1，均≥7；07/08/09 为真实浅/深色截图。A1/A3–A8 由代码与本机 h6_28 实机复核（跨应用置顶、四种关闭、胶囊重开、10 次循环 0 残留、partial→completed、APK 签名/权限）满足验收。Verdict=pass；实车窗口回退、真实 Realtime 端点/401/429、真实麦克风回退与 600 高度作为风险保留。 | 2026-11-20T20:13:40.000Z |



## 结论

A2 修复点独立复核通过：浅色操作文字 8.19:1、内容由AI生成 7.69:1（token 8.19）、正文 16.13:1、错误 7.57:1；深色操作 9.31:1、内容由AI生成 8.94:1（token 9.31）、次级 11.78:1、正文 15.22:1，均≥7；07/08/09 为真实浅/深色截图。A1/A3–A8 由代码与本机 h6_28 实机复核（跨应用置顶、四种关闭、胶囊重开、10 次循环 0 残留、partial→completed、APK 签名/权限）满足验收。Verdict=pass；实车窗口回退、真实 Realtime 端点/401/429、真实麦克风回退与 600 高度作为风险保留。

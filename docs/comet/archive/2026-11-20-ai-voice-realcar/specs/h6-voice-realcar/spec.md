# H6 AI 语音助手实车联调（h6-voice-realcar）完整目标规格

capability: `h6-voice-realcar` — 在 GWM-V3 实车（1920×720 / Android 9）上完成已交付 AI 语音助手的交付后联调与必要修复。覆盖上一变更 `h6-voice-assistant` 分离出的实车项：方向盘物理按键与「抑制原车语音」对比（A11）、实车唤醒词（A13）、原车 TTS 实际出声（A7）、SDS `mapU`/`musicX` 实车受理（A6）、原车设置页双向一致（A12），以及回归冒烟。语音助手的交互形态、技能范围、默认值与已归档规格保持不变。

## 1. 实车环境与安装基线

背景与约束：

- 实车为 GWM-V3（r8a7795，1920×720，Android 9，`ro.build.type=user`，无 root/su）。
- 当前安装 `1.0.1-systemuid` 测试包：无 sharedUserId，进程 `u0_a43`，包为 debuggable，`run-as` 可用；与正式包同 dex，差异只在清单的 sharedUserId。
- 按用户 2026-11-19 决定，本次直接切换为 `sharedUserId=android.uid.system` 正式包，一次性验证全部联调项；两包只能卸载重装、不能覆盖升级。
- 切换前通过 `run-as` 备份 `databases/`、`shared_prefs/`，卸载测试包、安装正式包后恢复并核对桌面布局/偏好；失败时保留备份并回装测试包。
- 每项证据记录安装包版本、安装时间与 sharedUserId 状态。

## 2. 方向盘物理按键

Scenario: 实车按方向盘语音键（原车定义的语音键，不限定键值），自研语音助手在 0.5s 内唤起：顶部胶囊落下、对话卡出现并进入聆听（状态 waking→listening、录音开始）；`VoiceProbe` 记录命中通道（DOCK_CLICK 广播 / KeyEvent / adapter 事件 / IHardKeyService / WAKEUP_PROPERTY / MVW）与原始码值或 extras；再次按键或点关闭可退出，桌面恢复可用。若当前构建的按键通道受 system-uid 限制，安装正式包后同一行为成立。验收：A1

## 3. 抑制原车语音

Scenario: 设置页「抑制原车语音」开启后，按方向盘语音键只唤起自研胶囊与对话卡，原车语音界面不出现、不播报；关闭该开关后，同一按键恢复原车语音行为；切换即时生效，重启桌面后保持开关状态；开关默认关闭。验收：A2

## 4. 语音唤醒词

Scenario: 在实车说出当前唤醒词（以语音设置页读取的 `Settings.System` 当前值为准，默认「你好，哈弗」），原车讯飞 IVW 引擎实际识别并触发唤醒：自研胶囊与对话卡唤起并进入聆听；诊断日志记录来源通道（`com.iflytek.autofly.WAKEUP_PROPERTY` 广播或 `MvwAdapterService.onMVWWakeup` 回调）与唤醒词；唤醒失败时记录绑定状态与收到的原始事件，不影响按键唤醒。验收：A3

## 5. 原车 TTS 播报

Scenario: 一次完整问答中，TTS 引擎链首选原车 `TtsAdapterService`（`com.iflytek.cutefly.speechclient.hmi` 的 `TtsAdapterService`，AIDL `ITtsAidlService` 事务 1/4/7）；回答按句播报且车内可闻，日志记录 `adapter init ret=`、`adapter 播报(…ms)`、`onTtsInited state=`；播报中再次唤醒或按键立即打断；原车与系统 TTS 均不可用时降级为卡内提示「语音播报不可用，已改为文字显示」，回答文本完整。验收：A4

## 6. SDS 语义受理

Scenario: 「导航去天安门」由 `NavigationSkills` 组装 `focus=mapU` 语义 JSON（`slots.endLoc.ori_loc`、`startLoc=CURRENT_ORI_LOC`）交 `PlatformService.onNLPResult`；「来一首刘若英的歌」组装 `focus=music`/`musicX` 语义并触发播放；`VoiceSds` 日志记录请求 JSON 与返回 `{"status":...}`；原车地图实际发起导航、媒体实际开始播放；返回 fail 或服务不可用时按「本地直连 → 打开应用/降级提示」兜底，播报真实原因。验收：A5

## 7. 原车设置页双向一致

Scenario: 自研语音设置页写入唤醒词后，打开原车 `com.gwmv3.setting.voiceassistant` 显示同一值；在原车设置页修改唤醒词后，重新打开自研设置页显示新值；写入以 `Settings.System` 的 `def_vr_custom_wake_up_word`/`def_vr_hello_wakeup_enable` 为唯一权威，写入失败时提示且不改坏原值。验收：A6

## 8. 回归与数据保护

Scenario: 联调前后桌面启动、Dock、空调面板、控制中心、导航卡、媒体卡、越野/胎压组件行为不变；连续 3 轮语音问答后退出无残留录音；`logcat` 中 `com.janeluo.launcher` 无 FATAL/ANR；如执行过 system-uid 重装，恢复数据后桌面布局与偏好可用，测试包/正式包状态记录清楚。验收：A7

# 控制中心（下拉通知栏）重构 · 2026-11-17

> 目标：按 v6.1 UI 规范重做顶部下拉控制中心，并把车控区从「空调磁贴」改为原车车辆设置能力：
> **驾驶模式切换 / 方向盘力度 / 座椅记忆保存与切换**。
> 不读取、不展示系统通知；不复制空调内容。

## 1. 规范基线

仓库没有独立 UI 规范文档，本次以以下既有规范为准：

| 维度 | 规则 | 来源 |
|---|---|---|
| 字阶 | 16 / 18 / 22 / 28 / 34 / 40，不出现 12/13/14/15 | `Design.T_MICRO..T_RAIL` |
| 内容轴线 | 左右 50（1920 设计稿），与网格/Dock 同轴 | `GalleryView`、`Dock` |
| 面板 | 1820×自适应、圆角 28、`SurfaceDrawable(LEVEL_PANEL)` | `HvacPanelView`/`SettingsMenu` |
| 表面层级 | 面板 `LEVEL_PANEL`；滑杆卡 `LEVEL_SUBTLE`；磁贴 `chipBg`/`accentSoft(0x2E)` | `Theme` |
| 颜色 | 冰蓝 #5CA8FF（暗）/ #0B63E8（亮），ink 三级 | `Theme.accent/ink*` |
| 触控 | 全部 ≥48dp：`Ui.touch(设计px, 48)` | `Ui` |
| 动效 | 遮罩 160ms 淡入、面板 220ms 下滑；按压 0.985/0.96/0.94；无回弹/错峰 | `Design.DUR_*` |

## 2. 布局

全屏 scrim（`0x99000000`）+ 面板 @ (50, 22)，宽 1820；三列 440 / 640 / 628，列距 24。

```
┌─ 控制中心 ────────────────────────────────────────────────────────────────┐
│ 控制中心                                             [演示] [⚙] [✕]      │
│ 5:10 PM │ 11月16日 星期一   🌤 22° 多云 保定        续航 632 km · 档位 P │
├──────────────┬──────────────────────────────┬─────────────────────────────┤
│ 快捷开关     │ 声音与显示                   │ 车辆控制                    │
│ [蓝牙][Wi-Fi]│ ┌──────────────────────────┐ │ 驾驶模式  当前：标准        │
│ [静音][主题] │ │ ☀ 亮度 ────●──── 80%    │ │ [标准][运动][经济]          │
│              │ │ 🔊 音量 ──●────── 33%    │ │ 方向盘力度 当前：舒适       │
│ 快捷入口     │ └──────────────────────────┘ │ [轻便][舒适][运动]          │
│ [壁纸][编辑] │                              │ 座椅记忆            主驾     │
│ [设置][应用] │                              │ [位置1 切换][存] [位置2…] … │
└──────────────┴──────────────────────────────┴─────────────────────────────┘
```

- 面板高度由左列决定（约 561），1920×720 下底部仍留 ~137px；1280×480 按 `Ui.scale` 等比不裁切。
- 车控区不再出现空调温度/风量/除霜等内容，也不放入口；空调仍由 Dock 快捷条/空调面板承担。

## 3. 车控数据通道（实车同源）

全部来自 `AptivCarSettingFunction`，与库存 `VehicleV3ActorSetting` 的写路径一致：

| 能力 | function | 读 | 写 | 值 |
|---|---|---|---|---|
| 驾驶模式 | 57 | `getVehicleFunctionValue(57)` | `setSettingFunctionValue(57, mode)` | 0 标准 / 1 运动 / 6 经济（H6 燃油车原车文案三档） |
| 方向盘力度 | 58 | `getVehicleFunctionValue(58)` | `setSettingFunctionValue(58, mode)` | 0 舒适 / 1 运动 / 2 轻便 |
| 座椅记忆 | 155 | `getVehicleFunctionValue(155)` | `setSettingFunctionValue(155, action)` | 1/2/3 保存到位置 1/2/3；4/5/6 切换到位置 1/2/3 |
| 座椅记忆结果 | 156 | `getVehicleFunctionValue(156)` | 只读 | 1/3/5 对应位置保存成功；2/4/6 失败；7 重试 |

- 能力探测：function 155 的 state 必须为 NORMAL（64）才显示座椅记忆；否则显示「本车不支持座椅记忆」。
- `AptivFunctionClient` 原本只读轮询；本次新增 `setFunction(id, value, cb)` 写通道（worker 线程下发）。
- 写入后**不回填本地状态**，以 2s 轮询回读为准；UI 在 pending 期间 0.6 置灰，超时提示。
- 驾驶模式/方向盘力度超时 4.5s；**座椅 12s**（电机动作慢，且部分车不回显 155/156）。
  座椅超时只提示「指令已下发」，不把「没等到回显」误报成失败（2026-11-17 实车反馈）。
- 座椅切换确认：155 回显 4/5/6；少数车回显当前位置 1/2/3，同样视为切换成功。
- 演示模式（`demoActive()`）才做本地模拟确认（350ms），用于模拟器验收；实车仍走回读。
- 演示模式下 OffroadBridge 的驾驶模式初始为「越野」；切到标准/运动/经济后 `OffroadState` 同步更新。

## 4. 交互与状态

| 控件 | 激活态 | 状态文案 | 点击 |
|---|---|---|---|
| 蓝牙 | adapter 开 | 已连接（优先设备名）/ 已开启 / 已关闭 | `enable/disable`，失败跳系统蓝牙设置 |
| Wi-Fi | adapter 开 | 已连接 / 已开启 / 已关闭 | `setWifiEnabled`，失败跳系统 Wi-Fi 设置 |
| 静音 | 音量 0 | 已静音 / 音量 N% | 0 ↔ 恢复上次音量 |
| 主题 | 非自动 | 自动 · 深/浅、浅色、深色 | AUTO→浅→深→AUTO，走 `HomeActivity.setThemeMode` |
| 驾驶模式 | 当前段 | 当前：X | `setDrivingMode`，pending 0.6 |
| 方向盘力度 | 当前段 | 当前：X / 转向助力不可用 | `setEpsMode`，pending 0.6 |
| 座椅记忆 | 当前位置卡 | 切换 / 当前 / 写入中… | 主区=切换；保存=二次确认后保存 |
| 亮度 | — | N% / 系统限制提示 | 写系统亮度；失败回退窗口亮度并保留用户值 |
| 音量 | — | N% / 已静音 | 车机音量组 VG_MEDIA（见 §4.1）；无 aptiv 时回退 `STREAM_MUSIC` |

### 4.1 音量必须走车机音量组（2026-11-17 修复）

实车 v3aptiv 的音量由 CarAudioService 的音量组管理，库存 `VehicleV3Actor`
的 `getGroupVolume/setGroupVolume → AptivCarAudio → CarAudioManager.setGroupVolume`
是原桌面同源路径（`VG_MEDIA`）。普通 `AudioManager.setStreamVolume(STREAM_MUSIC)`
只改软件流音量，功放不跟随，表现为「滑杆动了但声音没变」。

- `CarVolumeClient` 优先 `AptivCarAudio` 音量组；无 aptiv/无 CarAudioManager（模拟器）回退 `STREAM_MUSIC`。
- 需要 `android.car.permission.CAR_CONTROL_AUDIO_VOLUME`（platform 签名满足）。
- 音量组范围 10s 缓存；拖动时只有索引变化才下发，避免高频 binder 写。
- 用户改完 1.5s 内不回读（`volumeHoldPct`），避免 CarAudioService 异步应用导致滑杆回弹。
- 音量组瞬时读失败时沿用上次百分比，不把流音量（车机上可能是 0/固定值）当成车机音量。

- 主题切换：`EVENT_THEME_CHANGE` 到达后**就地重建面板**（`SurfaceDrawable` 是构造期快照），不重建 Activity；滑杆值立即重新读取。
- 实时刷新：`V3_HVAC_POWER` 不再订阅（车控区无空调）；订阅 `EVENT_VEHICLE_SETTING`、`EVENT_OFFROAD_STATE`、连接/车辆/天气/时间事件。
- 亮度兜底：系统写失败时记录 `brightnessFallbackPct`，1s 同步不再用系统值把滑杆拉回；关闭重开仍保留本次值。
- 退出：X / 遮罩 / BACK 都走 `OverlayAnim.Transition.animateOut`：面板上移淡出 160ms、遮罩 120ms。

## 5. 代码落点

| 文件 | 内容 |
|---|---|
| `ui/control/ControlCenterView.java` | 新面板（从 `ui/ControlCenterView.java` 移入并重写） |
| `ui/control/CcTile.java` | 磁贴/胶囊组件（激活、置灰、CD 同步） |
| `ui/control/CcSlider.java` | 56 高滑杆（8px 轨道、18px 拖点、5% 轻触觉） |
| `ui/control/CcSegments.java` | 分段控件（驾驶模式/方向盘力度） |
| `data/VehicleSettingState.java` | 方向盘力度/座椅记忆/pending 状态 |
| `data/VehicleSettingBridge.java` | 57/58/155/156 读写、超时（座椅 12s）、演示模式 |
| `data/adapter/AptivFunctionClient.java` | 写通道、57/58/155/156 常量、CarAudioManager 音量组 |
| `data/adapter/CarVolumeClient.java` | 车机音量组优先 + STREAM_MUSIC 兜底、百分比换算/去重 |
| `data/DataHub.java` | 装配 `VehicleSettingBridge`，演示/真实源切换 |
| `data/EventConstant.java` | 新增 `EVENT_VEHICLE_SETTING = 2051` |
| `ui/HomeActivity.java` | 控制中心全屏承载 + `OverlayAnim.Transition` 退场 |
| `util/LocalStats.java` | 新增 `cc_quick/cc_driving_mode/cc_eps_steering/cc_seat_memory` |

## 6. 模拟器验收（2026-11-17，1920×720）

- 构建：`./gradlew clean :app:assembleDebug` + `:app:signDebugApk` 通过。
- 亮/暗主题：面板即时换肤（`cc_final_light.png`、`cc_final_dark.png`），无 Activity 重建。
- 车控：
  - 驾驶模式 标准/运动/经济切换，当前文案与激活段同步（`cc_drive_standard.png`）；
  - 方向盘力度 轻便/舒适/运动切换（`cc_eps_sport.png`）；
  - 座椅记忆保存位置 1 → 当前高亮（`cc_seat_saved.png`）；切换位置 2 → 当前高亮（`cc_seat_recalled.png`）。
- 亮度拖动 80%：系统写入失败时显示「系统限制：亮度仅本桌面生效」，1s 同步后仍保持 80%（`cc_brightness_fixed.png`）。
- 音量点击 80%、静音 0%：滑杆与磁贴双向同步（`cc_volume.png`、`cc_mute.png`）。
- 2026-11-17 音量/座椅修复复验：
  - 拖动音量到 68%，2s 后不回弹（模拟器无 AptivCarAudio，走 `STREAM_MUSIC` 兜底，实测 10/15）；静音 0 ↔ 恢复 67%；
  - 座椅保存位置 1：确认框 →「写入中…」→ 位置 1「当前」；`logcat` 无 FATAL。
- X / BACK 关闭正常（`cc_back.png`）。
- 1280×480：`adb shell wm size 1280x480` 下无裁切（`cc_1280.png`），已恢复 1920×720。
- `logcat` 无 FATAL/AndroidRuntime 崩溃。

## 7. 实车验证清单（待上车）

1. 数据探针确认 function 57 / 58 / 155 / 156 的 state 与值：设置入口 → 数据探针 → `rawFunctionSnapshot`。
2. 驾驶模式：P 挡下切标准/运动/经济，确认仪表模式与面板回读一致；行驶中切换是否允许由 ECU 决定，失败会 toast。
3. 方向盘力度：三档切换，确认手感/仪表提示与回读一致。
4. 座椅记忆：保存位置 1/2/3，确认 156 返回 1/3/5；切换确认 155 回显 4/5/6。**等待窗口 12s**：
   超时只提示「指令已下发」，不再误报失败；若 155 回显的是 1/2/3 当前位置也按成功处理。
   若 155 state 非 NORMAL，面板显示不支持（不伪造按钮）。
5. 音量：确认 `logcat` 出现 `cc volume: car audio group, index 0..N`（说明走 CarAudioManager VG_MEDIA），
   拖动后实际声音跟随、实体音量键变化能同步到滑杆；没有该日志时检查 `CAR_CONTROL_AUDIO_VOLUME` 权限与 aptiv 连接。
6. 亮度：确认 `Settings.System.SCREEN_BRIGHTNESS` 可写；不可写时确认窗口亮度兜底与提示。
7. 主题：大灯/时间触发 AUTO 切换时，面板保持打开并即时换肤。

## 8. 明确不做

- 不读取/展示系统通知；不扩展 NotificationListenerService。
- 不改 `SystemPanel` 的 GWM 注入链路与「系统默认/控制中心」默认值。
- 不在车控区放空调内容或空调入口；空调由 Dock/HVAC 面板负责。
- 不加入氛围灯/方向盘加热这类 `QuickTilesWidget` 本地布尔、不可回读的开关。

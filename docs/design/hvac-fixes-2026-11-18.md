# 空调实车问题修复（2026-11-18）：风向写入域 + 面板屏蔽

## 1. 风向切换不好使

### 根因（反编译实证）

`AptivCarHvacFunction.setHvacFunctionValue(19, mode)` 的字节码（javap，aptiv.core
2023-03-10 版）：

```
tableswitch 0..3:
  0 -> vendor 1   (吹面)
  1 -> vendor 2   (面+脚)
  2 -> vendor 3   (吹脚)
  3 -> vendor 4   (脚+霜)
default (4 / 7):
  valid = 0  -> 只打 "setHvacFunctionValue id: 0x13, value: N failed due to value not valid !"
              -> 不产生任何 CAN 写入
```

即 **功能 19 只接受 0..3**。4=除霜、7=自动 是标准属性 `0x15400501` 的**回读态**
（前除霜/AUTO 激活时出现），不能通过功能 19 写入。

旁证：原车 `HvacBlowerModeStateModel` 只有四个选择态
`Face / FaceFoot / Foot / FootWindow`；`VCActorKt` 的 V3 语音指令也只发 0/1/2/3。
原车 UI 根本没有「自动」「除霜」两个风向段——除霜是功能 10（前除霜按钮），
自动是功能 3（AUTO 按钮）。

本工程旧版面板与 Dock 风向都做了 6 段（含 自动 7、除霜 4），点这两段时 SDK
静默丢弃，写入确认 200ms×15 超时后回弹，表现为「切换风向不好使」。

### 修复

| 层 | 改动 |
| --- | --- |
| `HvacState` | 新增 `isAirModeWritable(mode)`：仅 0..3 |
| `HvacPanelView` | 风向分段 6 → 4：吹面 / 面+脚 / 吹脚 / 脚+霜 |
| `HvacQuickBar` | `AIR_ORDER` 收敛为 4 段；长按改为**开前除霜**（功能 10），不再写 airMode=4 |
| `HvacBridge.setAirMode` | 非 0..3 直接拒发并打日志 |
| `AptivHvacClient` | `K_AIR_MODE` 写入/expectedValue clamp 0..3 |
| `AptivHvacFunctionChannel.setAirMode` | 只允许 0..3，4/7 打 `rejected` 日志 |

回读仍接受 0..4/7：副标题可显示「除霜」「自动」，但不对应任何可点分段。
除霜请用「前除霜」chip 或 Dock 风向长按。

## 2. 开关空调/除雾没有屏蔽原车面板

### 根因

1. **hvacguard 没有随包交付**：`dist/` 只有主 APK。主桌面 targetSdk=28，写
   `Settings.System.home_widget_hvac_create` 会被 AOSP 9 SettingsProvider 抛
   `IllegalArgumentException`，所以屏蔽完全没生效。
2. **provider 的签名权限依赖安装顺序**：旧 guard 用 signature 级 `GUARD` 权限保护
   provider。Android 只在**请求方安装时**解析并授予签名权限；主 APK 先装、guard
   后装时主 APK 拿不到授权，`ContentResolver.call` 直接 SecurityException——
   即使 guard 已装也表现为屏蔽静默失效。
3. **写入后到 ECU 回调之间有空窗**：ECU 收到 HVAC 写入后置
   `FUNCTION_HVAC_HMI_DISPLAY=2`，GwmVehicle 的回调才去读 settings，存在几百 ms
   延迟；库存桌面 / 灵控球可能在这个窗口把键写回 1，3s 看门狗覆盖不到。

### 修复

**最终方案（2026-11-18，用户确认）**：主桌面 manifest 增加
`android:sharedUserId="android.uid.system"`，以 uid 1000 运行。库存灵控球
`com.gwm.dynamiclauncher`（targetSdk=28）就是用这一条直接
`Settings.System.putInt` 写 `home_widget_hvac_create`；SettingsProvider 的
restricted System 键检查先放行 system/root/shell uid，之后才看 priv-app 和
targetSdk。因此：

- `HvacWidgetBridge.ensureBlocked` 的 **direct 写入成为主路径**，不再需要 guard APK；
- 桌面保持 targetSdk=28；
- `hvacguard` 模块保留为**非 system-uid 开发构建**（模拟器/testkey）的历史兜底，
  不再随包交付。

配套改动：

- `HvacWidgetBridge.assertBurst()`：每次车控写入成功后，在 **120 / 350 / 800 /
  1600ms** 各检查一次，发现值被翻走立即补写 2（键仍是动态信号，库存/灵控球会写 1）。
- `AptivHvacClient.writeKey`：功能通道/座椅/原始属性三条写入路径成功后都调用
  `assertBurst()`。
- 失败提示区分「未安装 guard」与「guard 调用失败（签名/权限）」；探针新增
  `hvac_guard_ok`（system uid 下路径应为 `direct`）。

## 交付物

- `dist/com.janeluo.launcher-p2-2026-11-18.apk`（主桌面，platform 签名，
  `sharedUserId=android.uid.system`）——**单 APK，不再需要 guard**。

## 安装（重要：必须卸载重装一次）

`sharedUserId` 变更与旧安装包不兼容，`adb install -r` 会报
`INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`。必须先卸载：

```bash
# 1) 备份应用数据（可选；卸载会清空 h6_launcher.db / shared_prefs）
adb root
adb shell "tar -C /data/data -cf /sdcard/h6_launcher_data.tar com.janeluo.launcher"
adb pull /sdcard/h6_launcher_data.tar

# 2) 卸载旧包（必须）
adb uninstall com.janeluo.launcher

# 3) 安装新包
adb install -r dist/com.janeluo.launcher-p2-2026-11-18.apk

# 4) 恢复数据（可选；新包是 system uid，文件属主必须改回 1000）
adb shell am force-stop com.janeluo.launcher
adb push h6_launcher_data.tar /sdcard/
adb shell "tar -C /data/data -xf /sdcard/h6_launcher_data.tar"
adb shell "chown -R 1000:1000 /data/data/com.janeluo.launcher"
adb shell "restorecon -R /data/data/com.janeluo.launcher"
```

如果 ROM 拒绝从 /data 安装 `sharedUserId=system` 的应用（返回
`INSTALL_FAILED_SHARED_USER_INCOMPATIBLE` 或 `INSTALL_FAILED_INVALID_INSTALL_LOCATION`），
回退方案：把主 APK 推到 `/system/priv-app/H6Launcher/`（priv-app 也放行），或继续用
`hvacguard` 两包方案。

## 实车验证

```bash
adb install -r dist/com.janeluo.launcher-p2-2026-11-18.apk

# 确认运行 uid = 1000
adb shell ps -A | grep com.janeluo.launcher   # 或 dumpsys package 看 userId=1000

# 屏蔽值应为 2
adb shell settings get system home_widget_hvac_create

# 点 A/C、前除霜、风向、风量：不应再弹 com.gwmv3.vehicle/.screen.hvac.HvacActivity
# 风向点 吹面/面+脚/吹脚/脚+霜 四段应逐段生效（不再有自动/除霜段）

# 日志
adb logcat | grep -E "hvac widget create|hvac direct write|aptiv fn air mode|not writable"
```

期望日志：

```
HvacGuard: assert -> value=2 ok=true
H6Launcher: hvac widget create=2 (guard)
aptiv fn air mode -> 2 (set 19, ok=true)
aptiv hvac ...M2...            # 回读 M 段 = 2
```

若点风向四段仍无变化，抓 `aptiv fn air mode -> x` 与 `aptiv hvac` 的 `M` 段：
- 有 `-> x` 但 M 段不变：ECU 未接受，检查功能通道是否 ready、是否被
  `setHvacFunctionValue` 的 600ms 节流合并（连续快点时隔 600ms 再试一次）。
- 没有 `-> x`：写入在 Bridge 层被拒（值不在 0..3）或功能通道未就绪。

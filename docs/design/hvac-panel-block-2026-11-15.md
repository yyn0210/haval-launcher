# 原车空调面板屏蔽（2026-11-15 架构修正）

## 症状

本版点任意空调按钮（风量 / 温度 / 内外循环 / 风向 / A/C / 除霜）都会弹出原车
`com.gwmv3.vehicle/.screen.hvac.HvacActivity`，遮住桌面空调面板。

## 根因（两层）

1. **`home_widget_hvac_create` 是动态信号，不是静态能力位。**
   - 库存 `com.gwmv3.launcher` 的 `HvacWidget.onPause/onStop` 写 `1`，
     `HomeActivity.updateHvacShowingState(-1)` 写 `0`；
   - 灵控球 `SceneManagerV3V3E.closeHvacWindow()` 写 `1`。
   它们会在自己不可见时随时把 `2` 覆盖掉，**一次性 `adb settings put ... 2` 无法长期生效**。
2. **主桌面 targetSdk=28 写不了这个键。**
   AOSP 9 `SettingsProvider.enforceRestrictedSystemSettingsMutationForCallingPackage`
   对未知 System 键：system/shell/root/priv-app 放行；其他应用
   `targetSdk > 22` 抛 `IllegalArgumentException("You cannot keep your settings in the
   secure settings.")`。platform 签名 + `WRITE_SECURE_SETTINGS` 只跳过 appops 检查，
   **不能**绕过 targetSdk 规则。因此 `HomeActivity.onResume` 的写入一直是失败的，
   旧版只是 settings 里恰好还留着一次 adb 写入的 `2`。

## 修复架构

```
主桌面 (targetSdk 28)                     hvacguard (targetSdk 22, platform 签名)
  HvacWidgetBridge.ensureBlocked  ──call──▶ ContentProvider.assert
    │ 1. 直接写 (priv-app 形态)                └─ Settings.System.putInt(key, 2)
    │ 2. 失败 → guard provider                      targetSdk<=22 只告警，写入成功
    └─ 读回校验，日志 (direct/guard/failed)
  ▲
  ├─ HomeActivity.onResume 启动 3s 看门狗（失败 15s 退避）
  └─ AptivHvacClient.writeKey 在每次 ECU 下发前再断言一次
```

- 新增模块 `:hvacguard`，包名 `com.janeluo.launcher.hvacguard`，**targetSdk 22**，
  与主 APK 同一把 platform 钥匙签名。
- `ContentProvider` authority `com.janeluo.launcher.hvacguard`，受 signature 级
  `com.janeluo.launcher.hvacguard.permission.GUARD` 保护；方法 `assert/release/get`。
- 导出的 receiver 只支持 `ACTION_ASSERT`/`ACTION_GET`，**不暴露 release(1)**。
- 主 APK manifest 声明 `com.janeluo.launcher.hvacguard.permission.GUARD`。
- `release(1)` 只在设置菜单「切换回灵控球」时调用，其他任何地方都不写 `1`。

## 安装

1. 先装 `hvacguard-debug.apk`（无桌面图标，装完即可）。
2. 再装主 APK（覆盖升级）。
3. 打开桌面后，`AptivHvacClient.writeKey` / 看门狗会自动把键断言为 `2`。

> 2026-11-18 修正：provider 已改为「包名 + 同签名」校验，不再依赖 signature 权限的
> 安装时授予，**主 APK / guard 安装顺序不再重要**（旧版先装主 APK 后装 guard 会导致
> 权限未授予、call 直接 SecurityException）。同时新增车控写入后的断言脉冲，详见
> `docs/design/hvac-fixes-2026-11-18.md`。
>
> **2026-11-18 最终方案**：主桌面改为 `android:sharedUserId="android.uid.system"`
> （与库存灵控球一致），direct 写入直接生效，**guard APK 不再随包交付**，仅作为
> 非 system-uid 开发构建的兜底。升级必须卸载重装，详见
> `docs/design/hvac-fixes-2026-11-18.md`。

## 验证

```bash
# 当前值（应为 2）
adb shell settings get system home_widget_hvac_create

# 手动触发一次守卫（诊断）
adb shell am broadcast -a com.janeluo.launcher.hvacguard.ACTION_ASSERT \
  -n com.janeluo.launcher.hvacguard/.HvacGuardReceiver

# 日志
adb logcat | grep -E "HvacGuard|hvac widget create|hvac direct write"
```

期望日志：

```
H6Launcher: hvac direct write 2 failed: ... (targetSdk=28 预期失败)
HvacGuard: assert -> value=2 ok=true
H6Launcher: hvac widget create=2 (guard)
```

设置 → 数据探针可查看 `home_widget_hvac_create`、`hvac_guard_installed`、
`hvac_guard_path`、`hvac_guard_last_value`。

模拟器（API28 dev-keys）已验证：guard 广播把 `1` 写成 `2`；主桌面 direct 写入
抛 SecurityException 后自动走 guard，日志 `hvac widget create=2 (guard)`。

## 兜底（若 4038 的 SettingsProvider 被 GWM 改动更强）

按顺序尝试：

1. **appops**：`adb shell appops set com.janeluo.launcher.hvacguard WRITE_SETTINGS allow`
   （guard 的 targetSdk<=22 + WRITE_SETTINGS appop 仍可通过）。
2. **priv-app**：`ro.debuggable=1`，可 `adb root` + `adb remount`，把主 APK 推到
   `/system/priv-app/H6Launcher/` 后重启；priv-app 直接写不再需要 guard。
3. **本地 ADB**：通过 `aptiv.system` 开启 WiFi ADB 后，由守护逻辑走 `127.0.0.1:5555`
   的 shell 通道执行 `settings put`（需确认 `ro.adb.secure=0`）。

## 禁止回归

- 不要只靠一次性 `adb settings put system home_widget_hvac_create 2`。
- 不要只靠 `onResume` 写一次；必须每次车控写入前断言 + 前台看门狗。
- 不要写 `1`（除显式切回灵控球）。
- 不要把 guard 的 `release` 暴露给第三方 receiver。

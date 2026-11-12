# 开机直达桌面 / 默认 HOME（2026-11-09 实车反馈）

> 实车反馈：① 车机重启后没有进入简洛桌面，而是进了原车默认桌面；② 第一次进入简洛桌面时地图被带起来。
> 要求「和灵控球一致」。灵控球是 ROM 的默认 HOME，所以它开机就在前台；简洛桌面此前只是注册了
> `category.HOME`，首启弹窗点「设为默认」只是打开系统设置页，并没有真正写入首选 HOME。

## 1. 默认桌面：真正写系统首选 HOME

新增 `util/HomeSwitcher`：

- `setDefault(ctx, component)`：`PackageManager.addPreferredActivity()` 把目标组件加入 HOME 候选并设为首选，
  写完用 `resolveActivity(HOME)` **回读校验**；平台签名满足 `SET_PREFERRED_APPLICATIONS`。
- `setSelfAsDefault()`：写本桌面 + 记录 `default_home_opt_in`。即使 ROM 把该权限收窄导致写入被拒，
  也记录 opt-in —— 用户意图明确，由开机拉起兜底。
- `applyOnBoot()`：opt-in 且当前不是本桌面时重新申明（ROM 清偏好后自愈）。
- `optIn=false` 时**不做任何抢占**（点过「暂不」或「切换回灵控球」）。

入口：

| 入口 | 行为 |
|---|---|
| 首启弹窗「设为默认」 | 直接写首选 HOME → Toast「已设为默认桌面」；被拒时 Toast「已开启开机自动进入简洛桌面」 |
| 升级用户（已首启过） | 启动时补一次同样的弹窗（`default_home_asked` 只问一次） |
| 设置菜单「设为默认桌面」 | 同上，可随时手动重试 |
| 设置菜单「切换回灵控球」 | 清 opt-in + 直接写回 `com.gwm.dynamiclauncher/.ball.ball.DynamicLauncherActivity`；写失败才打开系统选择器 |
| 每次启动 | opt-in 但偏好被清 → 静默自愈一次 |

Manifest：新增 `SET_PREFERRED_APPLICATIONS`；`HomeActivity` 加 `taskAffinity=".dynamic"`，与灵控球一致，
HOME 任务独立于应用内其它 Activity。

## 2. 开机前台兜底

`BootReceiver`（BOOT_COMPLETED）在启动 `LauncherService`、初始化数据之后：

```
if (opt_in) { HomeSwitcher.applyOnBoot(); startActivity(HomeActivity, NEW_TASK|CLEAR_TOP); }
```

BOOT_COMPLETED 在系统桌面起来之后才下发，这一刀保证用户看到的是简洛桌面，
即使 ROM 忽略 PackageManager 的首选 HOME。opt-in=false 时完全不动。

## 3. 地图被带起来

排查结论：

- 应用内**没有任何**开机/启动阶段唤醒地图的代码：`wakeMap()`（高德 1001 广播）只挂在 Dock 导航键和
  导航卡点击上；`AmapMapClient` 只 `bindService` + `addSurface`。
- 反编译 `com.autonavi.amapauto` 的 `AutoSimilarWidgetService.onCreate`：不在前台时只
  `startAutoBackgroundService`（AutoBackgroundWorker），不起来 Activity。
- 因此「第一次进桌面就看到地图」是**系统层面的任务恢复**：简洛桌面不是 HOME，被当成普通应用打开，
  关机前的前台任务（高德）被系统恢复/压在它上面。成为默认 HOME 后，桌面由系统以 HOME 语义启动，
  该路径消失。
- 另加两处防御：HomeActivity 大卡（LARGE 导航）不再播放入场淡入/位移 —— 地图纹理由 SurfaceFlinger
  单独合成，首帧在缩放/位移动画中可能闪到错误位置；`taskAffinity` 与灵控球一致，HOME 任务独立。

## 4. 验证（h6_28 模拟器）

模拟器用的是 AOSP 测试 key，与工程签名（H6 平台 key）不匹配，`SET_PREFERRED_APPLICATIONS` 被拒，
因此验证了「被拒后的兜底链」，主链路需实车确认：

| 场景 | 结果 |
|---|---|
| opt_in=true，系统默认桌面=NexusLauncher，重启 | `mResumedActivity=com.janeluo.launcher/.ui.HomeActivity` ✅ 开机拉起生效 |
| opt_in=false，重启 | `mResumedActivity=NexusLauncherActivity` ✅ 不抢占 |
| 设置「切换回灵控球」 | opt_in=false，写偏好被拒 → 打开系统默认桌面设置（兜底） |
| 首启/升级弹窗「设为默认」 | 已记录 opt_in；已是默认桌面时直接返回成功 |
| `./gradlew signDebugApk` | BUILD SUCCESSFUL，安装后无 FATAL |

## 5. 实车核对清单

1. 首启弹窗点「设为默认」（或设置菜单「设为默认桌面」）→ 应提示「已设为默认桌面」；
   按 HOME 键应回到简洛桌面。
2. 重启车机 → 直接落在简洛桌面。
3. 若仍落在原桌面，抓：
   - `adb shell dumpsys package | grep -A10 "Preferred Activities User 0"`（看 MAIN/HOME 首选组件）
   - `adb logcat -d | grep H6Launcher`（看 `setDefaultHome` / `addPreferredActivity denied`）
   - `adb shell dumpsys activity activities | grep mResumedActivity`
4. 若「进桌面带起地图」仍出现，抓 `adb logcat -b events | grep -E "am_(create_activity|resume_activity|proc_start)"`
   定位是谁拉起的（预期是系统恢复任务，而非本桌面）。

---
generated_from_state_version: 8
---

# 验证

## 当前结果

- 结果: **已归档**
- 验证情况: **已完成检查，验证结果已确认**
- 目标周期: 1
- 迭代: 1
- 验证器尝试次数: 1
- 完成时间: 2026-11-28T06:40:23.071Z
- 摘要: 独立复核了 brief/完整 spec、8 个改动/新增文件（DockPullupWindow/DockBarView/Dock/HvacPanelHost/HvacPanelView/HvacQuickBar/LauncherService/DataHub/EventConstant/SettingsCategories/HomeActivity），并在 emulator-5554（已确认安装的是与最终源码一致的 debug 构建，APK md5 与 app/build/outputs/apk/debug 一致，最新源码 13:59:53 之后 13:59:58 构建）逐项实测：24px 热区/48px 阈值/30px 短滑/横滑/热区以上起手、96px Dock 与无遮罩、10.0s 自动隐藏与触控重计时/按住 13s 不隐藏/隐藏后立即重布防、5s 档位、首页/应用/设置/导航/音乐/语音动作与收浮层、空调 0.5 步进回显、面板 760×560/右48/距底16 与遮罩/BACK/去重、设置卡片置灰与重启持久化、1280×480 等比缩放与深浅主题/对比度（4.89–17.16）。所有验收项满足，判 pass；主要风险是最终候选未回装实车与侧栏区域热区的平台限制，均已在 risks 记录。

## 验收

| 编号 | 结果 | 来源 | 验收项 | 原因 |
| --- | --- | --- | --- | --- |
| A1 | passed | brief.md | A1：桌面在前台、熄屏、或总开关关闭时，底部上滑不呼出任何浮层；桌面进入后台（第三方应用前台）后，从屏幕最底部 24 设计像素区域向上滑动 ≥48 设计像素，浮出完整 Dock（左应用岛 + 右空调岛、无页码指示器）；返回桌面后浮层立即消失。 | 代码：DockPullupWindow.canOffer() 同时要求 started + dockPullupEnabled + screenOn + !homeForeground（L255-258），LauncherService.onCreate 创建并 attach、onDestroy detach；EVENT_HOME_FOREGROUND/ACTION_SCREEN_OFF/DOCK_PULLUP_SETTINGS 均走 hideEverythingNow（L228-251、L273-277）。模拟器（debug 变体，进程 uid u0_a10098）复核：Settings 前台时仅 H6DockStrip mAttrs=(0,696)(1920x24)；input swipe 900 715->640 后出现 H6DockPullup (0,624)(1920x96)，截图见底部左岛[语音/主页/导航/音乐/应用/设置]+右岛[主驾/副驾/风量/循环/风向/自动/空调]，无页码指示器；桌面前台时 strip=0 且同样手势 dock=0；熄屏（mWakefulness=Asleep）后 strip=0、亮屏后重新 added；关掉总开关后第三方应用前台上滑 dock=0；浮出态按 HOME 后 0.35s 内 dock=0、strip 不再布防（logcat dockPullup show 之后无重布防）。实车截图 _work/car_pullup2.png（系统栏可见、内容从 150 起）、_work/car_geom_map.png（高德全屏、内容贴 0 起）与代码一致。 |
| A2 | passed | brief.md | A2：在底部热区内点击、向上滑动不足 48 设计像素、或横向位移大于竖向位移时不呼出；从热区以上区域起手也不呼出；浮出 Dock 只占屏幕底部 96 设计像素高度，不显示遮罩、不改变下方应用内容。 | DockPullupWindow.onStripTouch 仅在 ACTION_MOVE 满足 dy>=Ui.px(48) 且 dy>dx 时 showDock（L379-388），热区仅高 24 设计像素（STRIP_H，mAttrs 实测 1920x24，y=696），Dock 窗口 baseParams(realW, Ui.px(96)) 全宽但只占底部 96 设计像素。模拟器实测：热区内 tap、30px 短滑、400px 横滑、从 y=600（热区以上）起手上滑均 dock=0；正常上滑后 dumpsys mFrame=[0,624][1920,720]，无遮罩窗口（窗口列表只有 strip/dock/floatingBall），其上 Settings 内容位置与亮度不变（截图 v_dock.png 与下滑前一致）。实车 _work/car_pullup2.png 下方应用内容同样未被改变或压暗。 |
| A3 | passed | brief.md | A3：浮出后默认 10 秒无操作自动收回；期间任意触控都重新计时；按住按钮不放期间不隐藏；收回后底部热区立即恢复，可再次上滑呼出；把时长改成 5 秒或 15 秒后按新值生效，重启桌面后保持。 | armIdle 读取 DataHub.dockPullupTimeoutSec()，TouchRoot.dispatchTouchEvent 对 ACTION_DOWN 取消计时、ACTION_UP/CANCEL 重新 arm，touchDown 期间 armIdle 直接返回（L561-588）。模拟器实测：show 06:14:55.758 -> idle hide 06:15:05.759（10.00s），240ms 后 strip added；show 后 5s 在 Dock 内点一下，13.7s 时 dock 仍在、6:15:33.831（点后 9.8s）才隐藏；按住（同点 13s）期间 dock 一直在、松手后 9.8s 隐藏；设置改 5 秒后 show 06:24:27.060 -> hide 06:24:32.061（5.00s）；force-stop 重启后 prefs dock_pullup_timeout_sec=5 仍在并生效。隐藏后 strip 立即重新 added（y=696），可再次上滑复现（本机共复现十余次）。 |
| A4 | passed | brief.md | A4：浮出 Dock 的应用岛可回桌面第一页、唤醒高德导航、拉起当前/上次媒体应用、进入全部应用页、进入设置页，动作执行后浮层收起；语音入口按设置页「屏幕入口」开关显示或隐藏，点击可唤起语音助手。 | barHost 六个回调先 hideDock 再执行动作（DockPullupWindow L700-736）；应用/设置经 HomeActivity.EXTRA_OPEN，onCreate/onNewIntent -> handleOpenExtra -> goHome()+showAllApps/showSettingsMenu（HomeActivity L58-63、L246-264、L1593-1600，launchMode=singleTask 已核）。模拟器逐项实测（先上滑再点岛内坐标）：主页 -> dock=0、mResumedActivity=com.janeluo.launcher/.ui.HomeActivity、日志 open launcher mode=home/open extra: home；应用 -> 全部应用页（截图 v_apps_action.png）；设置 -> 桌面设置页（截图 v_settings_action.png）；导航 -> dock=0、wakeMap 失败走既有提示分支（logcat ActivityNotFoundException -> wakeMap: amap launch intent null）；音乐 -> dock=0 并拉起 com.tencent.qqmusiccar/.TestActivity；语音入口在模拟器可见、取消隐藏/显示由 DockBarView.refreshVoiceEntry 读 VoiceConfig.screenEntry，点击后 VoiceProbe 记录 [屏幕入口]->[悬浮窗]->[录音]，dock=0。实车证据 _work/car_apps_action.png、car_settings_action.png、car_navi_action.png、car_music_action.png。 |
| A5 | passed | brief.md | A5：浮出 Dock 的空调岛可调主驾/副驾温度（0.5 步进）、风量、内外循环、风向、AUTO 与空调总开关，写入后数值/状态实时回显；空调关闭时温度/风量按桌内规则变淡且点按先上电；服务不可用时整组置灰；调节过程中浮层不隐藏。 | 浮出 Dock 内嵌同一 HvacQuickBar（DockBarView 构造内 new HvacQuickBar + setPanelOpener），写入全部走既有 HvacBridge/Aptiv 通道（writeKey 内 needsHvacOn -> ensureHvacOn 实现「关闭时点按先上电」）。模拟器实测：主驾 +（x=919,y=660）一次后 24.0°->24.5° 实时回显，同一次触控里 dock 仍存在（dock=1），半度值单行显示；面板内 A/C 开关点击后文案变「A/C 关」并回显。实车证据：_work/car_hvac_plus.png（25->25.5、系统状态栏 25.5°C 同步）、car_panel.png（风量 1/7、循环 AQS、风向 脚+霜、副驾通风真实值）、car_dark_dock.png（A/C OFF 时温度/风量按 .38 变淡、循环/空调保持）。pending 淡化与 supported=false 整组 0.30 的规则在 HvacQuickBar.render() 内未改动。 |
| A6 | passed | brief.md | A6：点浮出 Dock 的「空调」按钮，在浮层内展开完整空调面板（不切回桌面、不离开当前应用），可操作 A/C、自动、双区同步、温度、风量、风向、循环/除霜、座椅加热通风；面板为底栏上方右对齐 760×560、右侧 48、距底栏 16，与桌内一致；点面板外区域或关闭按钮只收起面板，Dock 保留并继续计时。 | showPanel 用 HvacPanelView(Context,HvacPanelHost) 建独立窗口 baseParams(realW, realH-Ui.px(96), focusable=true)（DockPullupWindow L504-534），点空调岛与面板内各入口均走 showPanel，panelVisible/panelAttached 双重去重。模拟器实测：H6DockHvacPanel mAttrs=(0,0)(1920x624)、flags 无 NOT_FOCUSABLE；截图量到面板暗区 x1112..1871（宽 760）、y48..607（高 560），右距 1920-1872=48，底距 dock 窗口顶 624-608=16；面板打开时再点「空调」仍只有 1 个面板窗口；点遮罩(400,300) 后 panel=0、dock=1；BACK 后 panel=0、dock=1（日志 close fromUser=true）；面板打开期间 dock 仍可点（二次点空调有响应）。面板内容含 A/C、自动、分区控制、双区温度、风量、风向 4 段、循环、前后除霜、座椅加热/通风（截图 v_panel.png、_work/car_panel.png），桌内 _work/car_home_panel.png 为同一面板。 |
| A7 | passed | brief.md | A7：设置页「桌面」分类新增「上滑呼出」卡片：总开关默认开启，自动隐藏时长三档为 5/10/15 秒、默认 10 秒；关闭总开关后底部上滑无响应、时长行置灰不可点；重新开启后恢复；重启桌面后两项设置保持。 | SettingsCategories.buildDesktop 新增「上滑呼出」section：toggle 标题「上滑呼出」/副标题「在应用上方从底部上滑呼出控制栏」，segments「自动隐藏」5/10/15 秒（DataHub.DOCK_PULLUP_TIMEOUTS），初始选 DataHub.dockPullupTimeoutSec()（默认 10），setSegmentsEnabled 在关闭时 alpha .4 且子项 setEnabled/setClickable(false)。模拟器实测：卡片默认开、10 秒选中（截图 v_settings5.png/v_persist3.png）；关闭后 toast「上滑呼出：已关闭」、分段置灰、点 5 秒无反应（prefs 保持 10）；此时第三方 Settings 前台上滑 strip=0、dock=0；重新开启后立即恢复布防（strip added）并可选 5 秒（prefs 写入 5、UI 变为 5 秒选中）；force-stop 重启后 prefs 仍为 enabled=true/timeout=5、页面回显 5 秒选中；验收后已恢复 10 秒/开启。实车 _work/car_settings_scrolled.png、car_toggle_on_10s.png 与 _work/emu_overscan_final.png 一致。 |
| A8 | passed | brief.md | A8：浮出 Dock 与桌内 Dock 视觉一致：岛高 80、距底 12、左右 50、圆角 28、玻璃底与图标/文字颜色随深浅主题切换；1280×480 屏等比缩放后不裁切、不超出屏幕；深色与浅色主题下文字对比度不小于 4.5:1。 | 浮出与桌内共用 DockBarView（Dock 继承它，页码走 addTrailing，setPages 在 1 页时 GONE，桌内回归截图 _work/car_home_final.png）。几何：car_pullup2.png 量到岛 y628..707（高 80、底距 12）、左缘 150（50+100 侧栏）、右缘约 1870（右距 50）；模拟器 mAttrs dock (0,624)(1920x96) 与截图同。视觉：SurfaceDrawable(LEVEL_DOCK,Ui.px(28)) 玻璃底、Theme.ink/inkSecondary 图标与文字，深色 _work/car_dark_dock.png 与浅色 car_pullup2.png 均正确切换；按 Theme 取色计算 WCAG 对比度 浅色 ink 17.16 / inkSecondary 7.90 / inkTertiary 6.46 / accent 4.89，深色 15.93/8.31/5.83/6.99，均 ≥4.5:1。1280×480：wm size 1280x480 + 进程重启后实测 strip (0,464)(1280x16)、H6DockPullup (0,416)(1280x64)，截图（物理 1920x720 上按 1.5 倍合成）两岛完整、左起 50、右止 1870 物理像素，无裁切/超屏；半度 24.5° 单行（_work/emu_half_degree.png 与本机实测）。 |

## 检查

| 检查 | 命令 | 工作目录 | 状态 | 退出码 | 耗时 |
| --- | --- | --- | --- | ---: | ---: |
| gradle assembleRelease + signReleaseApk | /c gradlew.bat :app:assembleRelease :app:signReleaseApk --offline | . | passed | 0 | 1886 ms |
| gradle verifyReleaseSignature | /c gradlew.bat :app:verifyReleaseSignature --offline | . | passed | 0 | 2170 ms |

### Builder 报告的证据

以下为 Builder 报告，不等同于 Runtime 检查凭据或独立验收结果。

- gradle-assemble-release-sign: passed — ./gradlew.bat assembleRelease signReleaseApk --offline BUILD OK（清理 app/src/debug 后重建；release APK mtime 晚于全部源码）
- release-signature-and-sharedUserId: passed — apksigner verify 证书 SHA-256 c8a2e9bc…92ab8 与车机已装包一致；aapt2 xmltree 确认 sharedUserId=android.uid.system、versionCode=10001
- car-install-and-run: passed — adb -s 192.168.43.5:5555 install -r -d 成功；system uid 1000 进程正常运行，HomeActivity 前台与 HVAC 数据读取正常
- emulator-1920x720: passed — debug 变体（去 sharedUserId）+ SYSTEM_ALERT_WINDOW；验证阈值/10s 隐藏/触控重置/面板/BACK/设置持久化、1280×480 与 overscan 100px
- 已知限制: 最终候选（清理 app/src/debug、修正几何与半度字号后）在车机掉线前未重新安装到实车；车机侧证据来自功能相同的上一版构建，最终几何方案另在模拟器以 wm overscan 100px 复现「左侧系统栏原点=100」验证（请求 x=-100、帧 0..1920、内容从 150 开始）。车机恢复后建议补一次最终构建的快速冒烟。
- 已知限制: 底部热区在左侧系统栏可见时按应用区布防（x≥100）；系统栏区域（x<100）的触摸仍由原车 systemui 处理，与「全宽热区」在行为上等价（该区域无法被 overlay 覆盖）。
- 已知限制: 上滑触发后热区窗口在本次手势 ACTION_UP 才移除（避免中途移除把余下事件交给下方应用造成误点）；Dock 已在触发瞬间滑出，二者间隔为同一手势的剩余时长。
- 已知限制: 半度温度值（如 25.5°）为保证 60px 槽位不换行会按可用宽度自动缩小字号，整数温度仍为 28px；视觉上两种状态字号略有差异。

## 阻塞项

_无。_

## 风险与跳过的工作

- 最终候选未重新安装到实车（192.168.43.5:5555 掉线）；实车 A1/A4/A5/A6 证据来自功能相同的上一版构建，最终几何改在模拟器用 wm overscan 100px 复现（logcat origin=100）。车机恢复后建议对最终 release 包补一次冒烟。
- 左侧系统栏占据的底部 x<100 区域无法接收 overlay 触摸，热区实际布防在应用区；与「全宽热区」在行为上等价（该区域由 systemui 处理），但与 spec 字面「全宽」有差异。
- 运行中改变显示尺寸不会重新采样 realSize/Ui.scale（进程内不重启时几何沿用旧值）；固定 1920×720 / 1280×480 设备不受影响。
- 主题在 Dock 可见期间切换时，DockBarView.refreshTheme + HvacQuickBar.render 会刷新玻璃底、图标与主要文字，但步进圆底等少量 chip 背景仍沿用创建时主题（与桌内 Dock 同一既有行为）。
- 半度温度（如 24.5°）为不换行会自动缩小字号，整数仍为 28px，两种状态字号略有差异（fix 后不再换行）。
- 浮出 Dock 与面板均按桌内既有语义：没有独立的「功能 7 系统总开关」按钮，空调入口按 D4 展开完整面板，A/C 总开关在面板内调整（与桌内一致）。

## 之前的迭代

| 目标周期 | 迭代 | 尝试 | 结果 | 未解决项 | 摘要 | 完成时间 |
| ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | 1 | 1 | pass | — | 独立复核了 brief/完整 spec、8 个改动/新增文件（DockPullupWindow/DockBarView/Dock/HvacPanelHost/HvacPanelView/HvacQuickBar/LauncherService/DataHub/EventConstant/SettingsCategories/HomeActivity），并在 emulator-5554（已确认安装的是与最终源码一致的 debug 构建，APK md5 与 app/build/outputs/apk/debug 一致，最新源码 13:59:53 之后 13:59:58 构建）逐项实测：24px 热区/48px 阈值/30px 短滑/横滑/热区以上起手、96px Dock 与无遮罩、10.0s 自动隐藏与触控重计时/按住 13s 不隐藏/隐藏后立即重布防、5s 档位、首页/应用/设置/导航/音乐/语音动作与收浮层、空调 0.5 步进回显、面板 760×560/右48/距底16 与遮罩/BACK/去重、设置卡片置灰与重启持久化、1280×480 等比缩放与深浅主题/对比度（4.89–17.16）。所有验收项满足，判 pass；主要风险是最终候选未回装实车与侧栏区域热区的平台限制，均已在 risks 记录。 | 2026-11-28T06:40:23.071Z |



## 结论

独立复核了 brief/完整 spec、8 个改动/新增文件（DockPullupWindow/DockBarView/Dock/HvacPanelHost/HvacPanelView/HvacQuickBar/LauncherService/DataHub/EventConstant/SettingsCategories/HomeActivity），并在 emulator-5554（已确认安装的是与最终源码一致的 debug 构建，APK md5 与 app/build/outputs/apk/debug 一致，最新源码 13:59:53 之后 13:59:58 构建）逐项实测：24px 热区/48px 阈值/30px 短滑/横滑/热区以上起手、96px Dock 与无遮罩、10.0s 自动隐藏与触控重计时/按住 13s 不隐藏/隐藏后立即重布防、5s 档位、首页/应用/设置/导航/音乐/语音动作与收浮层、空调 0.5 步进回显、面板 760×560/右48/距底16 与遮罩/BACK/去重、设置卡片置灰与重启持久化、1280×480 等比缩放与深浅主题/对比度（4.89–17.16）。所有验收项满足，判 pass；主要风险是最终候选未回装实车与侧栏区域热区的平台限制，均已在 risks 记录。

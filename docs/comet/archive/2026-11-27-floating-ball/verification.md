---
generated_from_state_version: 44
---

# 验证

## 当前结果

- 结果: **已归档**
- 验证情况: **已完成检查，验证结果已确认**
- 目标周期: 3
- 迭代: 2
- 验证器尝试次数: 1
- 完成时间: 2026-11-27T17:40:50.772Z
- 摘要: release 三项 Runtime checks 通过（assembleRelease+signReleaseApk、verifyReleaseSignature 为 platform 证书 SHA-1 27196e38…、lintRelease SUCCESSFUL），APK mtime 01:33:31 晚于全部源码（最新 VehicleBridge 01:33:23）；manifest 仍为 android.uid.system + REAL_GET_TASKS。车速 10 倍修复经 SpeedUnit 黑盒单测 20/20 与 dex 调用链核对成立（adapter 305→31）。A8 与 A1、A3–A7 源码本轮未变，沿用上一轮独立模拟器证据并做设备只读抽查，全部一致。实车离线，车速修复未实车复测。

## 验收

| 编号 | 结果 | 来源 | 验收项 | 原因 |
| --- | --- | --- | --- | --- |
| A1 | passed | brief.md | A1：总开关开启时，桌面在前台不显示悬浮球；进入任意第三方应用后悬浮球在屏幕边缘出现；返回桌面后悬浮球立即消失；屏幕熄灭时悬浮球消失，点亮后按当前顶层应用重新判定。 | 本轮未改显示链路（FloatingBallWindow mtime 00:34、HomeActivity/LauncherService 未变）；aapt2 核对新 APK manifest 仍有 sharedUserId=android.uid.system 与 REAL_GET_TASKS、SYSTEM_ALERT_WINDOW。沿用上一轮独立模拟器证据：本桌面前台 dumpsys 中 H6FloatingBall 计数=0；转到 com.android.settings/.Settings 后窗口以 APPLICATION_OVERLAY 出现；点球回桌面 logcat 17:13:37.690 click->moveTaskToFront 758、17:13:37.842 visibility=false home=true（152ms，≤200ms）；源码 topHomeState() 用 getRunningTasks(1) 组件级匹配 HOME、500ms 轮询且仅 enabled+screenOn 时运行。本轮只读抽查设备窗口仍正常。 |
| A2 | passed | brief.md | A2：悬浮球为圆形球体，默认显示车速（大数值 + `km/h`）；在设置页切换为指南针 / 海拔气压 / 车外温度后，球体分别显示方位与度数、气压与海拔、温度与 `℃`；对应数据无效时显示「—」。 | 车速 10 倍缺陷独立验证成立：SpeedUnit.adapterKmh 对 car.basic.vehicle_speed 做 round(raw/10) 再夹 0..240；将 SpeedUnit.java 复制到项目外临时目录（md5 b93e736c 与源码一致）用 javac 17 -encoding UTF-8 编译自写测试运行 20/20 通过：305→31、300→30、0→0、2400→240、9999→240、-50→0、null/abc→0、120→12；vhalKmh：305×0.1→31、30.5×1.0→33（保留原车 round(raw*1.02929+1.3) 标定）、0→0、-5→0、3000×0.1→240、100×0.1→10。release dex（01:33 APK）反汇编确认 SpeedUnit 及 adapterKmh/vhalKmh/clamp；VehicleBridge 0x023a 在车速 case 调用 adapterKmh 后写入 VehicleState.vehicle_speed，AptivFunctionClient 0x0105 先 speedRawScale（config max>300 或 raw>260 判 0.1）再调 vhalKmh。BallStyle 四样式取数与 k=球径/128 未变，上一轮截图 269°/西、1009hPa/海拔1280m、0km/h、22℃ 仍适用。305→31 成立。 |
| A3 | passed | brief.md | A3：设置页「桌面」分类提供「悬浮球」总开关与四段显示样式；关闭开关后任何场景都不显示悬浮球且样式行置灰；重新开启后恢复；重启桌面后开关、样式与吸附位置保持。 | 本轮未改 DataHub/SettingsCategories/SettingsRows（00:34/00:36）。沿用上一轮独立证据：总开关关闭后系统设置前台 dumpsys H6FloatingBall 计数=0，样式段与两个滑块 alpha≈0.38 且拖动不改 prefs（float_ball_size 仍 96、float_ball_media_width 仍 560）；重新开启立即恢复；force-stop 重启后 enabled/style/size/media/edge/y 全部保持（attach 日志 ball=152 capsule=880/720）。本轮只读抽查 prefs：enabled=true、style=1、size=152、media=880，与设置页一致。 |
| A4 | passed | brief.md | A4：点击悬浮球后回到本桌面（本应用任务置于前台），悬浮球随桌面回前台隐藏。 | 本轮未改 goHome 与点击判定（FloatingBallWindow mtime 00:34，无本轮 diff）。上一轮独立实测仍有效：球径 96、系统设置在前台时点击球心 (48,307)，logcat 出现 floatingBall click -> moveTaskToFront 758，mCurrentFocus 回到 HomeActivity，H6FloatingBall 计数=0；按压位移/时长阈值（<8dp、<400ms）代码未变。 |
| A5 | passed | brief.md | A5：悬浮球可拖动，松手后吸附到较近的左/右屏幕边缘；纵向位置保持且不被屏幕边缘或状态栏裁切；重启后位置保持。 | 吸附公式未变：ACTION_UP 用 lp+origin+halo+ballD/2 求球心，夹取用 screenW-origin-ballD-halo 与状态栏/底部 8px。上一轮独立实测（球径 96）：从右 (1872,622) 拖到左 → edge=0、y=0.86388886 不变、窗口 (-8,566)(576x112)，球左沿 0、球心 y=622=0.8639×720；从左拖回右 → (1352,566)(576x112)=1928-576。球径 152 重启后窗口 (-8,538)(896x168)（y=622-76-8）；本轮只读抽查仍为 (-8,538)(896x168)，非默认球径下夹取与持久化成立。 |
| A6 | passed | brief.md | A6：媒体播放中悬浮球展开媒体胶囊，显示播放/暂停按钮、下一首按钮、曲名与歌手；点击播放/暂停切换播放状态，点击下一首切歌；暂停或无媒体数据 5 秒后收起为圆球，恢复播放立即重新展开。 | 本轮未改 BallCapsuleView/FloatingBallWindow。上一轮独立实测：媒体窗口宽=mediaW+16、高=ballD+16：560→(576x112)、960→(976x112)、880→(896x168)、默认 720→(736x144)；暂停后 1s 仍 976x112、约 5s 后收成 112x112；右贴边镜像顺序截图为 曲名/歌手→下一首→暂停→球；播放/下一首按钮命中正常（点暂停触发 5s 收起）。本轮只读抽查 (896x168) 与 prefs 152/880 一致。 |
| A7 | passed | brief.md | A7：导航进行中悬浮球展开导航胶囊，显示转向图标、下一段距离、路名、剩余里程与预计到达；点击胶囊打开高德车机版；导航结束立即收起；导航与媒体同时活跃时显示导航胶囊。 | 本轮未改导航路径。上一轮独立实测：媒体宽度 960 时球径 96 导航窗口 736x112、球径 176 导航窗口 736x192（固定 naviW=720，加 2×8 halo），导航优先于正在播放的媒体；导航胶囊内容（转向图标/1.2km/朝阳南大街/剩余 36.8km/18:05）正常；force-stop 重启后球径 152 时导航窗口 736x168，高度随球径。点击 wakeMap 逻辑未改（capsuleListener 源码与 dex 一致）。 |
| A8 | passed | brief.md | A8：设置页「悬浮球」卡片提供「悬浮球大小」与「媒体胶囊宽度」两个滑块；拖动后圆球直径与媒体胶囊可见宽度随之变化（导航胶囊宽度不变），球心位置保持、不裁切；数值重启桌面后保持；关闭总开关时两个滑块置灰不可点。 | 本轮源码未改尺寸链路（BallView 00:34、FloatingBallWindow 00:34、SettingsSlider 00:35、DataHub 00:34、SettingsCategories/Rows 00:36，均早于本轮 01:32 的变更）；新 APK dex 仍有 windowW（IDLE?ballD:capsuleWidth()，再加 halo*2）、capsuleWidth（NAVI→naviW，否则 mediaW）、rebuildGeometry、SettingsSlider、float_ball_size/float_ball_media_width。上一轮独立实测：滑块 96/560↔176/960 两端与行尾 px、prefs 一致；默认 128/720 精确落位；几何 144x144、736x144、976x192、576x112、736x192；关闭总开关两滑块与样式段一起置灰且拖动无效；force-stop 后 152/880/edge/y 保持；窗口 896x168、球心 622 与比例一致。本轮只读抽查 prefs 152/880 与窗口 (-8,538)(896x168) 仍一致。 |

## 检查

| 检查 | 命令 | 工作目录 | 状态 | 退出码 | 耗时 |
| --- | --- | --- | --- | ---: | ---: |
| gradle assembleRelease signReleaseApk | /c gradlew.bat :app:assembleRelease :app:signReleaseApk | . | passed | 0 | 2368 ms |
| gradle verifyReleaseSignature | /c gradlew.bat :app:verifyReleaseSignature | . | passed | 0 | 2617 ms |
| gradle lintRelease | /c gradlew.bat :app:lintRelease | . | passed | 0 | 2104 ms |

### Builder 报告的证据

以下为 Builder 报告，不等同于 Runtime 检查凭据或独立验收结果。

- gradle-release-build: passed — ./gradlew :app:assembleRelease :app:signReleaseApk BUILD SUCCESSFUL；release APK mtime 01:33 晚于源码（SpeedUnit 01:31、VehicleBridge/AptivFunctionClient 01:30 左右）。
- verify-release-signature: passed — ./gradlew :app:verifyReleaseSignature 通过（platform 证书 SHA-1 27196e38…）。
- lint-release: passed — ./gradlew :app:lintRelease BUILD SUCCESSFUL；ui/ball、ui/settings、SpeedUnit 新增代码无 lint 问题。
- speed-unit-jvm-test: passed — 用 javac -encoding UTF-8 编译 SpeedUnit.java 与 TestSpeed.java 后运行：10/10 PASS（adapter 300→30、305→31、0→0、2400→240、9999→240；vhal 305×0.1→31、30.5×1→33、0→0、-1×0.1→0、3000×0.1→240）。
- emulator-slider-e2e: passed — h6_28 1920×720 临时 debug 变体：滑块 128→176、720→960、96/560 拖动，UI 值与 prefs 一致；关闭开关后置灰且拖动无效；force-stop 重启后 96/560 还原。
- emulator-window-geometry: passed — dumpsys 实测：176/720→736×192；176/960→976×192；96/560→576×112；96/导航固定 720→736×112；右沿 1928=屏宽+8 halo；左贴边 x=-8、球左沿 0。
- emulator-drag-persist: passed — 球径 96 导航胶囊态从右侧拖到左侧：edge=0、y=0.4263889，窗口 (-8,251)(736×112)，球心 y=307 与比例一致。
- 已知限制: 实车 192.168.43.5:5555 当前不可连接：车速 10 倍修复未在车上复验；adapter 键的 0.1km/h 单位由用户实测（30 多→300 多）推断，若不同固件改为 km/h 会少读 10 倍。已加 2s 节流日志 `vehicle adapter speed raw=… -> …km/h`，连车后可用 logcat 确认 raw 305→31。
- 已知限制: Aptiv 通道的 0.1 量纲判定依赖 CarPropertyConfig.max>300 或单次 raw>260；配置不可用且车速始终 <26km/h 时会暂按 km/h（旧行为），出现高速样本后自动纠正并缓存。
- 已知限制: 模拟器无真实 VHAL/adapter，车速仅能验证演示值 0 与纯 Java 换算；实车四样式/媒体/导航数据沿用上一轮实车证据。
- 已知限制: 尺寸滑块与窗口重建只在模拟器验证；实车 100px 侧栏 origin、熄屏/亮屏、导航点击 wakeMap 未复测。
- 已知限制: 导航胶囊宽度按需求固定 720，不随媒体宽度设置变化；内容缩放系数限制在 0.85–1.4。
- 已知限制: 1920×720 设置页中悬浮球卡片位于第二屏，需滚动或 DPAD 才能看到滑块；模拟器触摸纵向滚动未响应，采用 DPAD 验证。

## 阻塞项

_无。_

## 风险与跳过的工作

- 实车 192.168.43.5:5555 离线：车速修复未实车复测；adapter car.basic.vehicle_speed 为 0.1km/h 的量纲依据用户实测反推（305≈30.5km/h），若某车型 adapter 直接上报 km/h 会被低估 10 倍，需实车日志 raw→kmh 抽样确认。
- VHAL 量纲判定在 CarPropertyConfig 不可读且 raw≤260 时按 km/h 处理，若该车 VHAL 为 0.1 单位且低速，仍可能短时显示 10 倍；已有 rawScale 日志可在实车核对。
- 模拟器安装的是上一轮 debug 变体（host 00:40，不含本轮车速修复），本轮 release 仅做签名/时间/dex 核对与 javac 单测，未在设备运行 release；演示车速为 0，无法在模拟器观察 305→31。
- 导航胶囊宽度按需求固定 720，不随媒体宽度设置；内容缩放系数限制在 0.85–1.4。
- 设置页悬浮球卡片位于第二屏，模拟器触摸纵向滚动不灵，需 DPAD；已知非阻断。

## 之前的迭代

| 目标周期 | 迭代 | 尝试 | 结果 | 未解决项 | 摘要 | 完成时间 |
| ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | 1 | 1 | recovery | — | Observed implementation write before .tmp-verifier-start-floating.json | 2026-11-24T16:47:57.997Z |
| 1 | 2 | 1 | recovery | — | Observed implementation write before .tmp-verifier-start-floating-2.json | 2026-11-24T16:51:24.902Z |
| 1 | 3 | 1 | fail | A6 | 独立复核（candidate a2813a3c，phase=verify，iteration 3/attempt 1）：A1-A5、A7 通过；A6 因媒体曲名未实现 Spec §6 要求的超长跑马灯与 26px 加粗（实现为 ellipsize END + Design.medium）判为 failed，故整体 verdict=fail。运行时检查 gradle-release-build、verify-release-signature、lint-release 均 passed（当前候选复用结果）。已在 emulator-5554 独立复现：第三方前台显示/回桌面隐藏/熄屏隐藏点亮恢复、四样式实际渲染与切换、设置开关关闭置灰且不出窗、重新开启恢复、force-stop 后开关/样式/edge/y 还原、点击球 moveTaskToFront 回桌面、左右吸附与上下边界、媒体胶囊按钮/切歌/约 5s 收起、导航胶囊内容与优先于媒体、点击导航胶囊 wakeMap 调用、退出导航切回媒体。system uid 顶包分支、实际高德打开与真实车机数据仍为未实测风险。 | 2026-11-24T17:16:52.356Z |
| 1 | 4 | 1 | pass | — | 独立复核（candidate 6e10cd27，phase=verify，iteration 4/attempt 1）：A1–A7 全部通过，A6 的跑马灯/加粗已按要求修复。已在 emulator-5554 新安装构建（lastUpdateTime 17:22:51 UTC，晚于 01:20–01:22 的代码修改）独立复现：桌面/第三方显示隐藏与熄亮屏、四样式（温度/指南针实测，气压/车速代码与上轮一致）、设置开关关闭置灰且不出窗、重新开启恢复、force-stop 后样式/edge/y 还原、点击球 moveTaskToFront 回桌面、左右吸附与顶部 32/底部 584（8px 内缩）、媒体胶囊加粗/下一首/暂停约 5s 收起、导航胶囊内容/优先于媒体/点击 wakeMap/退出导航切回媒体。Runtime 检查 gradle-release-build、verify-release-signature、lint-release 均 passed；release manifest 复核 sharedUserId=android.uid.system，app/src/debug 已删除。未修改任何项目实现或正式产物；临时 JSON 与截图均在项目外。剩余风险为实车 system uid 顶包分支、真实高德打开与真实车机数据未实测，以及若干非阻断的规范细节偏差。 | 2026-11-24T17:37:43.112Z |
| 1 | 4 | 1 | recovery | — | Observed implementation write before app/src/main/java/com/janeluo/launcher/ui/ball/BallView.java | 2026-11-24T22:50:19.765Z |
| 1 | 5 | 1 | pass | — | 独立验收（candidate 7d3d5dae，iteration 5/attempt 1，只读）：A1–A7 全部通过，verdict=pass。handoff 的三项 verification_checks 均由本人执行并 BUILD SUCCESSFUL：:app:assembleRelease+:app:signReleaseApk、:app:verifyReleaseSignature（platform 证书 SHA-256 c8a2e9bc…）、:app:lintRelease；构建对当前源码为 UP-TO-DATE（release APK mtime 06:56 晚于源码 06:51），并独立用 aapt2 复核 release manifest sharedUserId=android.uid.system 且无 debuggable，用 dexdump 反编译 release classes.dex 确认 windowW=mode?capsuleW:ballD + halo*2（行号 496）、windowX=screenW+halo-windowW 或 -halo、windowY=ballCenterY-ballD/2-halo（行号 505）、ACTION_UP ballCx/ballCy=lp.x/y+halo+ballD/2，BallView.onDraw r=diameter/2、投影 1.06r——与本轮源码/行号一致。设备侧仅做只读核查：安装包与本地 debug 构建 md5 相同；live 窗口 (-8,330,736x144) 与 prefs edge=0/y=0.55833334 精确吻合；截图量化球体暗盘约 128px、投影四向在半径 67–70px 淡出（外框半径 72，无平直裁切）；拖动截图球心落在 Builder 滑动轨迹上（偏差 1px）。胶囊左右贴边、球/胶囊圆端同心、导航胶囊内容与 A4 点击日志均复核；A2 视觉缺陷（拖动外圈缺角）已修复且未破坏其余验收项。本轮未修改任何项目源文件；临时截图/反编译产物均在 C:\Users\yangyining\AppData\Local\Temp\floating-verifier 下。剩余风险主要是实车 system-uid 顶包分支、真实数据/高德/跑马灯未实测，以及胶囊窗口透明 halo 边带对底层触摸的 8px 遮挡与字面窗口尺寸偏差。 | 2026-11-24T23:09:52.327Z |
| 1 | 5 | 1 | recovery | — | 实车验证发现悬浮球在第三方应用前台不显示：窗口短暂添加后被轮询隐藏，需修复 system-uid 显示判定 | 2026-11-26T05:30:04.642Z |
| 1 | 6 | 0 | recovery | — | Native Shape artifacts changed | 2026-11-26T08:54:44.988Z |
| 2 | 1 | 1 | recovery | — | Observed implementation write before app/src/main/java/com/janeluo/launcher/ui/ball/FloatingBallWindow.java | 2026-11-26T09:35:18.642Z |
| 2 | 2 | 1 | pass | — | verdict=pass。独立执行 handoff 三项 verification_checks：gradlew :app:assembleRelease :app:signReleaseApk（BUILD SUCCESSFUL，release APK mtime 12:32，源码无晚于该 APK 的修改）；:app:verifyReleaseSignature 通过（platform 证书 SHA-256 c8a2e9bc…）；:app:lintRelease BUILD SUCCESSFUL（仅既有非 ui/ball 报告项）。release 产物复核：aapt2 确认 sharedUserId=android.uid.system、REAL_GET_TASKS；dexdump 确认 calibrateOnce/pendingCount/const 3、0/100/300/600/1000 采样、insets 日志与窗口公式均在包内且行号与源码一致。实车只读：本地 release 与已装 /data/app/com.janeluo.launcher-…/base.apk md5 均为 c5e5db3e3748e26b7c1ca632df058719（安装时间 12:33）；Settings 顶层时侧栏 NAVIGATION_BAR 100px isReadyForDisplay=true，球 mAttrs=(-8,233) frame=[92,233][236,377]（origin=100，球左沿=100 避让侧栏）；13:23 窗口重建后 13:26 导航胶囊 mAttrs=(-8,233)(736x144) frame=[92,233][828,377]，球左沿=100；logcat 12:34–12:36 的 origin 100→0→100 稳定、无 200/无抖动。A5 的上轮永久出屏根因（首帧 0 覆盖有效 100 且无自愈、lag 帧 200）已被 3 次一致 + lp 变更重置 + 500ms 轮询自愈覆盖，实车/dex/状态机模拟一致；A1–A4/A6/A7 依据代码与实车（含本轮真实导航胶囊）/上轮证据回归通过。残余为约 1–2.5s 校准适配瞬态、右贴边首显短暂偏出、8px halo 触摸遮挡及若干未复测实车项。未修改项目内任何文件，临时证据均在 C:\Users\yangyining\AppData\Local\Temp\floating-verifier 下。 | 2026-11-27T05:30:50.933Z |
| 2 | 2 | 1 | recovery | — | Observed implementation write before app/src/main/java/com/janeluo/launcher/ui/ball/BallCapsuleView.java | 2026-11-27T05:33:18.675Z |
| 2 | 3 | 1 | pass | — | verdict=pass。独立执行 handoff 三项 verification_checks：gradlew :app:assembleRelease :app:signReleaseApk BUILD SUCCESSFUL（34 tasks up-to-date，release APK mtime 00:18 晚于源码 13:35）；:app:verifyReleaseSignature 通过（platform 证书 SHA-256 c8a2e9bc…）；:app:lintRelease BUILD SUCCESSFUL（ui/ball 无 lint 项）。release 签名 APK 的 classes.dex 反汇编确认 applyContentOrder/orderApplied/setBallSide 均在包内，早退条件、媒体与导航左右分支的 addView 顺序/边距与源码一致，FloatingBallWindow 的 configureChildren/renderData 两处调用 setBallSide。行为证据：live 模拟器 00:24 截屏显示右贴边胶囊「平凡之路/朴树（右对齐）→下一首→暂停→球」；builder 截屏量化显示右贴边文本右缘 1626 对齐文本区 1628、playPause/next 字形位于球端，左贴边恢复「暂停→下一首→文本左对齐」，导航右贴边转向图紧贴球端（字形 1730–1753）；点击暂停、下一首、约 5s 收圆球均有截屏。A1–A5、A7 其余逻辑依据本轮未改动的文件（mtime 均早于上一轮 7/7 验收）与上一轮证据回归通过。未修改项目内文件，临时证据均在 C:\Users\yangyining\AppData\Local\Temp\floating-verifier 下。 | 2026-11-27T16:29:51.242Z |
| 2 | 3 | 1 | recovery | — | 用户要求新增悬浮球大小与媒体胶囊宽度滑块设置，调整验收标准与规格 | 2026-11-27T16:30:05.535Z |
| 3 | 1 | 1 | recovery | — | 用户报告实车车速显示约 10 倍（30 多显示 300 多）：Aptiv 原始速度疑似 0.1km/h 量纲，需按 VHAL 配置换算 | 2026-11-27T17:24:22.116Z |
| 3 | 2 | 1 | pass | — | release 三项 Runtime checks 通过（assembleRelease+signReleaseApk、verifyReleaseSignature 为 platform 证书 SHA-1 27196e38…、lintRelease SUCCESSFUL），APK mtime 01:33:31 晚于全部源码（最新 VehicleBridge 01:33:23）；manifest 仍为 android.uid.system + REAL_GET_TASKS。车速 10 倍修复经 SpeedUnit 黑盒单测 20/20 与 dex 调用链核对成立（adapter 305→31）。A8 与 A1、A3–A7 源码本轮未变，沿用上一轮独立模拟器证据并做设备只读抽查，全部一致。实车离线，车速修复未实车复测。 | 2026-11-27T17:40:50.772Z |



## 结论

release 三项 Runtime checks 通过（assembleRelease+signReleaseApk、verifyReleaseSignature 为 platform 证书 SHA-1 27196e38…、lintRelease SUCCESSFUL），APK mtime 01:33:31 晚于全部源码（最新 VehicleBridge 01:33:23）；manifest 仍为 android.uid.system + REAL_GET_TASKS。车速 10 倍修复经 SpeedUnit 黑盒单测 20/20 与 dex 调用链核对成立（adapter 305→31）。A8 与 A1、A3–A7 源码本轮未变，沿用上一轮独立模拟器证据并做设备只读抽查，全部一致。实车离线，车速修复未实车复测。

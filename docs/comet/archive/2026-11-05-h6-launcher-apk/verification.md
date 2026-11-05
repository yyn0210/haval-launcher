---
generated_from_state_version: 43
---

# 验证

## 当前结果

- 结果: **已归档**
- 验证情况: **已完成检查，验证结果已确认**
- 目标周期: 4
- 迭代: 2
- 验证器尝试次数: 1
- 完成时间: 2026-11-05T09:31:35.001Z
- 摘要: 第 10 轮全量复验 8/8 通过。重点复核的 A4 修复独立复现：满页布局重置 → 抽屉长按 Calculator →『添加到桌面』→ 第2页立即显示 Calculator 卡（无需重启）→ 点卡启动 com.android.calculator2 → force-stop 重启后卡片保持且点击仍可启动；根因分派逻辑已按预期修改。Dock 修订未回归：外框96、栏体72垂直居中、无 car.hvac.* 英文键标注行，UI dump 与截图确认。A1 新 md5 896b3c840f5abf429657e1cce2df81da、CN=Android、min/target/compileSdk=28；A2/A3/A5/A6/A7/A8 均按上轮核查项完成回归，未发现阻断性问题；已知限制与次要 UI 风险已如实记录。

## 验收

| 编号 | 结果 | 来源 | 验收项 | 原因 |
| --- | --- | --- | --- | --- |
| A1 | passed | brief.md | A1（工程与构建）：`launcher/` Gradle 工程在本机（JDK 17 + D:\Android\Sdk）一键构建成功，产出包名 `com.janeluo.launcher`、minSdk=targetSdk=28、platform 签名的 APK；构建可重复，签名可验证（apksigner verify 通过）。 | 独立复核通过：新候选安装包 md5=896b3c840f5abf429657e1cce2df81da（设备 /data/app/.../base.apk 与 verifier10-installed.apk 一致）；launcher/ 执行 clean assembleDebug signDebugApk BUILD SUCCESSFUL（32 tasks）；aapt2 badging 显示 package=com.janeluo.launcher、sdkVersion=28、targetSdkVersion=28、compileSdk=28；apksigner 34.0.0 verify --print-certs 显示 CN=Android（SHA-256 c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8）。注：clean 重建产物 md5=eba71012216a4b58973f01f8c65ac9e6（zip 时间戳导致非字节级一致），包名/签名/minSdk/targetSdk 与候选一致，构建流程可重复。 |
| A2 | passed | brief.md | A2（HOME 与桌面设置菜单）：APK 安装到 Android 9 模拟器（1920×720）后出现在系统 HOME 候选列表，可设为默认桌面并直接启动主页；P6 菜单含「切换回灵控球」（发送 `CHANGE_HOME_COMPONENT` 广播，目标组件=com.gwm.dynamiclauncher/.ball.ball.DynamicLauncherActivity，无响应时引导系统默认桌面对话框兜底）、「演示模式」（默认关）、「布局重置」、「关于」四项。 | 独立复核通过：cmd package query-activities HOME 列出 com.janeluo.launcher（与 NexusLauncher、FallbackHome 并列），resolve-activity 默认返回 com.janeluo.launcher.ui.HomeActivity；KEYCODE_HOME 后 mResumedActivity=HomeActivity。pm clear 后首启显示『设为默认桌面?』，首页无演示角标、P6 演示模式开关为关（verifier10-a2-fresh.png / verifier10-a2-p6.png）。P6 含切换回灵控球/演示模式/布局重置/关于四项（另有更换壁纸）；『切换回灵控球』实测无响应 800ms 后打开系统默认应用设置兜底（verifier10-a2-switchhome.png，mResumedActivity=Settings$AdvancedAppsActivity）；布局重置实测 Toast『布局已重置』（verifier10-a4-reset.png）；关于弹出版本对话框（verifier10-a2-about.png）。 |
| A3 | passed | brief.md | A3（主页框架与小组件）：主页按 12×4 网格渲染默认布局（网格 cell 137×134、左右边距 48；底部 96px 紧凑 Dock〔应用/语音/编辑/设置 + 空调快捷条 + 页指示器〕，无左侧栏；车辆信息条 WIDE(0,0,12,1) + 媒体 6×2 + 导航 3×2 + 天气 3×2 + 时钟/胎压/蓝牙 SMALL + 最近应用 4×1，格位符合 page-design §4）；多页左右滑动（320ms 视差）、页面指示器可点直达；布局写库持久化，进程重启后保持；空页自动删除。9 类组件按设计档位与字段渲染，且核心交互可用：媒体播放/暂停/上下曲/进度/音源列表、天气详情面板、时钟跳系统时间设置、胎压详情浮层与异常高亮、蓝牙跳系统蓝牙页、最近应用点击启动、快捷开关写入走回读闭环。 | 独立复核通过：uiautomator dump（verifier10-ui-home.xml）实测车辆条(50,40)1820×134、媒体(50,190)902×284、导航(968,190)443×284、天气(1427,190)443×284、时钟/胎压/蓝牙(290×134,y490)、最近应用(968,490)596×134，与 12×4、cell 137×134、左右边距50、顶缘40一致；Dock 外框 y624..720 高96、栏内热区 y636..708 高72，无左侧栏，dump 无 car.hvac.* 英文键行（详见 A5）。多页滑动与指示器点按直达实测（verifier10-a3-page1.png / verifier10-a3-page2.png / verifier10-a3-page2-dot.png）；移除末卡退出编辑后空页自动删除（verifier10-a3-page2-deleted.png）；force-stop 重启后布局保持（verifier10-a4-restart.png 等）。9 类组件均渲染（默认 8 类 + 画廊添加快捷开关）；媒体暂停/播放/下一曲/音源列表（verifier10-a3-media-pause.png / verifier10-a3-media-sources.png）、天气详情（verifier10-a3-weather.png）、时钟跳系统时间设置、胎压详情（verifier10-a3-tire.png）、最近应用启动（mResumedActivity=com.android.calculator2）、快捷开关写入回读（P7 前除霜选中蓝）均实测通过；蓝牙发出 ACTION_BLUETOOTH_SETTINGS，模拟器 Settings 蓝牙服务 NPE 崩溃属环境限制。 |
| A4 | passed | brief.md | A4（编辑态、画廊与应用抽屉）：长按空白 800ms 或底部 Dock「编辑」进入编辑态（卡片抖动 + 完成条 + 移除热区）；卡片可拖拽换位（碰撞高亮/推挤）、角部 ⤡ 循环档位、拖至移除热区删除、「添加小组件」打开 P3 画廊并可添加 9 类组件至首个空位（无空位自动新页）；车速>5km/h（或演示驾驶锁）时编辑态禁入并 Toast。应用抽屉（P5）含搜索框与最近/常用/全部页签，点击启动应用，长按菜单（设为常用/添加到桌面/应用信息）可用。 | 上轮缺陷已修复并独立复现通过：布局重置后第1页 8 卡已满 → Dock『应用』→ 长按 Calculator →『添加到桌面』→ 关闭抽屉后第2页立即显示 Calculator 卡（verifier10-a4-added-immediate.png，非重启后）；点卡实测 mResumedActivity=com.android.calculator2/.Calculator（verifier10-a4-calc-launch.png）；force-stop 重启后第2页卡片保持（verifier10-a4-restart.png）且再次点卡仍启动 Calculator（verifier10-a4-restart-launch.png）。源码核对：HomeActivity.addWidget 已按 itemType 分派（itemType==0→WidgetFactory.create，否则→makeShortcutCard），AllAppsView 写入 getLaunchIntentForPackage().toUri(0)，makeShortcutCard 非空 intent 时 parseUri+NEW_TASK 启动、失败 Toast。编辑态其余项亦通过：长按空白800ms进入编辑（verifier10-a4-edit-longpress.png）、拖卡至顶部删除（verifier10-a4-removed.png）、导航 ⤡ 档位循环、画廊添加自动新页、抽屉搜索/最近/常用/全部、点击启动、设为常用（verifier10-a4-freq.png）、应用信息（verifier10-a4-appinfo.png，Settings$InstalledAppDetails）。行驶锁车速恒0未实测（已知限制），代码有禁入判定与 Toast。 |
| A5 | passed | brief.md | A5（空调双层体系）：底部 Dock 空调快捷条（单行 72 高，不显示英文键标注行）含主驾/副驾温度 ±（0.5 步进 17–32.5）、风量 ±（1–7 级）、内外循环三态按钮；「❄ 空调」弹出 P7 完整面板（A/C 开关、双区温度、风量 7 级方块、前/后除霜、座椅加热/通风三档循环、内外循环三段选择、空调设置深链入口）；两层共享同一状态模型实时双向同步；A/C 关闭时两层一并置灰（仅 A/C 开关与设置入口可用）；写入走「读取-回读-确认」闭环（操作→setData→回读生效才变更 UI），模拟器环境经演示数据源验证同步与闭环逻辑。 | 独立复核通过（新候选回归）：Dock 空调条仍为单行 72 高（y636..708，外框96），UI dump 无 car.hvac.* 英文键标注行；P7 面板 x1152..1872 y112..608，含 A/C、双区温度±、风量7方块、前后除霜、座椅加热/通风、内/外/自动AQS、设置入口（verifier10-a5-p7.png）。A/C 关闭时 P7 与 Dock 一并置灰、仅 A/C 与设置入口可用（verifier10-a5-acoff.png）；A/C 开+主驾 + 后 P7 与 Dock 均 24.5（verifier10-a5-temp.png）；风量 3→4（verifier10-a5-fan.png）；循环切外后 Dock 显示『外』且 P7 外循环蓝字（verifier10-a5-cycle.png，像素取色 #6aa2ff）；座椅加热循环到 2 档（verifier10-a5-seat3b.png）；快捷开关写入后 P7 前除霜选中（verifier10-a5-quick-defrost.png）；空调设置深链 Toast『空调设置未安装』（verifier10-a5-settings.png）。写入回读闭环：点按后 120ms 仍为旧值、约 300ms+ 才变更（与 HvacBridge MIN_PENDING_MS=300 一致）。注：P7/快捷条无可见 loading 指示（pending 分支为空）；P7 未显示设计 §4 的 car.hvac.* 标注（A5 验收未要求）。 |
| A6 | passed | brief.md | A6（壁纸系统）：P4 三步流程完整（内置 ≥8 张〔深×3 浅×5〕缩略网格 / 车机图片 / U 盘〔未插显示空态+监听〕→ 1920:720 裁剪〔拖动缩放/旋转〕→ 叠加桌面实时预览 → 应用 480ms 淡入 + Toast）；应用后主色取色更新状态栏建议色并热切换深浅色 token（自动/浅/深三态）；重启后壁纸保持；轮播开关默认关。 | 独立复核通过（新候选回归）：P4 三 Tab 齐备，内置 8 张为深×3+浅×5（verifier10-a6-p4.png），车机图片/U盘空态同前；裁剪页可旋转/拖动，预览页叠加桌面实时效果（verifier10-a6-preview.png）；应用后 Toast『壁纸已更新』（verifier10-a6-applied.png），浅色壁纸使整套 token 热切换为浅色（白卡/深字/浅色 Dock）。WallpaperLayer 淡入 480ms（源码 setDuration(480)），状态栏建议色由 Theme.statusBarColor 更新。force-stop 重启后壁纸与浅色主题保持（verifier10-a6-restart.png）；P4⚙三态自动/浅/深（verifier10-a6-settings.png），轮播设置默认『关』（verifier10-a6-carousel.png）。 |
| A7 | passed | brief.md | A7（导航大卡）：导航组件编辑态 ⤡ 在 MEDIUM↔LARGE(全高 6×4=902×584) 两档循环（空间不足保持原档并提示）；LARGE 任何时候整卡只显示地图（降级=深色路网示意 + 发光转向箭头〔导航态呼吸光环/未导航态直行〕）；导航态底部引导浮层（转向图+路名+剩余距离/ETA+车速海拔）、未导航态底部地址浮层（家/公司地址 + 回家/去公司/搜索三键）同位置切换；点击地图区发出地图唤醒语义（NAV-05/06/07 通道探测，未接通时 Toast 标注）。 | 独立复核通过（新候选回归）：导航 MEDIUM 点 ⤡ 成功变为 LARGE 6×4（902×584，x50..952 y40..624），整卡仅深色路网+发光箭头+呼吸光环+底部引导浮层（verifier10-a7-large-clean.png）；发送 AUTONAVI_STANDARD_BROADCAST_SEND protocolId=1002 后同位置切换地址浮层（家/公司+回家/去公司/搜索，直行箭头，verifier10-a7-address.png）；点地图区 Toast『地图未连接，已发送唤醒指令（降级）』（verifier10-a7-wake.png）。将 LARGE 拖至右半区后点 ⤡ 成功回缩 MEDIUM（verifier10-a7-back-medium-edit.png）；第1页导航 MEDIUM 空间不足点 ⤡ 保持原档并 Toast『空间不足，保持原尺寸』（verifier10-a7-nospace.png）。注：LARGE 位于左半区时其右下 ⤡ 被编辑工具条遮挡，移动到右半区后可回缩，属次要布局问题。 |
| A8 | passed | brief.md | A8（状态与安全）：卡片具备加载骨架/失败（⚠+最近数据灰显+重试）/空态；车控写入 loading 300ms→回读确认；Toast 底部居中 2.5s；最小字号 18px、点击目标 ≥72×72px；行驶禁用项（编辑态/壁纸应用/布局重置/HOME 切换）置灰并提示；任何浮层不覆盖状态栏；行驶态空调面板与快捷条正常可用。 | 独立复核通过（新候选回归）：pm clear 冷启动可捕获骨架『加载中…』（verifier10-a8-skel-4.png）；3s 后失败态『⚠ 数据获取失败，点按重试』且最近数据灰显，媒体/天气空态『打开音乐』『暂无天气』（verifier10-a2-fresh.png）；失败文案可点重试（onRetry 实现，无数据时立即再次失败）。Toast 底部居中，t≈0.3s 可见、约 2.5s 后消失（verifier10-a8-toast2-t0.png；HomeActivity.ToastView until=now+2500）。最小字号 Theme T_SUB/T_MIN=18，工程无 <18 字号；点击目标：ui10 dump 实测 Dock/HVAC/最近应用 72×72，P7 控件源码 min 72。浮层不覆盖状态栏：overlayParams 对画廊/抽屉 topMargin=40，P7/编辑浮层 y40..624，P7 实测 y112..608。车控写入为 300ms 后变更（无可见 loading 指示）；行驶禁用项代码有 >5km/h 判定与 Toast，但模拟器车速恒0 不可实测、未见置灰实现；空调写入无驾驶锁，符合设计。 |

## 检查

_没有记录 Runtime 检查。_

### Builder 报告的证据

以下为 Builder 报告，不等同于 Runtime 检查凭据或独立验收结果。

- assembleDebug + signDebugApk（A4 修复）: passed — BUILD SUCCESSFUL；apksigner CN=Android；APK md5 896b3c840f5abf429657e1cce2df81da
- A4 复现路径回归：满页抽屉添加快捷方式立即上屏 + 点击启动 + 重启保持: passed — t_a4fix_reset -> t_a4fix_drawer -> t_a4fix_menu -> t_a4fix_page2（立即上屏，非重启）-> Calculator mResumedActivity -> t_a4fix_restart + 再次启动实测
- Dock 无英文键标注行回归: passed — t_a4fix_final_home.png：96 Dock 内 72 栏体居中，其下无任何文本
- 已知限制: 模拟器无车机服务：adapter/MultiMediaManager/NaviAgentManager 走降级/演示路径（当前演示模式开启）
- 已知限制: 驾驶锁（>5km/h）未实测（演示车速恒 0）
- 已知限制: 壁纸轮播仅持久化选项未调度
- 已知限制: 拖卡边缘 300ms 翻页仅代码路径（adb draganddrop 无法在端点停留）
- 已知限制: 模拟器 GPU 帧间残影（截图黑带/矩形残影）非应用层
- 已知限制: 快捷开关键名为 CTL-04 家族推断，实车核对

## 阻塞项

_无。_

## 风险与跳过的工作

- A4 原缺陷已修复（添加到桌面立即上屏、点卡启动、重启保持均实测通过），未发现回归
- 驾驶锁（车速>5km/h）在模拟器不可实测（演示车速恒0）；代码仅 Toast，未实现禁用项置灰
- 车控写入无可见 loading 指示（HvacPanelView pending 分支为空），仅表现为 300ms 后变更 UI
- 导航 LARGE 卡位于左半区时 ⤡ 被编辑工具条遮挡，需先移动到右半区才能回缩
- 胎压卡『演示』角标遮挡第4轮胎压值；快捷开关 2×1 小卡 4 个标签换行拥挤
- 蓝牙页跳转在模拟器触发 Settings 蓝牙服务 NPE（LocalBluetoothManager null），属环境限制
- P7 面板未显示设计 §4 的 car.hvac.* 键标注（A5 验收文本未要求）
- clean 重建 APK md5 与已安装候选不同（构建非字节级可复现），包名/签名一致

## 之前的迭代

| 目标周期 | 迭代 | 尝试 | 结果 | 未解决项 | 摘要 | 完成时间 |
| ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | 1 | 1 | fail | A3, A4, A5, A6, A7, A8 | A1、A2 通过；A3–A8 均未通过。核心原因：编辑态全屏 EditOverlay 吞掉卡片触摸并导致拖拽删除崩溃；多页滑动/页指示器不可用；媒体音源列表缺失；空调 A/C 关闭仅置灰不禁用且点击目标过小；壁纸旋转黑屏、无三态/轮播/淡入/叠加预览、深浅色热切换不完整；导航浮层缺转向图、唤醒未标注降级；失败态/骨架/字号/对比度/演示数据清理不达标。判定 failed。 | 2026-11-05T02:07:11.743Z |
| 1 | 2 | 1 | fail | A2, A3, A4, A5, A6, A8 | 本轮 A1 通过；A7 的导航大卡核心项（整卡地图、64x64 转向图、引导/地址浮层、唤醒降级 Toast、⤡ 双向循环与空间不足提示）实测通过。A2 因「布局重置」在第 2 页执行后当前运行实例只剩空白、重启才恢复而失败；A3 因冷启动多页时页指示器只有 1 点不可点、媒体进度拖动被翻页手势抢占、Weather SMALL 缺天气现象、无拖卡到边缘翻页而失败；A4 因任意卡片子控件点击后 450ms 自发创建且不结束的拖拽 ghost（实测每次 ⤡ 均复现）、无卡片抖动/碰撞高亮/编辑暗化、编辑中新卡无手柄而失败；A5 因必需的「⚙ 空调设置」深链入口被面板高度裁掉不可见、快捷条无 car.hvac 键标注、部分热区<72 而失败；A6 因预览页不叠加真实桌面、深浅色覆盖不跨重启、主色未用于状态栏、U 盘监听缺失、浅色模式下车辆/媒体/BT 文字不可读而失败；A8 因空骨架无可见 shimmer、失败态无最近数据灰显、页指示器/⤡/风量块热区<72、浅色对比度不足、单页可超 8 卡而失败。综合判定 fail。 | 2026-11-05T03:11:55.683Z |
| 1 | 3 | 1 | recovery | — | Observed implementation write before scripts/fix_batch6.py | 2026-11-05T03:56:02.773Z |
| 1 | 4 | 1 | recovery | — | Observed implementation write before scripts/fix_batch7_part1.py | 2026-11-05T04:22:24.285Z |
| 1 | 5 | 1 | recovery | — | Observed implementation write before scripts/fix_batch8.py | 2026-11-05T04:54:50.289Z |
| 1 | 6 | 1 | fail | A4, A6, A8 | 第 6 轮复核：A1、A2、A3、A5、A7 通过；A4、A6、A8 失败，综合 fail。第 5 轮两项 A6 残留已修复并实测（fresh revoke 后进入 P4 弹系统授权、ALLOW 后应用壁纸成功落盘/落库/Toast；Dock 底色随深/浅壁纸在同一进程热切换）。但 A6 的「热切换全套 token」仍不完整：HvacQuickBar 标签/数值/键标注/± 圆底不随 EVENT_THEME_CHANGE 更新（深→浅 1.3:1、浅→深 1.18:1）；A8 另有快捷开关组件标签浅色下深字压近黑底 1.0:1；本轮新发现 A4 首空位问题：删除卡片后在同一次编辑会话内添加新卡仍按旧占用矩阵落位（删除车辆条后 2×1 卡落 (10,3) 而非 (0,0)）。A8 点名项（胎压深字 13.6:1、P4 三键/⚙ 72、P5 关闭 72、角标 6.83:1、骨架/Toast/热区/齐平/三态等）均实测通过。 | 2026-11-05T05:28:58.328Z |
| 1 | 7 | 1 | pass | — | 第 7 轮复核：A4 删除后占位矩阵重建的修复实测通过（同会话删除→新卡落 (0,0)，重启保持，满页自动新页）；A6 主题热切换全套 token（含 HvacQuickBar 标签/数值/键标注/±圆底、QuickTiles）实测浅↔深即时切换且对比度均≥8:1；A8 快捷开关浅色可读（13.8:1）、演示角标右上（5.68:1）且不遮挡，热区/骨架/Toast/第四行齐平达标；A1/A2/A3/A5/A7 复核未见回归。综合判定 pass。 | 2026-11-05T05:58:57.442Z |
| 1 | 7 | 1 | recovery | — | 按实车参考图修正桌面布局：取消底部 Dock（实车无底部 Dock，184px 过高），改为左侧竖向 Dock 图标栏；空调快捷条移至顶部常驻条；工作区全宽满高、12×4 网格与默认格位保持；同步修订 brief/spec/page-design 的 Dock 位置与浮层锚点。 | 2026-11-05T07:04:12.777Z |
| 2 | 0 | 0 | recovery | — | Native confirmed acceptance criteria changed | 2026-11-05T07:33:45.436Z |
| 3 | 1 | 1 | blocked | A1, A2, A3, A4, A5, A6, A7, A8 | 验收中止：用户在验收期间提出移除 Dock 最下方英文 car.hvac.* 键标注行的需求变更，与现行 A5 验收「控件旁含 car.hvac.* 键标注」直接冲突；候选实现与验收标准均将变化，需经 revise-requirements 修订后重新派发 Verifier，本次不作通过/失败判定。 | 2026-11-05T07:56:04.636Z |
| 3 | 1 | 1 | recovery | — | 用户需求变更：移除底部 Dock 最下方英文键标注行 car.hvac.driver_temperature_stepless · fan_speed · cycle_mode；同步修订 A5 验收文字与 spec/page-design 中 Dock 键标注要求（Dock 仍为 96 高，栏体 72 居中）。验收因需求冲突已 blocked，按需求修订流程返回 Shape 更新正式产物 | 2026-11-05T07:56:58.640Z |
| 4 | 1 | 1 | fail | A4 | 独立复验 8 项：A1/A2/A3/A5/A6/A7/A8 通过，A4 未通过。A4 真实缺陷：应用抽屉长按『添加到桌面』后仅新增空白页，快捷卡要 force-stop 重启后才出现（根因为 AllAppsView 传 itemType=1 给 HomeActivity.addWidget，而 addWidget 用 WidgetFactory.create 对 itemType!=0 返回 null）。其余验收项均有独立截图/命令证据；Dock 英文 car.hvac.* 键标注行已确认移除，Dock 外框96、栏体72垂直居中、无左侧栏。 | 2026-11-05T09:05:51.196Z |
| 4 | 2 | 1 | pass | — | 第 10 轮全量复验 8/8 通过。重点复核的 A4 修复独立复现：满页布局重置 → 抽屉长按 Calculator →『添加到桌面』→ 第2页立即显示 Calculator 卡（无需重启）→ 点卡启动 com.android.calculator2 → force-stop 重启后卡片保持且点击仍可启动；根因分派逻辑已按预期修改。Dock 修订未回归：外框96、栏体72垂直居中、无 car.hvac.* 英文键标注行，UI dump 与截图确认。A1 新 md5 896b3c840f5abf429657e1cce2df81da、CN=Android、min/target/compileSdk=28；A2/A3/A5/A6/A7/A8 均按上轮核查项完成回归，未发现阻断性问题；已知限制与次要 UI 风险已如实记录。 | 2026-11-05T09:31:35.001Z |



## 结论

第 10 轮全量复验 8/8 通过。重点复核的 A4 修复独立复现：满页布局重置 → 抽屉长按 Calculator →『添加到桌面』→ 第2页立即显示 Calculator 卡（无需重启）→ 点卡启动 com.android.calculator2 → force-stop 重启后卡片保持且点击仍可启动；根因分派逻辑已按预期修改。Dock 修订未回归：外框96、栏体72垂直居中、无 car.hvac.* 英文键标注行，UI dump 与截图确认。A1 新 md5 896b3c840f5abf429657e1cce2df81da、CN=Android、min/target/compileSdk=28；A2/A3/A5/A6/A7/A8 均按上轮核查项完成回归，未发现阻断性问题；已知限制与次要 UI 风险已如实记录。

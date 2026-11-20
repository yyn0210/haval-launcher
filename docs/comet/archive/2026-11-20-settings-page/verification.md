---
generated_from_state_version: 17
---

# 验证

## 当前结果

- 结果: **已归档**
- 验证情况: **已完成检查，验证结果已确认**
- 目标周期: 2
- 迭代: 3
- 验证器尝试次数: 1
- 完成时间: 2026-11-20T17:59:46.545Z
- 摘要: 第 3 轮独立只读复核：本轮唯一源码改动为 SettingsSegments 段最小宽 112→140 设计 px（mtime 01:45，晚于其余文件），32-segment-fixed.png 与 u6/32 几何对比确认「系统通知栏」由裁字变为完整显示；两段/三段控件仍右对齐、标签区按 weight 1 保留足够宽度、1920 下段轨右缘 1828 设计 px 未越过卡片右缘 1856，1280 按 Ui.scale 等比无新增越界。A1–A11 全量复查全部通过；gradle-build-sign Runtime 检查复用 passed（exitCode=0，BUILD SUCCESSFUL），AndroidManifest 与 LauncherService 相对 HEAD 无改动。

## 验收

| 编号 | 结果 | 来源 | 验收项 | 原因 |
| --- | --- | --- | --- | --- |
| A1 | passed | brief.md | A1（全屏页打开）：从 Dock 设置键（或控制中心齿轮、状态栏账户、语音「打开设置」）进入后，出现覆盖桌面内容区（`STATUS_SAFE` 以下、含 Dock）的全屏设置页：标题「设置」在左上、关闭按钮在右上、左侧 6 项分类导航、右侧当前分类内容；不再出现 380px 左下角窄弹窗。 | HomeActivity#showSettingsMenu(int) 将 SettingsPage 以 MATCH_PARENT+topMargin STATUS_SAFE 挂到 dragLayer；Dock 设置键、控制中心齿轮/设置行、状态栏账户、语音「打开设置」四个入口均调用 showSettingsMenu()；SettingsMenu.java 已删除；_work/shots/16、22 显示全屏页（左上标题、右上关闭、左侧六项导航、右侧分类内容），无 380px 左下窄弹窗。 |
| A2 | passed | brief.md | A2（分类导航）：左侧导航固定为「桌面 / 外观 / 布局 / 语音 / 诊断 / 关于」六项，各带图标与名称；当前分类以强调色胶囊高亮，点击其它分类右侧内容区立即切换，页面本身不产生横向滚动或裁切。 | SettingsPage.NAV_LABELS/NAV_ICONS 固定桌面/外观/布局/语音/诊断/关于六项及图标；paintNav 以 accentSoft 胶囊+accent 文字/图标、medium 字重高亮；点击 showDest 仅替换右侧 host，页面无横向滚动/裁切；u7@1280 内容右缘 1248<1280；05/07/12/17 覆盖各分类。 |
| A3 | passed | brief.md | A3（桌面分类）：包含「设为默认桌面」「切换回灵控球」「编辑桌面」三个动作行与「下拉通知栏」两段控件（「系统通知栏 \| 控制中心」）；点击段落后写入 `DataHub#setPullSystemPanel` 并即时更新选中态。 | buildDesktop 含「设为默认桌面/切换回灵控球/编辑桌面」三个动作行与「下拉通知栏」两段（值 1/0 写 DataHub#setPullSystemPanel(true/false)），点击后 setSelected 即时回读；32-segment-fixed.png 显示「系统通知栏\|控制中心」文字完整、右对齐、不挤压标签；21/22 显示选中态切换与重开持久化。 |
| A4 | passed | brief.md | A4（外观分类与换肤）：包含桌面主题三段落（「自动 / 浅色 / 深色」，对应 `Theme.MODE_AUTO/LIGHT/DARK`）与更换壁纸动作行；在页内切换主题后整页立即换肤，导航、卡片、文字、开关与分段控件全部使用新主题色，不停留在旧配色。 | 外观含桌面主题三段落（Theme.MODE_AUTO/LIGHT/DARK）与更换壁纸行；setThemeMode 广播 EVENT_THEME_CHANGE，onThemeChanged 重绘页面背景/关闭钮/标题/导航并重建分类（语音 rebuildForTheme）；29/30/31 显示浅→深→自动整页即时换肤，导航/卡片/文字/开关/分段无旧配色残留。 |
| A5 | passed | brief.md | A5（布局分类）：该分类只包含「重置布局」一项（动作行，副标题说明会清空自定义卡片），点击后出现原有二次确认，确认后恢复默认桌面；页内不再出现任何布局预设入口。 | buildLayout 仅装配「重置布局」一行，点击走 HomeActivity#resetLayout 的既有 GlassDialog 二次确认（24-reset-dialog.png）；页内无任何布局预设入口，applyLayoutPreset 保留未删。 |
| A6 | passed | brief.md | A6（语音页内展示）：点击「语音」分类后，右侧内容区直接展示语音助手原有全部设置项（总开关、屏幕入口、唤醒词、抑制原车语音、六条唤醒通道、识别/对话端点与模型、密钥、播报、语速、连续对话、建议词、演示/自检、语义组装与覆盖、诊断日志、恢复默认），不再弹出 560px 独立面板，滚动发生在右侧内容区。 | DEST_VOICE 在右侧内容区直接承载 VoiceSettingsPanel(ScrollView)：总开关/屏幕入口/唤醒词/抑制原车语音/6 条唤醒通道(HardKeyChannel.COUNT=6)/识别与对话端点模型/密钥/播报/语速/连续对话/建议词/演示自检/语义组装与覆盖/诊断日志/恢复默认齐全；HomeActivity 不再创建 560px 独立面板；08/10/11 显示页内滚动。 |
| A7 | passed | brief.md | A7（诊断分类与探针子页）：包含演示模式（开关）、本地统计（开关 + 查看统计 + 清空统计）、WiFi ADB 调试（行尾状态 + 一键开启）、数据探针（动作）；点开数据探针后右侧内容区显示探针并带「‹ 返回」回到诊断，关闭设置页后探针 HTTP 服务停止。 | buildDiagnostics 含演示模式开关、本地统计开关+查看统计+清空统计、WiFi ADB 行尾状态与一键开启、数据探针；openProbe 在 host 内显示「‹ 返回」+ProbePanel(embedded=true)；ProbePanel onAttached 启服务、onDetached 停服务，离开分类/关闭页面先 removeAllViews 触发 detach；18-probe-fixed.png 及 curl 200→000 证据。 |
| A8 | passed | brief.md | A8（关于页内展示）：「关于」分类在页内展示应用名、版本号与说明文字，不再弹出 `GlassDialog` 信息框。 | buildAbout 只用只读值行在页内展示应用名称、应用 ID、版本（R.string.about_version）与 about_desc 说明块，不调用 GlassDialog；17-about-fixed.png 显示四项内容完整。 |
| A9 | passed | brief.md | A9（行驶锁）：`DataHub#drivingLocked()` 为真时，切换回灵控球、编辑桌面、重置布局三行置灰 0.38 且点击给出行驶锁提示；其余行（主题、壁纸、语音、诊断、关于）保持可点。 | lockRows 仅覆盖切换回灵控球/编辑桌面/重置布局三行，refreshLocks 置 alpha=0.38；页面注册 VEHICLE_CAR_SPEED 即时刷新；锁定点击切换/编辑提示 toast_driving_lock，重置走 resetLayout 内部 toast_reset_disabled；主题/壁纸/语音/诊断/关于保持可点；19/20 为锁定与恢复截图。 |
| A10 | passed | brief.md | A10（触控与横屏适配）：所有可点行与控件行高 ≥68 设计 px 且经 `Ui.touch(..., 48)` 保证等效 ≥48dp，按压有 ripple 与 0.985 缩放反馈；1920×720 与 1280×480 下 6 个分类内容都不出现横向裁切，长内容在右侧内容区纵向滚动，滚动条不覆盖文字。 | 可点行 84 且 Ui.touch(84,48)，导航项 72 touch，分段 48 touch；行/导航 ripple+Design.press 0.985，分段 0.96 反馈；内容区右侧预留 16 使滚动条不压文字；u2@1920 内容右缘 1872、u7@1280 右缘 1248，无横向裁切；本轮 140 设计 px 随 Ui.scale 等比缩放，32 截图两段/三段仍右对齐且未越出卡片，长内容仅内容区纵向滚动。 |
| A11 | passed | brief.md | A11（关闭与清理）：右上关闭按钮与系统返回键都能关闭设置页并回到桌面，打开/关闭动画成对完成，关闭后不残留遮罩、内容视图或探针服务。 | 右上关闭钮走 home.closeOverlay()，系统返回键由 onBackPressed→closeOverlay() 关闭；OverlayAnim.in/out 成对，结束后视图从 dragLayer 移除、currentOverlay 置空、SettingsPage 反注册 EventCenter，探针 detach 停服务；22-reopen.png 重开回到「桌面」分类，关闭后 curl 000 表明探针已停。 |

## 检查

| 检查 | 命令 | 工作目录 | 状态 | 退出码 | 耗时 |
| --- | --- | --- | --- | ---: | ---: |
| gradle assembleDebug + signDebugApk | /c gradlew.bat :app:assembleDebug :app:signDebugApk --offline | . | passed | 0 | 2282 ms |

### Builder 报告的证据

以下为 Builder 报告，不等同于 Runtime 检查凭据或独立验收结果。

- gradle-assembleDebug: passed — ./gradlew assembleDebug --offline：零编译错误
- gradle-signDebugApk: passed — ./gradlew signDebugApk --offline：输出 com.janeluo.launcher-debug.apk
- apksigner-verify: passed — apksigner verify 通过；APK 清单 sharedUserId=android.uid.system
- emulator-segment-width: passed — h6_28 1920×720：桌面分类「系统通知栏 | 控制中心」两段文字完整，无裁字（32-segment-fixed.png）
- temp-emulator-patches-reverted: passed — AndroidManifest 与 LauncherService 相对 HEAD 无改动；最终 APK 重新构建并验签
- 已知限制: 分段文字按 5 个汉字留足宽度（140 设计 px）；若未来出现更长的段文案，仍需同步放宽或缩短文案。

## 阻塞项

_无。_

## 风险与跳过的工作

- 文档漂移（低）：spec §4.1 与 docs/design/page-design.md P6 仍记录分段最小宽 112，代码本轮已改为 140；功能满足「最小宽」下限且无回归，但归档前建议同步文档数值。
- 证据覆盖（低）：1280×480 仅桌面分类有直接截图（25-1280.png/u7.xml），其余五类按 Ui.scale 等比缩放的静态推导确认无横向裁切，未逐一提供 1280 截图。
- 规格数值漂移（低）：spec §2/§9 的头部高 76、上下内边距 32、入场 160+220ms 等与代码/设计文档 P6（68/28、OverlayAnim 160/180ms）不完全一致，属既有文档差异，非本轮功能回归。
- 可读性（低）：页内探针沿用既有 11–13px 密集工具排版与深色配色，与 spec §10「不出现 12–15px」字面表述不同；探针为既有独立工具页，非本轮引入。

## 之前的迭代

| 目标周期 | 迭代 | 尝试 | 结果 | 未解决项 | 摘要 | 完成时间 |
| ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | 0 | 0 | recovery | — | Native confirmed acceptance criteria changed | 2026-11-20T16:26:55.234Z |
| 2 | 1 | 1 | fail | A4 | 10/11 通过；A4 因页内切换主题后右上关闭钮仍使用旧主题配色、深/浅色下均近乎不可见而判 failed（其余分类内容、语音/探针子页、行驶锁、1280 适配与关闭清理均通过代码与 Builder 证据核实）。 | 2026-11-20T17:21:38.541Z |
| 2 | 2 | 1 | pass | — | 独立第 2 轮复核：A4 关闭钮/分类标题块换肤修复成立（EVENT_THEME_CHANGE 内 paintClose/paintTitleBlock + 整页重建），29/30/31 截图与代码交叉一致；其余 10 项全量复查未发现回归。Runtime gradle-build-sign passed(exit 0)。11/11 通过，verdict=pass。附 4 条非阻塞风险（分段首段文案截断、语音页自动换肤路径未实测、探针返回条主题边缘情况、未实车验证）。 | 2026-11-20T17:43:37.794Z |
| 2 | 2 | 1 | recovery | — | Verifier 在通过项之外发现可见瑕疵：桌面分类「下拉通知栏」首段「系统通知栏」在 1920 下被裁成「系统通知」，原因是分段最小宽 112 设计 px 扣除左右 16 内边距后容不下 5 个汉字。用户选择先修裁字再归档，因此回到 Build 只做该视觉修复（加宽分段/收内边距，不改任何设置项语义、验收标准与其它页面）。 | 2026-11-20T17:45:23.077Z |
| 2 | 3 | 1 | pass | — | 第 3 轮独立只读复核：本轮唯一源码改动为 SettingsSegments 段最小宽 112→140 设计 px（mtime 01:45，晚于其余文件），32-segment-fixed.png 与 u6/32 几何对比确认「系统通知栏」由裁字变为完整显示；两段/三段控件仍右对齐、标签区按 weight 1 保留足够宽度、1920 下段轨右缘 1828 设计 px 未越过卡片右缘 1856，1280 按 Ui.scale 等比无新增越界。A1–A11 全量复查全部通过；gradle-build-sign Runtime 检查复用 passed（exitCode=0，BUILD SUCCESSFUL），AndroidManifest 与 LauncherService 相对 HEAD 无改动。 | 2026-11-20T17:59:46.545Z |



## 结论

第 3 轮独立只读复核：本轮唯一源码改动为 SettingsSegments 段最小宽 112→140 设计 px（mtime 01:45，晚于其余文件），32-segment-fixed.png 与 u6/32 几何对比确认「系统通知栏」由裁字变为完整显示；两段/三段控件仍右对齐、标签区按 weight 1 保留足够宽度、1920 下段轨右缘 1828 设计 px 未越过卡片右缘 1856，1280 按 Ui.scale 等比无新增越界。A1–A11 全量复查全部通过；gradle-build-sign Runtime 检查复用 passed（exitCode=0，BUILD SUCCESSFUL），AndroidManifest 与 LauncherService 相对 HEAD 无改动。

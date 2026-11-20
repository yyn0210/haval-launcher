# 目标

把桌面设置从「左下角 380px 窄弹窗 + 长条滚动」重构为**参考鸿蒙座舱设置的全屏设置页**：左侧一级分类导航，右侧按分组卡片铺开内容，当前值用内联开关/分段控件直接呈现，二级内容（语音助手、数据探针）在页内切换而不是再叠一层浮窗。

现状痛点（`SettingsMenu.java` + `HomeActivity#showSettingsMenu`）：14 个设置项平铺成一列，塞进 380px 宽、最大高度「屏幕高 − 120 − 状态栏」的 ScrollView 里；条目越多越要小窗里反复滚动，改一个值还要点开一层 `GlassDialog` 菜单，行高 68 的设计在 1920×720 横屏上留白与信息密度都不合适。

目标形态（1920×720 横屏基准，沿用 `Ui.px` 等比缩放到 1280×480）：

- 全屏页覆盖桌面内容区（状态栏以下，含 Dock 区域），标题「设置」+ 右上关闭，左缘 `48` 内容轴线与网格/Dock 同轴；
- 左侧 `320` 宽分类导航：桌面 / 外观 / 布局 / 语音 / 诊断 / 关于，选中项强调色胶囊；
- 右侧内容区：分类标题 + 分组卡片（圆角 24），行高 84、标签 22、副标题 16，尾部为自绘开关或内联分段控件；
- 语音助手、数据探针在右侧内容区直接展开（数据探针带「‹ 返回」回诊断），不再弹 560px 独立面板；
- 主题切换后整页立即换肤；行驶锁只置灰「切换回灵控球 / 编辑桌面 / 重置布局」。

# 范围

- 单 change、单 APK：仍是 `com.janeluo.launcher` 内的桌面浮层，不新建独立设置 App 或 Activity。
- 信息架构：把现有 13 项按 6 个分类重新编排，交互能力（默认桌面、灵控球切换、编辑、下拉面板来源、主题、壁纸、重置布局、本地统计、演示模式、WiFi ADB、数据探针、语音助手、关于）全部保留，不新增设置能力；布局预设不再提供设置入口（用户决定）。
- 控件化：可枚举值改成内联分段控件（主题 3 段、下拉通知栏 2 段），布尔值改成本页自绘胶囊开关，动作类保持行内点击 + 尾部状态/箭头。
- 二级内容：语音助手在「语音」分类内直接展示原有全部设置项；数据探针在「诊断」分类内点开后占据右侧内容区并带返回，离开时释放视图让探针服务停止。
- 入口不变：Dock 设置键、控制中心齿轮/「设置」行、状态栏账户图标、语音「打开设置」仍调用 `HomeActivity#showSettingsMenu()`。
- 视觉基线：沿用 `Theme` 三级 ink / `accent` / `LEVEL_PANEL` / `LEVEL_SUBTLE` / `chipBg`，字阶使用 `Design.T_*`（16/18/22/28/34），动效 `Design.DUR_FAST/BASE/SLOW`，触控 `Ui.touch(设计px, 48)`。

## 目录结构

### 新建

- `app/src/main/java/com/janeluo/launcher/ui/settings/SettingsPage.java` — 全屏设置页骨架：标题/关闭、左侧分类导航、右侧内容宿主（分类页、语音页、探针页）、主题联动、行驶锁刷新、进出场动画、返回键行为。
- `app/src/main/java/com/janeluo/launcher/ui/settings/SettingsRows.java` — 共享行组件工厂：分组卡、动作行、开关行、分段行、说明行与统一度量常量（行高 84、卡圆角 24、内边距 24、插入式分隔线）。
- `app/src/main/java/com/janeluo/launcher/ui/settings/SettingsSwitch.java` — 自绘胶囊开关（56×32，`accent` 开态，160ms 过渡，整行可点，≥48dp）。
- `app/src/main/java/com/janeluo/launcher/ui/settings/SettingsSegments.java` — 内联分段控件（2–3 段，选中 `accent`/`accentInk`，段高 ≥48dp，点击回写并回读）。
- `app/src/main/java/com/janeluo/launcher/ui/settings/SettingsCategories.java` — 六个分类的内容装配：桌面、外观、布局、语音、诊断、关于，把现有设置项映射到共享行组件并绑定原有数据通道。

### 修改

- `app/src/main/java/com/janeluo/launcher/ui/HomeActivity.java` — `showSettingsMenu()` 改为承载 `SettingsPage` 全屏页（保留方法名作为唯一入口，可带初始分类）；删除 380px 窄弹窗 + ScrollView 承载与 `overlayParams` 的 `SettingsMenu` 分支；`showVoiceSettings()` / `showProbe()` 改为打开设置页对应分类/子页。
- `app/src/main/java/com/janeluo/launcher/ui/voice/VoiceSettingsPanel.java` — 新增 embedded 模式：去掉自带外框与标题、改用 `SettingsRows` 的分组卡与统一度量，`VoiceConfig`/`WakeWordSettings`/`HardKeyChannel`/`VoiceProbe` 调用逻辑不变。
- `app/src/main/java/com/janeluo/launcher/ui/probe/ProbePanel.java` — 新增 embedded 模式：隐藏自身关闭按钮、接入宿主返回回调、内边距收敛到内容区；`onAttachedToWindow` 启服务 / `onDetachedFromWindow` 停服务的生命周期不变。
- `docs/design/page-design.md` — P6「桌面设置菜单」章节改写为全屏设置页结构、分类与控件规范。

### 删除

- `app/src/main/java/com/janeluo/launcher/ui/SettingsMenu.java` — 旧 380px 设置菜单被 `SettingsPage` 取代。

### 明确不建

- 不新建独立设置 App、Activity 或路由框架 — 车机场景与现有 overlay 承载足够，新建 Activity 会引入任务栈与返回键复杂度。
- 不做搜索框、账号体系、设置项级联跳转 — 当前 6 个分类、20 余行可一屏内扫读，搜索只会增加噪音。
- 不把亮度/音量/蓝牙/Wi-Fi 搬进设置页 — 用户明确选择「仅现有设置项」，这些仍由下拉控制中心承担。
- 不新增设置持久化层 — 继续使用 `DataHub`、`Theme`、`LocalStats`、`VoiceConfig` 等既有存储。
- 不改控制中心、Dock、状态栏等其它页面的布局与行为 — 只保留它们的设置入口调用。

# 非目标

- 不改变任何设置项的底层语义与数据通道（默认 HOME 写入、灵控球还原、布局预设内容、统计口径、WiFi ADB 事务、探针导出/HTTP 服务）。
- 不重做语音助手的对话界面与唤醒逻辑，也不重做数据探针的采集内容。
- 不引入新的字体、位图图标或第三方 UI 库；图标继续用 `Icons` 线性矢量集。
- 不做横竖屏适配、不做手机/平板布局；只针对 1920×720 横屏及其 `Ui.px` 等比缩放。
- 不调整行驶锁的判定阈值与来源（仍用 `DataHub#drivingLocked`）。

# 验收示例

- A1（全屏页打开）：从 Dock 设置键（或控制中心齿轮、状态栏账户、语音「打开设置」）进入后，出现覆盖桌面内容区（`STATUS_SAFE` 以下、含 Dock）的全屏设置页：标题「设置」在左上、关闭按钮在右上、左侧 6 项分类导航、右侧当前分类内容；不再出现 380px 左下角窄弹窗。
- A2（分类导航）：左侧导航固定为「桌面 / 外观 / 布局 / 语音 / 诊断 / 关于」六项，各带图标与名称；当前分类以强调色胶囊高亮，点击其它分类右侧内容区立即切换，页面本身不产生横向滚动或裁切。
- A3（桌面分类）：包含「设为默认桌面」「切换回灵控球」「编辑桌面」三个动作行与「下拉通知栏」两段控件（「系统通知栏 | 控制中心」）；点击段落后写入 `DataHub#setPullSystemPanel` 并即时更新选中态。
- A4（外观分类与换肤）：包含桌面主题三段落（「自动 / 浅色 / 深色」，对应 `Theme.MODE_AUTO/LIGHT/DARK`）与更换壁纸动作行；在页内切换主题后整页立即换肤，导航、卡片、文字、开关与分段控件全部使用新主题色，不停留在旧配色。
- A5（布局分类）：该分类只包含「重置布局」一项（动作行，副标题说明会清空自定义卡片），点击后出现原有二次确认，确认后恢复默认桌面；页内不再出现任何布局预设入口。
- A6（语音页内展示）：点击「语音」分类后，右侧内容区直接展示语音助手原有全部设置项（总开关、屏幕入口、唤醒词、抑制原车语音、六条唤醒通道、识别/对话端点与模型、密钥、播报、语速、连续对话、建议词、演示/自检、语义组装与覆盖、诊断日志、恢复默认），不再弹出 560px 独立面板，滚动发生在右侧内容区。
- A7（诊断分类与探针子页）：包含演示模式（开关）、本地统计（开关 + 查看统计 + 清空统计）、WiFi ADB 调试（行尾状态 + 一键开启）、数据探针（动作）；点开数据探针后右侧内容区显示探针并带「‹ 返回」回到诊断，关闭设置页后探针 HTTP 服务停止。
- A8（关于页内展示）：「关于」分类在页内展示应用名、版本号与说明文字，不再弹出 `GlassDialog` 信息框。
- A9（行驶锁）：`DataHub#drivingLocked()` 为真时，切换回灵控球、编辑桌面、重置布局三行置灰 0.38 且点击给出行驶锁提示；其余行（主题、壁纸、语音、诊断、关于）保持可点。
- A10（触控与横屏适配）：所有可点行与控件行高 ≥68 设计 px 且经 `Ui.touch(..., 48)` 保证等效 ≥48dp，按压有 ripple 与 0.985 缩放反馈；1920×720 与 1280×480 下 6 个分类内容都不出现横向裁切，长内容在右侧内容区纵向滚动，滚动条不覆盖文字。
- A11（关闭与清理）：右上关闭按钮与系统返回键都能关闭设置页并回到桌面，打开/关闭动画成对完成，关闭后不残留遮罩、内容视图或探针服务。

# Constraints and invariants

- 分辨率基准 1920×720 横屏；所有尺寸经 `Ui.px` 换算，1280×480 下等比缩放不得裁切。
- 入口方法 `HomeActivity#showSettingsMenu()` 的调用方（`Dock`、`ControlCenterView`、`StatusRailWidget`、`AppSkills`）不改签名、不改调用点。
- 关闭设置页必须走 `HomeActivity#closeOverlay()` 链路，让 `currentOverlay` 与编辑态回挂逻辑保持有效。
- 设置页不得遮挡系统状态栏安全区（`topMargin = Ui.px(GridGeometry.STATUS_SAFE)`）。
- 探针页与非探针分类共用一个内容宿主，切换分类时上一个内容视图必须从窗口移除（保证 `onDetachedFromWindow` 触发停服务）。
- 现有 toast 文案、确认弹窗文案与行驶锁提示沿用既有资源键，不因改版丢失用户可感知的反馈。

# Decisions

- **页面形态**：全屏设置页（左导航 + 右内容），用户确认；不做居中大弹窗，也不保留窄弹窗。
- **内容范围**：仅收纳现有设置项，用户确认；亮度/音量/蓝牙/Wi-Fi 仍留在控制中心。布局预设按用户后续决定不进入设置页。
- **二级页面**：页内切换，用户确认；语音助手与数据探针不再各自浮窗。
- **布局预设**：设置页与布局分类都不再提供布局预设入口，布局分类只保留「重置布局」（用户 2026-11-21 决定）；`HomeActivity#applyLayoutPreset` 保留为现有公共方法，不在本 change 删除。
- **开关形态**：自绘胶囊开关取代系统 `Switch`，与 Dock/控制中心的自绘控件语法一致，避免系统控件在车机深色主题下颜色失控。
- **关闭与入口**：`showSettingsMenu()` 保留为唯一入口，内部承载新页面；`showVoiceSettings()` / `showProbe()` 改为跳转到对应分类，避免留下第二套浮窗实现。

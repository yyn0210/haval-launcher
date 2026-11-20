# H6 桌面设置页（h6-settings-page）

## 1. 能力概述

桌面（`com.janeluo.launcher`）的设置以**全屏设置页**呈现：覆盖桌面内容区（状态栏以下，含 Dock 区域），左侧一级分类导航，右侧分类内容（分组卡片 + 内联控件）。语音助手与数据探针作为页内二级内容，不再各自弹出独立浮窗。本规格描述归档后该能力的完整行为。

设计基准 **1920×720 横屏**，全部尺寸经 `Ui.px()` 换算；1280×480 车载屏等比缩放后不得裁切。

## 2. 承载与几何

- 设置页由 `HomeActivity` 作为 `currentOverlay` 挂到 `dragLayer`：`MATCH_PARENT` + `topMargin = Ui.px(GridGeometry.STATUS_SAFE)`，底部延伸到屏幕底（覆盖 Dock），不遮挡系统状态栏。
- 页面背景：`SurfaceDrawable(Theme.LEVEL_PANEL, 0)` 全幅铺满，`setClickable(true)` 吞掉穿透点击。
- 内边距：左/右 `48`、上/下 `32`（设计 px）。
- 头部：高 `76`。标题「设置」`Design.type(34, ink, light)`；右上角关闭按钮 `56×56` 圆形、底 `Theme.chipBg()`、内部 `Icons.CLOSE` 24px 描边图标；头部与主体间距 `24`。
- 主体：左侧导航宽 `320`，与右侧内容区间距 `40`；右侧内容区宽 = 屏宽 − 96 − 320 − 40（1920 下为 1464）。
- 主体高度 = 720 − 10（安全区）− 32 − 76 − 24 − 32 = 546；6 项导航（6×72 + 5×10 = 482）完整容纳，不滚动。

## 3. 左侧导航

- 固定 6 项，顺序：桌面（`Icons.HOME`）、外观（`Icons.SUN`）、布局（`Icons.APPS`）、语音（`Icons.MIC`）、诊断（`Icons.PROBE`）、关于（`Icons.INFO`）。
- 单项：高 `72`、圆角 `20`、内边距左 `18` 右 `18`，图标 26px + 间距 16 + 标签 20px；项间距 `10`。
- 选中态：底 `Theme.accentSoft(0x26)` 胶囊，图标与文字使用 `Theme.accent()`，标签字重 `Design.medium()`。
- 未选中态：透明底，图标 `inkTertiary`、文字 `inkSecondary`；按压有 ripple（`0x14FFFFFF`）与 `Design.press(row, 0.985f)`。
- 点击任一项：右侧内容区切换到该分类；不重建整个页面，导航焦点不丢失；页面本身不出现横向滚动。

## 4. 右侧内容区

- 容器为纵向 `ScrollView`，`setFillViewport(false)`、`setScrollbarFadingEnabled(false)`；内容容器右侧预留 `16` 内边距，使滚动条不覆盖文字。
- 分类头部：标题 `Design.type(28, ink, medium)`；可选副标题 `Design.label(16, inkTertiary)`，与标题间距 `6`，与首个分组间距 `20`。
- 分组：分组标签 `Design.label(16, inkTertiary)`（左内边距 4、上 20、下 10）；分组卡圆角 `24`、底 `Theme.LEVEL_SUBTLE` 表面、内边距 `8`；卡内每行圆角 `20`，行间 1px `Theme.surfaceBorder()` 分隔线（左右缩进 24）。
- 行：最小高 `84`（`Ui.touch(84, 48)`），左内边距 `24`、右内边距 `20`；主标签 `Design.body(22, ink)`；可选副标题 `Design.label(16, inkTertiary)`，与主标签间距 `2`；尾部控件与文字间距 `16`，右对齐。
- 行按压：`Design.ripple(圆角20, 0x14FFFFFF)` + `Design.press(row, 0.985f)`。

### 4.1 行控件

| 控件 | 规格 | 状态来源 |
|---|---|---|
| 动作行 | 尾部 `›`（20px, inkTertiary）或状态文字 | 点击即执行 |
| 开关行 | 自绘胶囊 56×32：轨道圆角 16，关态 `Theme.chipBg()`、开态 `Theme.accent()`；滑钮直径 26、白色、左右内缩 3；切换 160ms 过渡；整行可点 | 每次显示时从数据源读取，执行后回读 |
| 分段行 | 容器高 56、圆角 16、底 `Theme.chipBg()`、内边距 4；每段高 48、圆角 12、最小宽 112、标签 18；选中底 `Theme.accent()` + 文字 `Theme.accentInk()`，未选中文字 `inkSecondary`；切换 120ms 过渡 | 每次显示时从数据源读取，点击写入后回读 |
| 值行 | 尾部文字 `Design.label(18, inkSecondary)`，最大宽 320、最多 2 行、右对齐 | 只读展示 |

## 5. 分类内容

### 5.1 桌面

| 行 | 说明 | 行为 |
|---|---|---|
| 设为默认桌面 | 副标题「申请成为系统首选桌面」 | 关闭设置页后调用 `HomeActivity#setAsDefaultHome()` |
| 切换回灵控球 | 副标题「把首选桌面交还原车灵控球」 | 行驶锁；调用 `switchBackToLingkongqiu()` 后关闭设置页 |
| 编辑桌面 | 副标题「添加、移动、删除桌面卡片」 | 行驶锁；关闭设置页并进入编辑态（`tryEnterEdit()`） |
| 下拉通知栏 | 副标题「从顶部下拉时打开的面板」 | 2 段「系统通知栏 / 控制中心」，写 `DataHub#setPullSystemPanel(boolean)`（true=系统通知栏） |

### 5.2 外观

| 行 | 说明 | 行为 |
|---|---|---|
| 桌面主题 | 副标题「深浅色跟随大灯自动切换」 | 3 段「自动 / 浅色 / 深色」对应 `Theme.MODE_AUTO/MODE_LIGHT/MODE_DARK`，调用 `HomeActivity#setThemeMode(int)` |
| 更换壁纸 | 副标题「内置 / 本地 / U 盘」 | 关闭设置页后调用 `HomeActivity#openWallpaperPicker()` |

主题切换后整页立即换肤：页面背景、导航、卡片、文字、开关与分段控件的颜色全部按新主题重绘（见 §7）。

### 5.3 布局

| 行 | 说明 | 行为 |
|---|---|---|
| 重置布局 | 副标题「清空自定义卡片并恢复默认桌面」 | `resetLayout()`，沿用原有二次确认 |

该分类只保留「重置布局」一行，页内不提供布局预设入口；`HomeActivity#applyLayoutPreset` 保留现有实现，不改动、不删除。

### 5.4 语音

右侧内容区直接承载语音设置（原 `VoiceSettingsPanel` 的 embedded 模式），分组卡内包含且不删减原有全部设置项：

- 运行：总开关、屏幕入口；
- 唤醒：唤醒词（值行，点击选预设或自定义）、抑制原车语音；
- 唤醒通道 1–6（`HardKeyChannel.COUNT` 条，逐条开关）；
- 后端：识别端点、识别模型、对话端点、对话模型、密钥（值行，点击输入）；
- 播报：语音播报、语速、连续对话、建议词；
- 调试：演示/自检模式、语义组装、语义映射覆盖、诊断日志、清空诊断、恢复默认配置。

数据读写仍由 `VoiceConfig` / `WakeWordSettings` / `HardKeyChannel` / `VoiceProbe` 承担；滚动发生在右侧内容区。

### 5.5 诊断

| 行 | 说明 | 行为 |
|---|---|---|
| 演示模式 | 副标题「用模拟数据预览桌面」 | 开关，写 `DataHub#setDemoMode`，toast 复用 `toast_demo_on/off` |
| 本地统计 | 副标题「记录常用应用与卡片点击」 | 开关，写 `LocalStats#setEnabled` |
| 查看统计 | 值行/动作行显示当前是否开启 | `GlassDialog.info` 展示 `LocalStats#summary` |
| 清空统计 | 副标题「清除本地统计记录」 | `LocalStats#clear` + toast |
| WiFi ADB 调试 | 副标题「让 adbd 监听 5555，便于无线调试」，行尾状态「已开启 / 一键开启 / 不可用」 | 调用现有 `enableWifiAdb()` 流程（`AdbWifiClient`） |
| 数据探针 | 副标题「实车联调快照、事件日志与手机下载」 | 打开页内探针子页（§6） |

### 5.6 关于

单张分组卡，页内展示、不弹对话框：

- 应用名称：值 `com.janeluo.launcher`；
- 版本：值取 `R.string.about_version`；
- 说明：`R.string.about_desc` 以说明块（16px, inkTertiary, 行距 4）排在卡片下方。

## 6. 二级内容宿主

- 右侧内容区为 `FrameLayout` 宿主，同一时刻只挂一个内容视图；切换分类或子页时先把旧视图 `removeView`（触发 `onDetachedFromWindow`）再挂新视图。
- **语音**：宿主内为 `VoiceSettingsPanel(embedded=true)`，自带滚动占满内容区。
- **数据探针**：宿主内先渲染返回条（高 56：`‹` + 「返回」，点击回「诊断」；标题「数据探针」`Design.label(18, ink)`），其下为 `ProbePanel(embedded=true)` 填满剩余高度；探针在 `onAttachedToWindow` 启动 HTTP 服务、`onDetachedFromWindow` 停止，行为同改造前。
- 离开探针子页、切换分类或关闭设置页，都必须让探针视图离开窗口，使服务停止；不保留后台悬空视图。

## 7. 主题联动

- 设置页在 `onAttachedToWindow` 注册 `EventCenter`，`onDetachedFromWindow` 反注册。
- 收到 `EventConstant.EVENT_THEME_CHANGE` 时：更新页面背景与头部颜色；若当前是内置分类（桌面/外观/布局/诊断/关于），就地重建该分类内容以应用新配色，并保持当前分类选中；若当前是语音或探针子页，只更新页面骨架配色，不重建子页（避免丢失输入/滚动状态）。
- 亮色主题下所有颜色走 `Theme` 的亮色分支，不出现深色残留（卡片、分隔线、开关轨道、分段容器）。

## 8. 行驶锁

- 注册 `EventConstant.VEHICLE_CAR_SPEED`，车速事件到达时刷新锁定态。
- 锁定行：切换回灵控球、编辑桌面、重置布局，`alpha = 0.38`。
- 点击锁定行：切换回灵控球 / 编辑桌面 提示 `R.string.toast_driving_lock`；重置布局沿用 `resetLayout` 内部检查，提示 `R.string.toast_reset_disabled`。
- 其余行（主题、壁纸、语音、诊断、关于）行驶中保持可用。

## 9. 入口、动效与关闭

- 唯一入口 `HomeActivity#showSettingsMenu()`：先 `closeOverlayNow()`，创建 `SettingsPage` 作为 `currentOverlay`，默认分类「桌面」；可带初始分类参数供 `showVoiceSettings()` / `showProbe()` 复用。
- 既有调用方（`Dock` 设置键、`ControlCenterView` 齿轮与「设置」行、`StatusRailWidget` 账户图标、`AppSkills` 语音指令）不改调用方式。
- 入场：页面 alpha 0→1（160ms）+ 纵向位移 20→0（220ms，`Design.easeOut`）；出场：alpha 1→0（160ms）+ 位移 0→12。
- 关闭：右上关闭按钮、系统返回键（由 `HomeActivity#onBackPressed` 关闭 `currentOverlay`）都走 `closeOverlay()`；关闭后 `currentOverlay` 置空、视图从 `dragLayer` 移除，编辑态回挂逻辑（`closeOverlay` 内的 `pulseLastAdded`）保持有效。
- 页面内不出现遮罩层压暗桌面：设置页本身是全幅不透明面板。

## 10. 触控与可读性

- 所有可点元素最小高 `Ui.touch(84, 48)`（导航项 `Ui.touch(72, 48)`），分段段最小宽 `112`。
- 文字全部使用 `Design` 字阶：34 / 28 / 22 / 18 / 16，不出现 12–15px。
- 长文本（端点、密钥、说明）不撑破内容区：值行 `setMaxWidth(320)` 且 2 行截断，说明块按内容区宽度换行。
- 1920×720 与 1280×480 下均无横向裁切；内容纵向滚动时滚动条不遮挡文字。

## 11. 场景

Scenario: 打开设置页
WHEN 用户点击 Dock 设置键、控制中心齿轮、状态栏账户图标或语音「打开设置」
THEN 桌面内容区被全屏设置页覆盖（状态栏可见、Dock 被覆盖），左上为「设置」标题、右上为关闭按钮、左侧 6 项分类导航、右侧显示「桌面」分类内容，不再出现 380px 左下角窄弹窗
验收：A1

Scenario: 分类导航切换
WHEN 设置页打开时用户点击左侧任一分类项
THEN 该项以强调色胶囊高亮，右侧内容区立即替换为该分类内容，页面本身不横向滚动或裁切
验收：A2

Scenario: 桌面分类
WHEN 用户查看「桌面」分类
THEN 依次出现「设为默认桌面」「切换回灵控球」「编辑桌面」三个动作行与「下拉通知栏」两段控件；点击「系统通知栏」或「控制中心」段落会写入 `pullSystemPanel` 并立即更新选中态
验收：A3

Scenario: 外观分类与主题换肤
WHEN 用户在「外观」分类把桌面主题从「深色」切到「浅色」
THEN 主题写入 `Theme` 并广播，设置页背景、导航、卡片、文字、开关与分段控件立即变为浅色配色；「更换壁纸」行可打开壁纸页
验收：A4

Scenario: 布局分类
WHEN 用户点击「布局」分类
THEN 右侧内容区只有「重置布局」一项；点击后出现原有的重置二次确认，确认后恢复默认桌面并关闭设置页，页内不出现任何布局预设入口
验收：A5

Scenario: 语音分类页内展示
WHEN 用户点击「语音」分类
THEN 右侧内容区直接展示语音助手原有全部设置项（含唤醒词、六条唤醒通道、端点模型、播报、诊断与恢复默认），可在内容区内滚动操作，不再弹出 560px 独立面板
验收：A6

Scenario: 诊断分类与数据探针子页
WHEN 用户在「诊断」分类点击「数据探针」
THEN 右侧内容区显示「‹ 返回」与「数据探针」标题以及探针内容；点击返回回到诊断分类；关闭设置页后探针 HTTP 服务已停止
验收：A7

Scenario: 关于分类页内展示
WHEN 用户点击「关于」分类
THEN 内容区页内展示应用名、版本号与说明文字，不弹出信息对话框
验收：A8

Scenario: 行驶锁
WHEN 车速达到行驶锁阈值
THEN 切换回灵控球、编辑桌面、重置布局三行置灰 0.38，点击给出行驶锁提示；主题、壁纸、语音、诊断、关于保持可点
验收：A9

Scenario: 触控与布局适配
WHEN 在 1920×720 与 1280×480 横屏下浏览任意分类
THEN 可点行与控件等效高度不低于 48dp、按压有 ripple 与缩放反馈、内容区无横向裁切，超长内容在内容区纵向滚动且滚动条不覆盖文字
验收：A10

Scenario: 关闭设置页
WHEN 用户点击右上关闭按钮或按系统返回键
THEN 设置页淡出并回到桌面，不残留遮罩、内容视图或探针服务，随后再次打开仍从「桌面」分类开始
验收：A11

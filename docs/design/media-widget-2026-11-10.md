# 媒体卡重构：Now Playing 座舱媒体面（2026-11-10，含 2×2 / 3×2）

> 目标：把媒体卡从「封面 + 文本 + 三键」的信息卡，重构为一个有主张的媒体面。
> 约束：API 28、零第三方依赖、不改 `WidgetFactory` / 事件码 / `DataHub.media` 公共字段。
>
> 2026-11-11 追加 2×2（`SIZE_SMALL`）/ 3×2（`SIZE_COMPACT`）两档响应式布局，见 §1「响应式尺寸」。

## 1. 设计方向

卡片按 **Art / Story / Control** 三区组织：

```
┌──────────────────────────────────────────────────────────────┐
│  ████████  ▮▮▮ 酷我音乐  ▾                           ● 2   │  ← eq + 应用图标 + 多会话圆点
│  ████████  茶花开了                                          │  ← 31/26 medium，负字距
│  █ 封面 █  王忻辰 / 苏星婕                                    │  ← 18/17 次级
│  █ 216  █  H6 媒体联调（歌词/专辑，行高固定）                  │  ← 15/14 强调色或三级
│  ████████  ─────────────●───────  缓冲段/平滑推进/拖动气泡      │
│            1:55                              -1:56            │  ← 点右侧切换剩余/总时长
│                   (◀)      ( ▶ )      (▶|)                    │  ← 72 热区，播放键 76
└──────────────────────────────────────────────────────────────┘
```

- **封面驱动的氛围色**：`MediaPalette` 从专辑图按色相分桶提取高饱和主色；卡片背后的
  `MediaGlowView` 用该色做径向辉光（换曲 420ms 过渡），进度条、eq、播放键同步取色。
  全局 `Theme.accent()` 仍是品牌色，不被单曲覆盖。
- **封面是实体**：投影 + 内发丝边 + 顶部受光 + 底部压暗；换图 300ms 交叉淡入。
  只有应用图标时画玻璃圆盘 + 图标；无图时用 `coverKey` 散列出稳定双色渐变，叠唱片细纹与音符。
- **播放态一眼可读**：音源 chip 内 3 条 eq（播放时缓慢起伏，暂停时静止降透明），替代无意义的旋转弧。
- **状态完整**：缓冲中（播放键转进度弧 + 「缓冲中…」）、播放错误（错误文案 + 重试图标）、
  不可 seek（降透明且手势无效）、未知时长（`--:--`）、无会话（应用快捷入口）、
  无通知使用权（隐私说明 + 「去开启」）。
- **多会话**：活跃会话 >1 时 chip 显示小圆点；点开面板可按应用图标/曲名/状态直接切换会话，
  不必把另一个 App 拉到前台。显式切换后保持该会话，直到它消失或再次切换（不会被「正在播放」抢走）。

### 响应式尺寸

| 布局 | 档位 / 跨度 | 结构 | 关键尺寸 |
|---|---|---|---|
| TILE | `SIZE_SMALL` 2×2 | **封面满铺** + 暗色 scrim + 底部叠加文案/进度/控制 | 封面铺满，标题 22 / 副行 14 / 控件 56 |
| COMPACT | `SIZE_COMPACT` 3×2 | 窄横排 | 封面 164，标题 24，控件 64 |
| MEDIUM | `SIZE_MEDIUM` 4×2 | 横排 | 封面 180，标题 26，控件 72 |
| LARGE | `SIZE_LARGE` 5×2 | 横排 | 封面 216，标题 31，控件 76 |

2×2 是「媒体方砖」，不复用横排：

```
┌────────────────────┐
│ ▮▮▮ 酷我音乐 ▾      │  ← 暗色玻璃 chip，压在封面顶部
│                    │
│      封面满铺       │
│                    │
│  茶花开了           │  ← 22，白
│  王忻辰 / 苏星婕     │  ← 14，白 80%
│  H6 媒体联调        │  ← 13，白 60%
│  ────────●──────    │  ← 白色轨道/缓冲段，主色填充
│  1:55        -1:56  │
│    (◀)   ( ▶ )  (▶|)│  ← 玻璃键 56
└────────────────────┘
```

`MediaScrimView` 负责底部 80%→85% 的压暗与顶部 chip 衬底；`CoverArtView.setBleed(true)` 走满铺分支
（无投影/内边距/内发丝边，中心裁剪到整张卡）；`MediaSeekView` / `MediaTransportButton` / `AppIconView`
的 `overlay` 模式固定白轨道、白玻璃键，不随主题反转。空态/权限态使用 `MediaEmptyState(compact=true)`：
46 徽标、21 标题、12 说明、最多 2 个应用 chip、40 高主按钮。

尺寸接入：`WidgetSpec.SIZE_COMPACT = 5`；媒体 `supportedSizes = {SMALL, COMPACT, MEDIUM, LARGE}`，
跨度 2×2 / 3×2 / 4×2 / 5×2；尺寸循环按升序，`5×2 → 2×2 → 3×2 → 4×2 → 5×2`。2×2 的卡片圆角走
`SIZE_SMALL` 的 16，3×2 走 24；其余组件不受影响。

## 2. 数据层

### MediaSessionClient

- 选中会话后注册 `MediaController.Callback`（元数据/播放态/会话销毁），变化即时 refresh；
  1s 轮询只负责进度外推与兜底。按钮反馈不再有「最多 1 秒」的延迟。
- `Snapshot` 新增：`buffered`、`buffering`、`error`/`errorMessage`、`canPlay/canPause/canPrev/canNext`、
  `appIcon`、`palette`。
  - `canPlay/canPause`：`actions==0` 视为未知→可用；当前正在播放时播放键必须可暂停，避免被
    部分只声明 `ACTION_PLAY` 的应用卡死。
  - 封面拷贝为 ARGB_8888 后再持有，避免应用切歌后回收 `MediaMetadata` 位图。
- `SessionInfo` 列表（pkg / appName / title / artist / playing / current / icon）每次 refresh 在 worker 构建；
  `pinSession(pkg)` 用于面板显式切换，`preferPackage(pkg)` 在拉起应用时释放 pin。
- 封面解码的同时用 `MediaPalette` 提取主色（worker 线程，随 `coverKey` 缓存）。
- 小应用图标（72px）按包名缓存，chip 与面板行共用。

### MediaState / MediaBridge

- `MediaState` 增加：`buffered`、`buffering`、`error`、`errorMessage`、四个 `canXxx`、`appIcon`、
  `palette`、`accessDenied`、`sessions`；`MediaSource` 增加 `icon`。旧字段与 `reset()` 语义保留。
- `MediaBridge` 差异推送新字段；控制方法加 `canXxx` 守卫；新增 `retry()`、`selectSession()`、
  `openApp()`、`openAccessSettings()`。
- 运行期权限被收回时清空旧曲目并进入权限引导态（而不是留下不可控的旧数据）；权限恢复后
  轮询自愈，无需重启桌面。

## 3. UI 拆分

`widget/media/`：

| 文件 | 职责 |
|---|---|
| `CoverArtView` | 交叉淡入、投影/内高光、图标圆盘、散列生成兜底封面、播放呼吸光、`setBleed` 满铺 |
| `MediaGlowView` | 封面主色驱动的卡片氛围光，换色动画（2×2 不铺，封面已满铺） |
| `MediaScrimView` | 2×2 满铺封面的顶部/底部压暗层 |
| `MediaSeekView` | 6px 轨 + 缓冲段 + 渐变填充 + 拖动放大拇指 + 时间气泡 + 980ms 线性内插、`setOverlay` |
| `MediaTransportButton` | 自绘玻璃/强调色按钮、按压态、禁用态、缓冲旋转弧、播放/重试图标、触觉反馈、`setOverlay` |
| `EqBars` | 3 条相位错开的 eq 动画 |
| `AppIconView` | 应用图标圆角裁切；无图标时玻璃底 + 音符、`setOverlay` |
| `MediaEmptyState` | 普通/权限/错误态；`compact` 变体用于 2×2（最多 2 个应用 chip） |
| `MediaSourceSheet` | 「正在播放」会话 + 「打开应用」两段式玻璃面板 |

`MediaWidget` 只负责组合、状态绑定和手势；卡片尺寸重建后全部状态来自 `MediaState`。

## 4. 交互细节

- 点封面 / 空态按钮：拉起当前会话应用。
- 音源 chip：打开会话 + 应用面板；chip 视觉 26–28 高，通过 `TouchDelegate` 扩到可用命中区（2×2/3×2 26 高，4×2/5×2 28 高）。
- 进度拖动：拇指放大、上方浮出目标时间气泡；松手后保持目标位置 1.5s，等会话确认，不闪回。
- 右侧时间：点按在「剩余」和「总时长」之间切换。
- 缓冲：播放键显示旋转弧，歌词位显示「缓冲中…」。
- 错误：显示会话错误文案（无文案时用兜底句），播放键变重试图标；点按重试。
- 播放/上一曲/下一曲/seek 均带触觉反馈；不可用动作只降透明，不移出布局，避免控件跳动。
- 空态 chip 最多 4 个，点击直接拉起对应应用；权限态仍保留 chip 与「去开启」。

## 5. 验证（h6_28 模拟器，1920×720，API 28）

用 `.tmp-analysis/mediatest/test-kuwo.apk` / `test-qq.apk`（MediaSession 发布端，支持
`start_paused` / `no_art` / `buffering` / `error` 四个 extra）验证：

| 场景 | 结果 |
|---|---|
| 5×2 有封面播放 | 封面主色 → 氛围光/进度/eq/播放键一致；缓冲段可见 |
| 4×2 中卡 | 216→180 封面、31→26 标题，控件不溢出；尺寸往返保持曲目 |
| 3×2 紧凑卡 | 164 封面 + 245 文本列，64 控件；标题/进度/时间不溢出 |
| 2×2 方砖 | 封面满铺 + scrim；chip/标题/进度/时间/56 控件可读；拖动气泡正常 |
| 2×2 空态/权限 | 46 徽标、21 标题、12 说明、2 个应用 chip、40 主按钮；全部落在卡内 |
| 暂停 | eq 静止降透明、播放键变三角形、氛围光减弱 |
| 切歌 | 封面交叉淡入、氛围色 420ms 过渡、标题轻微上浮入场；上一/下一曲可用 |
| seek | 拖动气泡显示目标时间，松手后位置保持并继续推进 |
| 时间切换 | `-1:56` ↔ `3:52` |
| 无封面 | 应用图标玻璃圆盘 + 主色柔光，不出现灰块 |
| 缓冲 | 播放键旋转弧 + 「缓冲中…」 |
| 错误 | 错误文案 + 重试图标；日志确认 control play 发出 |
| 双会话 | chip 圆点出现；面板列出两个会话；切到暂停会话后保持该会话 |
| 空态 | 显示「酷我/QQ」应用 chip；点 chip 能拉起应用并恢复卡片 |
| 权限 | 撤销通知使用权 → 锁图标 + 隐私说明 + 「去开启」+ 应用 chip；恢复权限后自愈 |
| 浅色主题 | 卡片/文字/按钮/进度对比度可读，氛围光降到 20/14 alpha |
| 日志 | 无 FATAL；`media session publish … palette=…` 正常 |

已知边界：

- API 28 没有 `setShuffleMode/setRepeatMode`，不做假按钮；收藏/队列同理不臆造。
- 第三方会话不提供歌词时，副行显示专辑；歌词协议（`MEDIA_LRC`）仍保留。
- 原生 USB/蓝牙/收音机若不发 MediaSession，卡片仍无数据（应用无法访问 `MultiMediaManager`）。
- 实车复验重点：QQ 音乐/酷我是否上报 `bufferedPosition`、是否声明 `ACTION_SEEK_TO`、
  切歌瞬间的 `PAUSED` 抖动（已有 1.2s 防抖）、platform 签名权限是否正常。

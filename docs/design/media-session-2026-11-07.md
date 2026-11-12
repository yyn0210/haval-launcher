# 媒体卡实车显示修复（MediaSession 集成，2026-11-07）

## 1. 背景与根因

实车多媒体卡不显示 QQ 音乐 / 酷我车机版的曲目、封面与进度。原实现 `MediaBridge.MediaSessionFallback`
存在三处硬伤：

1. `addOnActiveSessionsChangedListener(listener, ComponentName("com.janeluo.launcher.service.LauncherService"), null)`
   把普通 `Service` 当作通知侦听组件传入。系统按「未启用的 NotificationListenerService」处理，
   直接抛 `SecurityException: Missing permission to control media`，兜底链路从未工作。
2. 只注册一次 `controllers.get(0)`，没有多会话选择、轮询与会话变更恢复；
   QQ / 酷我 / 蓝牙同时存在时选错会话。
3. 只读取 `MEDIA_KEY_TITLE/ARTIST/DURATION`，没有封面解码、没有进度外推、没有应用图标兜底；
   `MediaState.coverPath` 从未被 `MediaWidget` 使用。

灵控球 v8 的成熟方案（`MediaSessionFallback`，见 `车机逆向/灵控球-加QQ音乐酷我-说明.md`）证明：
**原生通道优先、MediaSession 兜底**，每秒轮询 + 会话变更回调，封面三级兜底（位图 → URI → 应用图标），
音源列表注入已安装的第三方车机应用并在点选时直接拉起。

本桌面没有 `com.gwm.android.adapter`，且 `com.gwmv3.multimedia.MultiMediaManager` 不在本进程 classpath
（实车探测日志 `MultiMediaManager absent`），因此 **MediaSession 就是主通道**，不再假装原生可用。

## 2. 方案结构

```
MediaSessionManager.activeSessions()
        │  （1s 轮询 + addOnActiveSessionsChangedListener）
        ▼
MediaSessionClient  ── 选会话（播放中 > 显式首选 > 上次展示 > 第一个有标题）
        │              读元数据/时长/进度（按 playbackSpeed 外推）
        │              封面：ALBUM_ART → ART → DISPLAY_ICON
        │                    → ART_URI/ALBUM_ART_URI/DISPLAY_ICON_URI
        │                    → 应用图标（artIsIcon，居中显示）
        ▼  Snapshot（主线程回调）
MediaBridge  ── 写入 MediaState，按差异发 20/21/23 事件
        ▼
MediaWidget  ── 封面绘制（BitmapShader 居中裁剪）+ 未知时长 "--:--" + 不可 seek 置灰
```

### 2.1 访问通道（按优先级）

| 通道 | 条件 | 说明 |
|---|---|---|
| `MEDIA_CONTENT_CONTROL` | platform 签名（`c8a2e9bc…192ab8`）自动授予 | 实车主路径，`getActiveSessions(null)` |
| 通知使用权 | 用户在系统设置为本桌面开启 | 非 platform 签名时的回退；`getActiveSessions(component)` |
| 无 | 两者皆无 | 只写 `H6Launcher` 日志，卡片保持空态，不崩溃 |

启动时探测一次；运行期每秒轮询会再次尝试，因此**运行中才开启通知使用权也能自愈**，
并通过 `Callback.onAccessReady()` 让 `DataHub.applySourceMode()` 重估数据源（退出演示态）。

### 2.2 会话选择

- 过滤：包名为空、本桌面自身、无标题（`TITLE`/`DISPLAY_TITLE`/`ALBUM`/`MediaDescription.title`）的会话；
- 优先：`STATE_PLAYING`（含 `BUFFERING`/`CONNECTING`）；
- 其次：音源弹窗显式选择的包（`preferPackage`）；
- 再次：当前正在展示的包（避免多暂停会话来回跳）；
- 最后：活跃会话列表中的第一个有效会话。

连续 5 秒**一个会话都没有**才清空卡片；会话存在但元数据未就绪时保留上一张卡，避免切歌闪烁。

### 2.3 进度与暂停抖动

- 进度 = `PlaybackState.position + (elapsedRealtime - lastPositionUpdateTime) × max(0, speed)`，
  上限 10 分钟外推、并 clamp 到 duration；每秒推 23 事件，卡片只更新进度条与时间。
- 切歌瞬间部分应用会先报 `PAUSED` 再报新的 `PLAYING`：元数据变化 + PAUSED 时延迟 1.2s 确认
  （与灵控球一致），避免卡片闪一下暂停。

### 2.4 音源列表

`MediaSessionClient.buildSourceList()` = 当前会话包 + 已安装且可启动的已知车机媒体应用：

| 包名 | 名称 |
|---|---|
| `com.tencent.qqmusiccar` | QQ音乐 |
| `cn.kuwo.kwmusiccar` / `cn.kuwo.kwmusiccar.cw` | 酷我音乐 |
| `com.netease.cloudmusic.iot` | 网易云音乐 |
| `com.tencent.wecarflow` | 腾讯随行 |
| `com.kugou.android.auto` / `com.kugou.android.car` | 酷狗音乐 |
| `com.gwm.android.media` / `com.gwmv3.media` | 本地音乐 |
| `com.gwm.android.radio` / `com.gwmv3.radio` | 收音机 |

点选第三方音源 = 直接 `getLaunchIntentForPackage` 拉起该 App（原生 `openSourcePage` 不认识第三方），
并调用 `preferPackage()` 让它的会话在暂停态也优先展示。名称统一取 `PackageManager` 应用标签，
未安装的条目不会出现。

### 2.5 控制

`play / pause / skipToNext / skipToPrevious / seekTo` 走选中会话的
`MediaController.TransportControls`；仅当返回失败且反射到原生 `MultiMediaManager` 时才走原生。
`seekable` 取 `PlaybackState.actions & ACTION_SEEK_TO`，不支持拖动的流媒体/收音机会把进度条置灰。

## 3. 改动文件

| 文件 | 改动 |
|---|---|
| `data/adapter/MediaSessionClient.java` | 新增：会话发现/选择/轮询/进度外推/封面/音源/控制 |
| `service/MediaNotificationListener.java` | 新增：通知使用权回退组件（不读取通知内容） |
| `data/MediaBridge.java` | 重写媒体桥；事件差异分发；音源点选拉起；会话就绪重估数据源 |
| `data/MediaState.java` | 新增 `cover / coverIsIcon / coverKey / seekable` |
| `widget/MediaWidget.java` | 真实专辑封面绘制、应用图标兜底、未知时长 `--:--`、seek 禁用态 |
| `AndroidManifest.xml` | 注册 `MediaNotificationListener` |

## 4. 实车自测

```bash
# 1) 确认 platform 权限已授予（应出现 granted=true）
adb shell dumpsys package com.janeluo.launcher | grep -A2 MEDIA_CONTENT_CONTROL

# 2) 打开 QQ 音乐车机版/酷我播放，观察日志
adb logcat -s H6Launcher | grep -i "media session"
# 期望：access=MEDIA_CONTENT_CONTROL
#       publish com.tencent.qqmusiccar [曲名 - 歌手] state=3 pos=…/… cover=art
#       control pause com.tencent.qqmusiccar

# 3) 若没有 platform 权限（签名不匹配），开启通知使用权后无需重启桌面：
adb shell cmd notification allow_listener \
  com.janeluo.launcher/com.janeluo.launcher.service.MediaNotificationListener
```

卡片验收点：音源 chip 显示应用名；标题/歌手/时长正确；封面为专辑图（无图时显示应用图标）；
进度每秒推进；暂停/播放、上一曲/下一曲、拖动进度均作用于当前会话；音源弹窗列出已安装的
QQ音乐/酷我音乐，点选直接拉起对应 App。

## 5. 已知边界

- **原生 USB/蓝牙/收音机**：若车机原生媒体应用不发布 `MediaSession`，本桌面无法读取其曲目
  （原灵控球靠 `MultiMediaManager` 原生 JSON，本桌面进程无权访问）。当前以第三方 MediaSession 为主；
  原生媒体若通过 MediaSession 暴露（多数车机蓝牙/媒体应用会），则自动可用。
- **平台签名不匹配**：只能走通知使用权，需要用户手动开启；卡面不会提示权限缺失。
- **收藏/歌词/推荐**：第三方会话没有统一协议，`collected` 恒 false、无歌词，与灵控球兜底行为一致。

## 6. 模拟器验证记录（2026-11-07）

用最小测试 APK（`cn.kuwo.kwmusiccar` / `com.tencent.qqmusiccar`，真实 MediaSession + 专辑图）
在 h6_28（1920×720 / API 28）逐项验证：

- 单会话：标题/歌手/封面/时长/进度正确；封面为真实位图；无封面时应用图标居中 + 播放弧线；
- 多会话：QQ 播放 + 酷我暂停 → 卡片选 QQ；QQ 结束 → 回退酷我（暂停态）；
- 控制：暂停、播放、下一曲、seek 至 75% 均改到测试会话（`dumpsys media_session` 状态一致）；
- 音源：弹窗列出 QQ音乐/酷我音乐，点选酷我后 `mResumedActivity=cn.kuwo.kwmusiccar`；
- 会话消失：force-stop 测试应用 5s 后卡片回空态；
- 权限自愈：启动时禁用通知使用权 → 空态；运行中 `cmd notification allow_listener` → 自动恢复并退出演示态；
- 无 FATAL/ANR。

APK（platform 签名，CN=Android，SHA-256 `c8a2e9bc…192ab8`）：
`app/build/outputs/apk/debug/com.janeluo.launcher-debug.apk`
md5 `779af5436bca0a684c3afca6283fa564`（2026-11-07 13:35 构建）。

实车（192.168.40.215 / .161）当前离线，待上车按 §4 复验。

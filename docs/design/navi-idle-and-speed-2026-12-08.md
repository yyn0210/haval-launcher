# 导航组件空闲常驻 / 车速读数修复（2026-12-08，PRODUCT-23）

## 问题（用户反馈）

1. 没有导航时，左上角仍显示导航胶囊。
2. 打开高德再返回桌面后，导航信息一直显示，且车速显示不对。

## 根因

两处 UI（桌面导航卡 `NaviWidget` 的左上「导航信息胶囊」与悬浮球 `BallCapsuleView` 的导航胶囊）
的显示条件都只有一个：`NaviState.navigating`。这个状态的来源是高德车机版广播
（`AUTONAVI_STANDARD_BROADCAST_SEND`），而旧实现有两个漏洞：

| 漏洞 | 旧实现 | 现象 |
| --- | --- | --- |
| 空闲包点亮导航 | `KEY_TYPE=10001`（TBT）**任何一包**都置 `navigating=true` | 高德在前台/后台但没在导航时也会推个别 TBT（只有路名/图标），胶囊就此点亮 → 问题 1 |
| 没有退出信号 | 只有 `KEY_TYPE=10019` 的 `EXTRA_STATE=9/12/39` 才复位，且只清 `navigating/turnBitmap/turnType` | 用户按 HOME 回桌面时高德**继续后台导航**，不会发退出事件；真正退出时事件也常丢 → `navigating` 永远为真 → 问题 2 |

车速读数另有两处偏差（`NaviWidget`）：

- 优先读 `NaviState.speed`——该字段只有演示数据会写，实车恒为空串，等于把判断落到了
  `DataHub.vehicle.vehicle_speed > 0`，与 PRODUCT-12 定的 `speedValid` 契约脱节；
- 无有效值时仍可能把 0 或上一段路线的脏值画上屏。

## 修复

| 文件 | 改动 |
| --- | --- |
| `data/NaviSessionPolicy.java`（新增） | 纯 Java 保鲜判定：`hasRoute(seg, total)`（`SEG_REMAIN_DIS`/`ROUTE_ALL_DIS` 都为 0 视为空闲包）；`isStale(now, lastTbt)`（导航中静默 ≥15s 判结束）；看门狗周期 2s。JVM 单测可覆盖。 |
| `data/NaviBridge.java` | TBT 包先过 `hasRoute`：空闲包**整包忽略**（不点亮、不续期、不用 0 覆盖上一段读数）；带路线数据的包刷新 `lastTbtUptimeMs` 并启动/续期失鲜看门狗；状态 9/12/39、旧协议 1002 与看门狗统一走 `endNavigation()`；开始导航（8/10、1001）也作为保鲜起点，避免 TBT 未到时被误判；退出演示态时清掉演示导航。 |
| `data/NaviState.java` | 新增 `clearGuidance()`：只清引导字段（距离/路名/ETA/转向），保留家/公司地址与海拔；`reset()` 复用它。 |
| `widget/NaviWidget.java` | ① 空闲态不再显示左上「导航」chip（地图窗格本身可点，不丢入口）；② 车速统一走 `VehicleState`（PRODUCT-12 口径，`speedValid` 决定有无），不再读 `NaviState.speed`；无有效值隐藏 chip / 驾驶台显示「—」。 |
| `test/data/NaviSessionPolicyTest.java`（新增） | 4 个用例：空闲包不点亮、新鲜数据保鲜、静默到期复位、看门狗周期小于过期阈值。 |

悬浮球侧无需改判定逻辑：`FloatingBallWindow.computeMode()` 仍然只看 `navi.navigating`，
状态层修正后胶囊会自动收起；这样「显示条件」只有一处真相，不会出现两套口径。

## 行为变化

| 场景 | 修复前 | 修复后 |
| --- | --- | --- |
| 启动后没有导航 | 若收到空闲 TBT → 胶囊点亮 | 空闲包被忽略，胶囊不出现 |
| 高德导航中回桌面 | 胶囊保留（正确） | 不变：TBT 约 1Hz 心跳持续保鲜 |
| 高德结束导航回桌面 | 胶囊常驻，距离/路名是旧值 | ≤15s 内失鲜复位，一切按 idle 重渲染 |
| 导航中车速 | 可能读到空 `NaviState.speed` → 回退 `>0` 判断，0/脏值上屏 | 与悬浮球同一口径，`speedValid=false` 时不出数 |

## 验证

- `./gradlew :app:testDebugUnitTest`：16 个测试类 105 个用例全通过（含新增
  `NaviSessionPolicyTest` 4/4）。
- `./gradlew :app:assembleDebug`：BUILD SUCCESSFUL，产出 `app/build/outputs/apk/debug/debug-unsigned.apk`。
- 实车未连（本机无 adb 设备），两条路径的实车复现步骤与日志核对点见下方「实车验收」。

## 实车验收（待测试工程师执行）

```bash
# 路径 A：无导航启动
adb logcat -c && adb shell am force-stop com.janeluo.launcher && adb shell am start -n com.janeluo.launcher/.ui.HomeActivity
# 期望：桌面导航卡左上无胶囊；悬浮球为圆球；logcat 无 navi exit/start 抖动

# 路径 B：进高德导航后返回桌面再退出导航
# 1) 打开高德，规划一条路线开始导航 → 回到桌面：导航胶囊出现，车速与仪表一致（speedWithQnx 口径）
# 2) 在高德内结束导航（不退出高德）→ 回桌面：
#    期望 15s 内 logcat 出现 navi stale …→ exit navigation，胶囊消失，悬浮球收回圆球
# 3) 只打开高德不导航 → 回桌面：不应出现导航胶囊（验证空闲 TBT 被忽略）

# 可选：无实车时用广播注入验证状态机
adb shell am broadcast -a AUTONAVI_STANDARD_BROADCAST_SEND --ei KEY_TYPE 10001 \
  --ei SEG_REMAIN_DIS 300 --ei ROUTE_ALL_DIS 12000 --es NEXT_ROAD_NAME "朝阳南大街"
# 只发一次即停止 → 应看到 15s 后 navi stale → exit navigation
```

日志关键字：`navi stale`、`navi exit:`、`vehicle aptiv speed=`、`vehicle adapter speed raw=`.

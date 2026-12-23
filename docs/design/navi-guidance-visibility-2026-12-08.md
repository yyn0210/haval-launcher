# 导航组件空闲常驻修复（2026-12-08，PRODUCT-23）

## 问题（用户反馈）

1. 没有导航时，左上角仍显示导航胶囊。
2. 打开高德再返回桌面后，导航信息一直显示；并反馈车速不对。

## 根因

两处 UI（桌面导航卡 `NaviWidget` 的左上「导航信息胶囊」与悬浮球 `BallCapsuleView` 的导航胶囊）
的显示条件都只有一个：`NaviState.navigating`。这个状态只来自高德车机版广播
（`AUTONAVI_STANDARD_BROADCAST_SEND`），而旧实现有两个漏洞：

| 漏洞 | 旧实现 | 现象 |
| --- | --- | --- |
| 空闲包点亮导航 | `KEY_TYPE=10001`（TBT）**任何一包**都置 `navigating=true` | 高德在运行但没在导航时推来的空闲 TBT（只有路名/图标、距离 0）也点亮胶囊 → 问题 1 |
| 没有退出信号 | 只有 `KEY_TYPE=10019` 的 `EXTRA_STATE=9/12/39` 才复位，且只清 `navigating/turnBitmap/turnType` | 用户按 HOME 回桌面时高德**继续后台导航**、不发退出事件；真正退出时事件也常丢 → `navigating` 永远为真、旧读数残留 → 问题 2 |

> 两条协议事实（空闲 TBT 是 0 距离 / HOME 后不发 9/12/39）目前是从协议与现象反推的，
> 仓库里没有实车广播日志；实车采集时按文末日志点核对即可定死。

## 设计（返工后：静默只降级可见性，不销毁数据）

广播协议里「静默」与「退出」不可区分，所以不能用「静默 = 导航结束」做销毁式判断
（后台导航被限流、静止等红灯、隧道无 GPS 都会长静默，误判会让胶囊在行驶中反复收起/弹出）。
本轮改成两层：

1. **准入**（`NaviSessionPolicy.decideTbt`）：只有带路线距离（`SEG_REMAIN_DIS`/`ROUTE_ALL_DIS` > 0）
   的 TBT 才算导航证据。空闲包 `IGNORE`——不点亮、不续期、也不用 0 覆盖上一条有效读数。
2. **失鲜降级**（`NaviState.guidanceStale` + `NaviState.showGuidance()`）：导航中静默
   ≥30s 只把 `guidanceStale` 置真，UI 按 idle 展示；距离/路名/ETA 与 `navigating`
   **原样保留**，下一包 TBT 到达立即恢复，不需要重新规划路线。
   真正的结束仍只由状态 9/12/39（或旧协议 1002）驱动。

两处 UI 共用同一个可见性判据 `NaviState.showGuidance()`（= `navigating && !guidanceStale`），
不再各自解释 `navigating`。

**不变量**：任何「把导航置真」的入口（TBT START、状态 8/10、旧协议 1001、演示数据）
都必须走 `NaviState.beginNavigation()`，它同时复位 `guidanceStale`；否则会留下
`navigating=true` 但 `showGuidance()==false` 的死角（演示态尤其致命：没有 TBT 心跳，不会自愈）。

## 改动

| 文件 | 改动 |
| --- | --- |
| `data/NaviSessionPolicy.java`（新增） | `decideTbt()` 返回 `IGNORE/START/UPDATE`；`isStale()`（30s）；`CHECK_INTERVAL_MS`=2s。纯 Java，JVM 单测覆盖。 |
| `data/NaviState.java` | 新增 `beginNavigation()`（置真 + 复位失鲜，所有置真入口共用）、`guidanceStale` / `showGuidance()` / `markGuidanceStale()` / `markGuidanceFresh()`；`clearGuidance()` 只清引导字段（保留海拔与家/公司地址）；删除死字段 `speed`。 |
| `data/NaviBridge.java` | TBT 走 `decideTbt`；`markGuidanceFresh()` 负责续期、解除降级、启动看门狗，并打印 TBT 间隔 ≥3s 的日志（实车标定用）；看门狗只调 `markGuidanceStale()`；`endNavigation()` 仅用于显式退出信号，且清理不依赖 `navigating` 标志；演示态每次 `setDemo(true)` 幂等重填演示数据并忽略真实高德广播；旧协议 1004 空闲态不写「上一段」读数、导航中与 1011 同口径续期；新增诊断 `guidanceAgeMs()`。 |
| `widget/NaviWidget.java` | 删除「导航 / 导航中」状态 chip（它正是空闲时左上角冒出来的胶囊）；可见性改用 `showGuidance()`；车速读数统一走 `VehicleState`（`speedValid` 决定有无，与悬浮球 `BallStyle.SPEED` 同口径）。 |
| `ui/ball/FloatingBallWindow.java` | `computeMode()` 改用 `showGuidance()`。 |
| `voice/llm/ContextBuilder.java` | 语音上下文改用 `showGuidance()`，不把失鲜的旧读数喂给模型。 |
| `probe/ProbeReport.java` | 增加 `guidance_stale` / `guidance_age_ms`，删掉随死字段一起失效的 `speed`。 |
| `test/data/NaviSessionPolicyTest.java` | 4 例：空闲包 IGNORE（含导航中 0/0 不覆盖）、带距离包 START/UPDATE、`hasRoute`、静默→失鲜语义。 |
| `test/data/NaviStateGuidanceTest.java` | 5 例：`clearGuidance()`（先置失鲜再清，字段级清理 + 「不该清的不能清」——海拔/家/公司）；`reset()` 全清；**失鲜只藏数据不清数据**；`beginNavigation()` 复位失鲜；未导航时不产生失鲜态。 |

## 行为变化

| 场景 | 修复前 | 修复后 |
| --- | --- | --- |
| 启动后没有导航 | 收到空闲 TBT 即点亮胶囊 | 空闲包忽略，胶囊不出现 |
| 高德导航中回桌面 | 胶囊保留（正确） | 不变：TBT 心跳持续续期 |
| 高德结束导航回桌面 | 胶囊常驻，读数是上一段路线 | 9/12/39 到达即清；事件丢失时 ≤30s 失鲜降级为 idle，数据仍在 |
| 后台导航被限流 / 静止 / 隧道长静默 | — | 只是暂时不展示旧读数；下一包 TBT 立即恢复，不重新规划 |
| 演示模式 | 只在进入演示时填一次；真实 9/12/39 会清空演示导航且不自愈 | 每次 `setDemo(true)` 幂等重填（含复位失鲜）；演示期间忽略真实高德广播 |
| 导航中车速 | 读实车恒为空的 `NaviState.speed`，用 `>0` 判断有效值 | 走 `VehicleState` + `speedValid`，与悬浮球同口径（**数值本身取决于 PRODUCT-12 链路，详见下）** |

## 已知行为 / 限制

- **到达终点**：最后一包 TBT 天然是 0/0，会被当空闲包忽略；若 39 事件同时丢失，
  界面会保留上一段读数直到失鲜降级（≤30s）。这是「不销毁数据」的代价，已在此登记。
- **起步事件丢失**：`navigating` 的强信号是 10019 的 8/10 或首包带路线距离的 TBT。
  若两者都丢，本方案不会点亮导航（宁可晚显示，也不误显示）——这与修复目标（不误显示）一致。
- **`navigating` 可能长期为真**：失鲜后 `navigating` 保持真值（数据不销毁），
  依赖 `showGuidance()` 的 UI（导航卡、悬浮球、语音上下文）均按 idle 展示；
  仍按 `navigating` 判断的只有地图画面停滞判定。**已知副作用**：真退出事件丢失后
  `navigating` 永久为真，每次回前台都会重新给地图停滞判定预算，静止地图上可能反复
  `reload` 纹理（视觉闪动/日志噪音）。后续可给「预期出帧」加上界（例如按
  `showGuidance()` 或 `guidanceAgeMs()` 封顶），不阻塞本次验收。
- **演示态**：演示数据没有 TBT 心跳，所以 `setDemo(true)` 每次调用都幂等重填
  （含复位失鲜标志），且演示期间忽略真实高德广播——否则真实 9/12/39 会把演示导航清掉
  且无法自愈。`setDemo(false)` 只在 demo→真实迁移点清理。
- **旧协议 1004**：只作为「全程剩余/ETA」补充包，不作为起步信号；导航中收到即视为
  仍在导航并与 1011 同口径续期，空闲态不写值。

## 车速症状：口径对齐 + 量纲修正（2026-12-08 实车取证后补）

`vehicle_speed` 的取值统一到 `VehicleState` + `speedValid`（导航卡与悬浮球同口径、
无有效值显示「—」/隐藏）。数字链路由 PRODUCT-12 的 `SpeedUnit` 决定，本 PR 原只做口径
对齐；实车复测（PRODUCT-24）发现**量纲错**，已在本分支一并修正：

- VHAL `0x11600207` 的原始值单位是 **1/64 m/s**（= 0.05625 km/h），不是 km/h，也不是
  0.1 km/h。证据：灵控球 2.1.046800 的 `VehicleV3ActorSpeed` 取
  `AptivCarVariable.getVehicleSpeed()`，其字节码为 `getFloatProperty(0x11600207, 0) * 0.05625`；
  同一时刻我方 raw=19 对应灵控球 `value=1.06875`，逐位相等。
- 换算改为 `round(raw * 0.05625 * 1.02929 + 1.3)`，上限 240（与灵控球一致）。
  旧实现把 raw 当 km/h，放大约 17.8 倍，再由 240 夹断——这就是"高速全程 240"。
- adapter `car.basic.vehicle_speed` 仍是 0.1km/h 定点兜底，VHAL 10s 内优先，不变。

余下待办：`raw=941` 时新口径给 56 km/h，需要仪表读数二次确认（PRODUCT-24 B1 复测）。

## 验证

- `./gradlew :app:testDebugUnitTest`：17 个测试类 **110 用例全通过**
  （`NaviSessionPolicyTest` 4/4、`NaviStateGuidanceTest` 4/4、`SpeedUnitTest` 3/3）。
- `./gradlew :app:assembleDebug`：BUILD SUCCESSFUL。
- 实车未连（本机无 adb 设备），A/B/C 三条路径与日志核对点如下。

## 实车验收（待车机）

```bash
adb logcat -c
# 路径 A：无导航启动
adb shell am force-stop com.janeluo.launcher && adb shell am start -n com.janeluo.launcher/.ui.HomeActivity
# 期望：导航卡左上无胶囊；悬浮球为圆球

# 路径 B：进高德导航后返回桌面（分为「导航中」与「结束导航后」两段）
#  B1 导航中回桌面 → 胶囊保留、车速与仪表一致
#  B2 在高德内结束导航 → 回桌面：≤30s 内出现 `navi guidance stale … → hide guidance (data kept)`，
#     胶囊消失；若 9/12/39 到达则直接出现 `navi exit: state 9`

# 路径 C：只打开高德、不导航 → 回桌面：不应出现导航胶囊（空闲包被忽略）
adb shell am broadcast -a AUTONAVI_STANDARD_BROADCAST_SEND --ei KEY_TYPE 10001 \
  --ei SEG_REMAIN_DIS 300 --ei ROUTE_ALL_DIS 12000 --es NEXT_ROAD_NAME "朝阳南大街"
# 注入一次后停止：30s 后失鲜降级；再注入一次应立即恢复（数据未丢）
```

日志关键字：`navi guidance stale`、`navi guidance fresh again`、`navi exit:`、
`navi tbt gap=`、`vehicle aptiv speed=`、`vehicle adapter speed raw=`；
探针报告新增 `guidance_stale` / `guidance_age_ms` 字段，可直接落在实车采集里。

## 转向距离截断修复（PRODUCT-30，2026-12-23）

### 现象与根因

真实导航时导航卡左上引导胶囊的转向距离被压成 `4…`（如 `400m`），高德 ETA 文本较长时更明显。

根因是胶囊行（`guideBar` 内的横向 `LinearLayout`）所有子项都是 `WRAP_CONTENT`，总宽超过
4×3 地图窗格上限（596 − 左右边距 28 = 568）时由默认 `LinearLayout` 按剩余空间顺序挤压子项；
转向距离本身又叠加了 `maxWidth(170) + ellipsize(END)`，一旦被压窄/超限就只剩首字符加省略号。

### 设计

改为确定性宽度优先级（`widget/NaviGuideLayout`，纯 Java 可单测；`NaviWidget.GuideRow` 先自然测量
距离/路名/ETA/车速的真实宽度，再按分配结果 `EXACTLY` 回测子项）：

1. **转向距离**：按自然宽度整段保留，去掉 `maxWidth` 与 `ellipsize`，任何场景不截断；
2. **车速 chip**：保留自然宽度（在距离之后扣减）；
3. **ETA 区**：优先给自然宽度；行宽不足时这一区先被压窄（`arrive` / `remain` 单行 `END` 省略）；
4. **路名**：最低优先级，吃前三者剩余空间，不够就省略。

### 验证

- `:app:testDebugUnitTest`：`NaviGuideLayoutTest` 7 例 + 既有用例全通过（共 117 例）。覆盖
  `400m` / `1.2km` / `50m` × `10:32` / `明天 08:15`、长 ETA 压缩、长路名让位、车速隐藏/极窄预算。
- `:app:assembleDebug` 构建成功。
- h6_28 模拟器（1920×720，API 28）实机截图核对：`density 160` 与 `240` 两档下，
  `400m` / `1.2km` / `50m` 均完整显示；`10:32` 与 `明天 08:15` ETA 完整；长路名（如
  `河北省保定市竞秀区朝阳南大街666号`）在空间不足时先省略。为验证最紧场景，验证期间临时
  将车速固定为 `120 km/h` 占位（仅测试构建，已回退，不入库）。

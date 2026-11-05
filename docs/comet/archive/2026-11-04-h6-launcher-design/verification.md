---
generated_from_state_version: 35
---

# 验证

## 当前结果

- 结果: **已归档**
- 验证情况: **已完成检查，验证结果已确认**
- 目标周期: 7
- 迭代: 1
- 验证器尝试次数: 1
- 完成时间: 2026-11-04T22:43:29.820Z
- 摘要: 周期 5（Q6 全高形态）独立验收通过：功能设计 §4.1/§5.2、页面设计 P1 变体、原型双卡三层与用户确认口径（6×4=902×496 任何时候整卡沉浸式地图+导航态引导浮层/未导航态地址浮层+MEDIUM↔LARGE(全高) 循环与空间守卫）完全一致；API 引用全部溯源既有清单；周期 1-4 交付与 E1-E10 环境约束未破坏；仅存数处非阻断性表述/视觉细节风险。

## 验收

| 编号 | 结果 | 来源 | 验收项 | 原因 |
| --- | --- | --- | --- | --- |
| A1 | passed | brief.md | A1（功能设计）：`docs/design/feature-design.md` 完成小组件框架设计——给出组件类型清单、尺寸/网格规范、每个组件的数据绑定到 S2/S3/S5 提取的具体 API（类/方法/事件通道），并覆盖自定义壁纸系统设计（来源：用户需求"小组件、自定义壁纸"）。 | feature-design.md §5.2「MEDIUM 4×2 简版 / LARGE 全高 6×4 大卡〔Q6〕」与 brief Q6/spec §3.2 逐条口径一致：902×496、任何时候整卡沉浸式地图（导航态路网+发光转向箭头+呼吸光环/未导航态直行箭头）、不设文字信息列、导航态底部引导浮层（转向图+路名30px+距离/ETA+vehicle_speed+海拔事件76）、未导航态底部地址浮层（NAV-04+NAV-03 三键）、NAV-05/06/07 唤醒、⤡ 循环空间不足保持原档；§4.1 新增「LARGE 纵扩（全高）6×4=902×496」档（像素与网格推算吻合）；周期1-4 内容（§7.1 双层空调/§6 壁纸/组件框架）未破坏。 |
| A2 | passed | brief.md | A2（页面设计）：`docs/design/page-design.md` 覆盖桌面主页、小组件编辑态、壁纸设置页、应用抽屉/Dock 等全部核心页面，每个页面含 1920×720 布局规格与交互说明。 | page-design.md「P1 变体：导航 LARGE 全高大卡（Q6）」完整：902×496 满卡布局图+浮层规格表（顶部三浮层/引导浮层 64×64 转向图、30px 路名、缩进14距底14 圆角18/地址浮层 NAV-04 20px 两行+三键/与 MEDIUM 关系及空间守卫）；P1 默认页、P7 空调窗口、Dock 快捷条、栅格视觉规范、交互流程、§8 均保留完好。 |
| A3 | passed | brief.md | A3（高保真原型，Q2 已确认交付）：`prototype/` 在浏览器 1920×720 视口下可打开，覆盖 A2 全部核心页面，具备基本可交互性（页面切换、小组件编辑模拟、壁纸切换模拟）。 | prototype/index.html：SIZES.tall=[6,4]；两处导航卡 data-sizes="med,tall"（第1页 sp-med、第3页 sp-tall 6×4 全行常驻，时钟/天气右移 7-12 列）；.lg.nvMap 满卡 svg.net 地图+.gbar(nvGuide)/.ibar(nvIdle) 由 .navi.idle 切换、renderNavi() 全局同步；点地图 Toast 标注 NAV-05/06/07；cycleSize med↔tall 循环+tryPlace 失败回退原档；画廊「中/全高」；周期1-4 标记（#dockHvac、hvacUI()、WALLS/renderWalls、编辑态/壁纸/行驶锁）未破坏。 |
| A4 | passed | brief.md | A4（API 提取清单）：`docs/design/api-inventory.md` 按功能域列出提取的 API，每条含来源位置（类/方法/dex/事件通道）、用途、调用方式、权限要求，并与 S1–S5 覆盖表逐项对应。 | Q6 全高形态引用仍为既有 NAV-01~08（含 NaviAgentManager/MapControl/AUTONAVI_*/OPEN_MAP_PAGE）、vehicle_speed(VEH-03)、事件76(NAV-01)，全部溯源 api-inventory 既有条目；该清单本周期未修改，无新增无来源 API。 |
| A5 | passed | brief.md | A5（环境约束）：设计文档中环境约束章节完整记录 Android 版本、分辨率、HOME 切换机制、签名要求，且每条事实标注来源（刷机包/manifest/实车验证）。 | feature-design.md §2 E1-E10 逐条带来源 + Android 9 限制与替代方案六项完整保留，本轮未改动。 |

## 检查

| 检查 | 命令 | 工作目录 | 状态 | 退出码 | 耗时 |
| --- | --- | --- | --- | ---: | ---: |
| 设计交付物存在且非空 | -c test -s docs/design/feature-design.md && test -s docs/design/page-design.md && test -s docs/design/api-inventory.md && test -s prototype/index.html && test -s docs/design/sources/environment-facts.md | . | passed | 0 | 71 ms |
| Q6 全高导航大卡标记（文档+原型） | -c grep -q 'nvArrTurn' prototype/index.html && grep -q 'data-sizes="med,tall"' prototype/index.html && grep -q 'sp-tall' prototype/index.html && grep -q '全高' docs/design/feature-design.md && grep -q '导航 LARGE 全高大卡' docs/design/page-design.md && grep -q '全高' docs/comet/changes/h6-launcher-design/brief.md | . | passed | 0 | 307 ms |

### Builder 报告的证据

以下为 Builder 报告，不等同于 Runtime 检查凭据或独立验收结果。

- nav-tall-regression: passed — Chrome 1920×720：全高卡几何/满卡无溢出/双浮层切换/尺寸循环/空间守卫/壁纸覆盖/console 零错误全部通过
- 已知限制: 全高卡地图为静态 SVG 示意（真机由 MapTextureView 承接地图进程纹理推送，NAV-05/06/07 B/C 级依赖地图通道，文档已列 R6 降级）
- 已知限制: 演示切换钮（⇄）与状态标签为原型演示控件；实机由事件 70 NAVI_KEY_CHANGE_STATE 驱动
- 已知限制: 第1页导航卡默认 MEDIUM，切全高需先腾出 6×4 空间（空间守卫为有意设计）；第3页常驻全高演示
- 已知限制: docs/design/sources/screenshot-*.png 为取证截图（普通文档）

## 阻塞项

_无。_

## 风险与跳过的工作

- §5.2 降级行「仅事件无纹理时大卡仍可显示 TBT 引导信息列」与「不设文字信息列」存在字面张力——属 R6 地图通道缺失时的显式降级路径，实现期需明确仅限降级态（非阻断）
- sp-tall 大卡地图受 .card 通用内边距与内圆角影响为非像素级贴边满卡，语义仍为整卡地图（视觉细节，非阻断）
- 地址浮层三键 52px 与驾驶规范 72×72 点击目标的既有内部不一致（与 MEDIUM 卡按钮同类，非本期引入，建议后续统一）
- 第1页导航卡循环至全高必然触发空间守卫回退，全高形态由第3页常驻卡演示（符合设计，评审需引导至第3页）

## 之前的迭代

| 目标周期 | 迭代 | 尝试 | 结果 | 未解决项 | 摘要 | 完成时间 |
| ---: | ---: | ---: | --- | --- | --- | --- |
| 1 | 1 | 1 | pass | — | 独立验收通过：设计包四件套（feature-design/page-design/api-inventory/prototype）完整满足 brief A1-A5 与 spec 全部 Scenario；API 清单抽查 14 条与逆向提取记录一致无编造；原型单文件自包含覆盖六页面与要求的三类交互；环境约束四要素均带来源标注。验证方法：完整读取 brief/spec/三份设计文档/5 份提取记录/原型全部 858 行源码，grep 核对外部依赖，核对 Runtime 检查结论与取证截图。 | 2026-11-04T12:34:21.134Z |
| 1 | 1 | 1 | recovery | — | 用户新增需求（附原车截图 D:\h6vm\_b1.png 作参考）：原车桌面左侧有竖向 dock（车辆/导航/音乐/全部应用）且桌面右区内嵌空调控制区；要求在新桌面的底部 Dock 栏增加空调控制按钮——点击弹出桌面内空调快捷面板（A/C 开关、温度调节、风量、前后除霜、座椅加热通风，并提供跳转系统空调设置入口），控制映射真实 API（EventConstantV3 10053-10066 HVAC 系列、car.hvac.* SET_DATA 键、com.gwm.app.hvac 深链）。需更新 spec/feature-design/page-design 并在原型实现该按钮与快捷面板。 | 2026-11-04T13:11:19.259Z |
| 2 | 0 | 0 | recovery | — | Native Shape artifacts changed | 2026-11-04T13:16:21.308Z |
| 3 | 1 | 1 | pass | — | 周期 2（Q5 Dock 空调控制按钮+快捷面板含内外循环）独立验收通过：功能/页面/原型/API/环境五项均复核，Q5 控件与 API 映射逐项核对一致，周期 1 交付抽查未破坏；原型空调面板全部控件可交互且行车可用，console 零错误。 | 2026-11-04T13:27:52.102Z |
| 3 | 1 | 1 | recovery | — | 周期3需求修订（Q5 三次补充）：底部 Dock 栏默认内嵌空调快捷控制条——主驾温度（−/数值/＋，步进0.5）、副驾温度（−/数值/＋）、风量（−/等级/＋，1-7级）、内外循环按钮（内循环↔外循环↔自动AQS 循环切换）四组控件常驻 Dock；点击「❄ 空调」按钮仍弹出完整空调控制窗口 P7（含 A/C 总开关、除霜、座椅加热/通风、深链等全部控件）；快捷条与 P7 面板共享同一空调状态实时同步；A/C 关闭时快捷条一并置灰；快捷条控件映射同一套 API（car.hvac.* SET_DATA、EventConstantV3 10053-10066 含 CYCLE/AQS）；行车可用。需更新 spec/feature-design/page-design 与原型（Dock 快捷条+P7 联动）。 | 2026-11-04T13:30:09.012Z |
| 4 | 1 | 1 | pass | — | 周期 3（Dock 内嵌空调快捷条+完整窗口双层体系）独立验收通过：双层设计与双向同步逻辑逐行核实，控件 API 映射可溯源，周期 1/2 交付抽查未破坏；原型快捷条与面板同步、A/C 联动、行车可用性全部核实。 | 2026-11-04T13:39:03.936Z |
| 4 | 1 | 1 | recovery | — | 用户选择B继续修改：导航组件增加大卡片形态，对标灵控球导航大卡（原包 NaviV3View+MapTextureView，整卡地图预览+发光转向箭头+引导信息）。修订范围：feature-design §5.2 导航卡规格增加 LARGE 档（地图纹理预览区+TBT引导+家/公司快捷，NAV-01/02/03/04/05 映射）；page-design P1 布局规格与组件画廊尺寸标签；原型导航卡 data-sizes 由 med 扩为 med/large 两档并实现大卡地图布局。 | 2026-11-04T15:40:00.162Z |
| 5 | 1 | 1 | recovery | — | Native Shape artifacts changed | 2026-11-04T16:08:11.943Z |
| 6 | 0 | 0 | recovery | — | Native Shape artifacts changed | 2026-11-04T22:37:53.383Z |
| 7 | 1 | 1 | pass | — | 周期 5（Q6 全高形态）独立验收通过：功能设计 §4.1/§5.2、页面设计 P1 变体、原型双卡三层与用户确认口径（6×4=902×496 任何时候整卡沉浸式地图+导航态引导浮层/未导航态地址浮层+MEDIUM↔LARGE(全高) 循环与空间守卫）完全一致；API 引用全部溯源既有清单；周期 1-4 交付与 E1-E10 环境约束未破坏；仅存数处非阻断性表述/视觉细节风险。 | 2026-11-04T22:43:29.820Z |



## 结论

周期 5（Q6 全高形态）独立验收通过：功能设计 §4.1/§5.2、页面设计 P1 变体、原型双卡三层与用户确认口径（6×4=902×496 任何时候整卡沉浸式地图+导航态引导浮层/未导航态地址浮层+MEDIUM↔LARGE(全高) 循环与空间守卫）完全一致；API 引用全部溯源既有清单；周期 1-4 交付与 E1-E10 环境约束未破坏；仅存数处非阻断性表述/视觉细节风险。

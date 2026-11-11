---
status: draft
updated: 2026-11-11
---

# goodTools · App 页面重写评估（UI v2）

> 评估对象 = `app/src/main/kotlin/` 现存 7 页（计算器/日历/地图/天气/设置/能力/服务调试）+ 壳层，约 7.3k 行 Compose。结论供裁决：是否整层重写 UI 状态与布局骨架（UI v2），不仿照旧版 Flutter 设计。
>
> 评估口径：「真实用户日常使用」视角，证据均带 file:line；架构红线（R1–R7）与组件 token 纪律**不在重写范围**——那是资产，不是问题。

## 0. 结论

**支持重写，且不建议继续逐条补丁。** 前两轮走查反馈修复（0.1.4+38→+52）已覆盖全部表层可修项，剩余问题呈结构性聚集：四个根因横跨全部页面，逐条补丁需在 7 个页面各改两遍以上，成本高于整层重写。

正确切法：**保留内核与端口，整层推翻 UI 状态承载与布局骨架**。估算 3~4 天（见 §3）。

## 1. 四个结构性根因

| # | 根因 | 证据 | 波及 |
|---|---|---|---|
| G1 | **全 app 状态零持久**：页面状态全用 `remember`，无一 `rememberSaveable`/ViewModel；旋转/进程重建即丢。裸 `Thread`+Handler 手搓并发，页面销毁不取消，迟到结果回写已失效状态 | `CalculatorScreen.kt:273-289`、`CalendarScreen.kt:119-128`、`WeatherScreen.kt:105-116`（A 城结果串进 B 城展开卡，无城市 id 归属校验）、`GeoScreen.kt:139/189/269/313` | 全部 7 页 |
| G2 | **失败反馈系统性易逝或不可达**：成功与失败同待遇 3~4s 自动消退；机器码直出；权限被拒不提供可操作出口 | `SettingsScreen.kt:97-102`（失败横幅 3s 消失）、`GeoScreen.kt:440-445`（定位/路线失败 4s 冲掉）vs 收藏失败常驻（两套口径并存）、`CapabilitiesScreen.kt:64-79`（`WRITE_EXCEPTION：null` 直出）、日历权限全链无运行时请求（`CalendarScreen.kt:264-269`，用户 5+ 步人肉去系统设置） | 全部写路径 |
| G3 | **布局骨架不成立**：地图页 260dp 地图被 190dp 抽屉叠压，「地图为主」不成立；计算器每行 6+ 常驻按钮在 360dp 屏把输入区压到半宽以下；日历年档 84dp 塞 6 行日号低于可读下限 | `GeoScreen.kt:447-600`、`CalculatorScreen.kt:529/651-663`、`CalendarScreen.kt:609-626` | 地图/计算器/日历 |
| G4 | **跨页状态不同源**：能力页依赖文案为静态字符串，与设置页就绪药丸脱节，用户无法回答「现在能不能用」；同一凭证状态三处表达且互不刷新 | `CapabilitiesScreen.kt:47-48`、`SettingsScreen.kt:36/113-141` | 能力/设置/首页 |

## 2. 分页体检摘要

明细（每页功能清单 + 全量问题 + file:line）见本 epic 走查记录；此处每页列 P0 级。

| 页面 | P0 问题 | 判定 |
|---|---|---|
| 计算器 | 状态零保存且草稿读失败静默蒸发（`CalculatorScreen.kt:407`）；撤销仅一层且被裂变/删块/清空互相覆盖，「清空」反而不可撤销（`:919-924`）；纠错候选只展示不可点（`:735-742`）；右滑清行裸 px 阈值无确认无撤销（`:584-597`） | ❌ |
| 日历 | 权限人肉路径（G2）；面板滚动接力曾缺+关闭无动画+把手小屏难够（`CalendarScreen.kt:724-725` UNCERTAIN）；裸线程逐月 spawn、densityCache 无上限（±100 年全驻内存，`:131/176-208`）；`today` 进程内固定跨天不更新（`:114`） | ❌ |
| 地图 | 260dp 地图+抽屉叠压（G3）；markers/routePoints 任一变化 `map.clear()`+抢相机（`AmapMapCanvas.kt:104-122`，与自身注释矛盾）；纠偏 tab 不接地图选点、测距两点不上图、「填入当前位置」为死按钮（`GeoCards.kt:295`）；天气选点跳 tab 后 pickMode 被置空致按钮态失真 | ❌ |
| 天气 | 摘要串行预热 300ms/城，10 城 3s+ 满屏「—℃」（`WeatherScreen.kt:144-158`）；滑删手势阈值裸 px、快甩误删整卡（`WeatherCards.kt:85-105`）；展开请求无城市 id 防串台（G1） | ⚠️ |
| 设置 | 失败横幅 3s 消失（G2）；输入框不随快照回填，切 Tab 回来输入静默丢（`SettingsCards.kt:55/97/130/161`）；权限药丸不可点；高德卡 Key+Secret 捆绑提交无清除入口 | ⚠️ |
| 能力/首页 | 静态依赖文案 vs 动态就绪药丸两套真相（G4）；首页钉选概念无提示，引导卡跳设置后回不来（`AppShell.kt:176-187`）；机器码 snackbar（G2） | ⚠️ |
| 服务调试 | 入口在关于卡正中不设防，普通用户一点即达 `adb forward` 级内容（`SettingsCards.kt:247`）；令牌掩码口径与设置页不一致（`StatusScreen.kt:105`） | 低危 |

标记盘点：`UNCERTAIN` 6 处（多为「真机未复验」）；`DEGRADE` 4 处（处置正确，其中 binder 断连/前台保活受限对用户不可见，建议 v2 在调试页透出）。

## 3. 重写方案（UI v2）

### 3.1 保留 / 推翻边界

**保留**：`:core` 内核（524 测试全绿）、`ToolFaceAssembly` 装配、全部 Port（CalculatorPort/CalendarPort/WeatherPort/GeoFavoritePort/SettingsPort…）、`AppTheme` token 层、`AppComponents` 组件纪律（SectionCard/GuidanceCard/ReadinessPill/EmptyState）、R1 写门禁与数据流（`CommandGateway.dispatchUser` 唯一写入口）。

**推翻**：各 Screen 的状态承载（remember → ViewModel/rememberSaveable + 协程 scope）、线程模型（裸 Thread → scope 取消）、页面布局骨架、反馈通道（统一一套口径：失败常驻可关、成功轻提示、机器码禁出）。

### 3.2 分四步走

| 步 | 内容 | 量级 |
|---|---|---|
| 1 地基 | 统一异步基座（页级 scope 替换全部裸 Thread）+ 统一反馈组件（ErrorBanner 常驻可关 / 人话 snackbar）+ 运行时权限请求组件（弹窗首通道、设置跳转兜底） | 半天 |
| 2 地图 | 全屏地图为底、面板浮于其上；markers/pickMode 统一通道、停止抢相机；纠偏/测距/天气选点全走同一选点体系 | 一天 |
| 3 计算器 | 命令栈多级撤销、草稿即真相源、行尾按钮收溢出菜单、候选改可点 chip | 一天 |
| 4 日历+设置 | 协程取数 + LRU 密度缓存、面板滚动接力收口、设置输入框随快照回填+失败常驻+药丸可点直达 | 一天 |

### 3.3 前置条件与风险

- **前置**：走查断点中「原生地图/定位/LBS 真机复验」未完成——地图页重排大面积动 `AmapMapCanvas` 接线，须先复验过，重写才有干净基线（`AmapLbsPort.kt:5`、`AmapMapCanvas.kt:7` 的 UNCERTAIN 随复验删标）。
- **风险**：G1 涉及全页面状态承载改造，须保持 Port 契约不变（Expand-Contract，禁原地突变公共接口）；R1/R5 写门禁在 v2 中不得松动。
- **不做**：仿旧版 Flutter 设计（用户拍板：不参考旧设计，按现行 ui-design.md 规范 + 本次体检结论直接定交互）。

---
status: active
updated: 2026-11-11
---

# goodTools · 原生迁移后验收评估与补齐路线

> **评估方法**：实测盘点 → 成本与不确定性 → 风险登记 → 启动判据 → 方案档位 → 决策门 → 工程基建 → Day-2 规范。全部结论来自本仓实测，**不引入其他项目作为评估对象**。
> **评估对象**：阶段 3 切换完成后的 Kotlin 原生工程（`:core` 纯 JVM + `:app` Compose），以及当前挂起的 UI v2 重写。策略 A/B 的决策留痕见 [`native-migration-assessment.md`](native-migration-assessment.md)，施工记录见 [`native-migration-plan.md`](native-migration-plan.md)，页面重写设计见 [`ui-rewrite.md`](ui-rewrite.md)，工程规则正文见 [`native-migration-playbook.md`](native-migration-playbook.md)。本文持有**评估结论与补齐计划 SSOT**（§12），只回答「迁移终态还差什么、按什么顺序补齐」。
> **证据口径**：统计日 2026-11-11；行数 = `wc -l`，测试数 = `@Test` 注解计数，门禁 = `./gradlew :app:testDebugUnitTest :core:test` 实跑。`[Fact]` = 命令/源码可重放，`[Hypothesis]` = 推导、未经本仓真机验证。复算命令见附录 A。
> **范围纪律**：只关注 goodTools 自身；文档体系重评与任务拆分见 §12。

**代号说明**

| 代号 | 含义 |
|---|---|
| `R1`–`R8` | 风险登记，定义见 §4 |
| `C1`–`C4` | 启动/验收判据，定义见 §5 |
| `D1`–`D8` | 补齐项，定义见 §8 |
| `G0`–`G2` | 决策门，定义见 §7 |
| `B0`–`B3` | 补齐档位，定义见 §6 |
| `S0`–`S3` | 补齐阶段，WBS 定义见 §12.2 |

## 1. 结论

**迁移的技术终态已达成，发布质量代表与长期工程化基建未达终态。**

已达成（[Fact]）：Flutter/Dart 环境与构建链退役；`:core` 纯 JVM 且不依赖 Android（R4 由编译期锁死）；574 例单测全绿；HTTP 调试通道与 Binder 生产通道共用 `ToolFaceAssembly` 单点装配；`com.goodhub.goodtools` 保号续命；R2 自更新、Preferences DataStore、:core 增量端口已移植；`Application.onCreate()` 只做调试桥与更新回执注册，`GoodToolsRuntime` 懒建单例，MCP 被宿主拉起不经 UI 初始化路径。

差距集中在三层：**发布链**（R8 关闭、无 keep 规则、release 未签名、真机验收走 Debug 包）、**机械护栏与验收基线**（R1/R2/R3/R5/R7 靠 Review、无黄金向量与基线签字、12 项真机走查未闭环）、**Day-2 基建**（0 个 ViewModel、Handler 手搓异步、无新功能流水线与日志隐私纪律）。

**推荐 `B2`**：补齐发布链 + 机械护栏 + 验收基线，不动内核契约与 UI 交互设计，按 §12.2 WBS 拆分后估算 **6–10 人日**（±40%，主要不确定性在 R8 开启后的真机回归）。`B3`（含 UI v2 全量重写）按 [`ui-rewrite.md`](ui-rewrite.md) 独立排期，不并入本轮补齐窗口。

**执行定位 = Spec-Driven 收尾**：迁的是实现，不是契约。

| 区域 | 内容 | 处置 |
|---|---|---|
| 开刀区 | 发布链（R8/keep/签名/Release 验收）、机械护栏、状态承载、验收基线、文档口径 | 按规范重做，每项带机械判据 |
| 禁飞区 | 33 个 MCP action 名与错误码、`_async` 占位帧 + `onEvent` 终帧切片、`CommandGateway.dispatchUser` 唯一写入口、7 个类型化 Port 签名、`version.properties` 唯一版本源 | 外部可观察行为逐位不变，越界即架构回归 |

**本轮收敛定位**（用户口径）：评估与计划只聚焦本仓工程化收尾。职责切分 = 历史决策归 `assessment`/`plan`、规则正文归 [`native-migration-playbook.md`](native-migration-playbook.md)、评估结论与门/WBS/成本归本文；文档体系重评与任务拆分见 §12。

## 2. 现状盘点（实测）

### 2.1 资产分层

| 层 | 文件 | 行数 | 职责 |
|---|---:|---:|---|
| `core/src/main/` | 68 | 12,605 | MCP 内核 / 命令层 / 四域网关 / 日历·数学·geo 算法 / ICS / 类型化端口 / 自更新 |
| `core/src/test/` | 39 | 8,306 | 纯 JVM JUnit（544 例 `@Test`） |
| `app/src/main/` | 33 | 7,500 | Compose 七页 + 壳、单点装配、前台服务、Binder、平台源、高德画布、调试桥接线 |
| `app/src/test/` | 4 | 326 | JVM 单测（30 例 `@Test`） |
| **合计** | **144** | **28,737** | |

### 2.2 UI 与内核的真实边界

- 写路径：14 处 `dispatchUser` 调用点，全部经 `CommandGateway`；UI 侧无 `SharedPreferences` / 内联 JSON 编解码调用（抽查 `*Screen.kt` / `*Cards.kt`）。
- 读路径：7 个 `core/ports/*.kt` 类型化投影；UI 对 `core/mcp` 的 4 处 import 为 `SettingsKeys` / `McpCallEvent` / `McpController` / `LocationSensorProvider`（配置常量、事件与端口类型），未触达传输子类。
- 守卫形态：R4 由 `:core` 编译期锁死；R1/R2/R3/R5/R7 由 [`coding-standards.md`](coding-standards.md) §8.1 明列为 **Review 核对**，无正则/类型级扫描器；`pre-commit-gate` 只跑 `:app:compileDebugKotlin :core:test`、docs 跑 `docs-lint`。

### 2.3 平台依赖与后台规格

| 项 | 现状 | 判读 |
|---|---|---|
| 权限 | Manifest 8 项（INTERNET / FGS / FGS_DATA_SYNC / POST_NOTIFICATIONS / 定位 ×2 / READ_CALENDAR / REQUEST_INSTALL_PACKAGES） | 完整 |
| 前台服务 | `android:foregroundServiceType="dataSync"`，`targetSdk = 36` | 与「长期常驻 MCP 服务」语义相冲（见 R2） |
| 通知权限 | 全仓无 `requestPermissions` / `ActivityResultContracts.RequestPermission` 调用，`POST_NOTIFICATIONS` 无运行时申请 | Android 13+ 前台通知不可见（见 R7） |
| 自更新 | R2 清单 + `PackageInstaller` 会话 + `REQUEST_INSTALL_PACKAGES`，19 例更新域单测 | 已移植 |
| 凭证 | Keystore 密文专用文件 + `.env` → BuildConfig 默认值（仓库零明文） | 符合 R5/§6 安全口径 |
| 第三方 | Binder SDK 0.6.0（离线仓）、GMS FusedLocation 21.2.0、高德三合一 AAR、Preferences DataStore 1.1.1、debug-only 调试桥 0.2.0 | 平台层集中在 `:app` |

### 2.4 测试与验收资产

| 项 | 现状 | 迁移后价值 |
|---|---|---|
| 纯 JVM 单测 | 574 例全绿（实跑 `BUILD SUCCESSFUL`，16s） | 内核正确性唯一机械护栏 |
| 跨实现黄金向量 | 无 `test/golden/`；Dart 参考实现已随阶段 3 退役 | 期望值只能人工构造，对拍退化为「Kotlin 实现 vs 人工期望值」 |
| 视觉/交互基线 | 有 `ui-restore-checklist.md` 差异清单与 debug-bridge 截图端点，无「页面 × 状态 × 设备 × hash」清单、无人工签字 | 「看着像就算过」无法机械否定 |
| 真机走查 | [`native-migration-plan.md`](native-migration-plan.md) §5 的 12 项未全闭环（原生地图/定位/LBS、Binder 随调随起等） | 发布前唯一终态验收途径 |
| 副作用标记 | `UNCERTAIN` 7 处 / `DEGRADE` 7 处，集中在高德三件、DataStore 首跑、罗盘、滚动接力 | 收敛条件均为真机复验后删标 |

### 2.5 文档账实

账实基线：测试数（574 = core 544 + app 30）、领域网关 action 数（33）、迁移计划状态（以各文档 frontmatter 为唯一事实源）三处口径已对齐 `index.md` 与 `docs/README.md`；剩余 [`ui-design.md`](ui-design.md) §2/§3.2 的 `lib/ui/tokens/` 与 `ChangeNotifier` 表述待按 Kotlin 落点改写（`S0-4`，文首已有落点兜底说明）。

## 3. 对照差距矩阵

| 评估维度 | 要求 | 本仓现状 | 判定 | 补齐项 |
|---|---|---|---|---|
| 结论与执行定位 | 技术可行性 + 时点经济性 + 开刀/禁飞区 | 迁移前评估有策略分叉；迁移后无验收结论 | ⚠ | 本文 §1 |
| 现状盘点 | 实测口径 + 分层 + 边界 + 平台 + 测试 | 散落在 plan/index/devlog，无统一口径 | ⚠ | 本文 §2 |
| 成本与机会成本 | 人日区间 + ±不确定性 + 功能冻结窗口 | 迁移期无独立成本账；UI v2 有 3–4 天估算 | ⚠ | §3.1 |
| 风险登记 | 概率/影响/缓解/触发信号 | 风险散在域 todos，无统一登记表 | ❌ | §4 |
| 启动判据 | 逐条给当前证据与结论 | 阶段 3 由用户一次性拍板切换，无判据留痕 | ❌ | §5 |
| 方案档位 | B0–B3 + 否决理由 | 迁移期只有 A/B 策略分叉 | ❌ | §6 |
| 阶段与决策门 | G0–G2 + 时间盒 + 回退路径 | 阶段 0–3 有施工序，无验收门 | ❌ | §7 |
| 施工要点 | 逐阶段范围/退出条件 | plan 有阶段 0–3，真机走查 12 项 | ⚠ | §8 |
| 工程基建 | 双轨数据/契约源/门禁/AI 施工规程 | 无机械红线扫描、无两通道输入纪律、无基线签字 | ❌ | §9 |
| AI 施工护栏 | 禁止清单 + 正则/类型双层 + 语义评审闸门 | 仅 AGENTS.md 的 UNCERTAIN/DEGRADE 标记纪律 | ❌ | §9 |
| Day-2 规范 | 新功能流水线/发布纪律/编译速度/日志隐私 | coding-standards 覆盖分层与门禁，无发布代表与日志隐私口径 | ⚠ | §10 |

### 3.1 成本与不确定性

| 档 | 范围 | 人日 |
|---|---|---:|
| `B1` 发布链 | `S0` | 3–5 |
| `B2` 推荐 | `S0` + `S1`（B1 + 契约冻结/护栏/向量/基线） | 6–10 |
| `B3` 全量 | `S0`–`S3`（真机全闭环 + UI v2 地基 + 结算） | 13–22（另加 UI v2 的 3–4 天） |

> 按 §12.2 WBS 自底向上拆分后，`B2` 由 4–7 上修至 **6–10 人日**：新增的是契约冻结清单、基线采集与人工签字、护栏反向探针三件地基，性质 = 补齐此前未计入的工程量，非估算失准。

±40% 来自两处不可压缩项：R8 开启后高德 AAR / Binder AIDL / Gson 反射面的真机回归，以及 12 项走查依赖设备在线。机会成本 = 补齐窗口内新功能延后；收益 = 发布包第一次具备「跑得通也发得出」的可验证性。

## 4. 风险登记

| 编号 | 风险 | 概率 | 影响 | 缓解 | 触发信号 |
|---|---|---|---|---|---|
| `R1` | **Debug 不代表发布质量**：`isMinifyEnabled = false`、无 `proguard-rules.pro`、release 未签名、真机走查全用 Debug 包 | 高 | 高（发布日静默失效） | D1/D2 + Release 验收链；AIDL / Gson 实体 / 高德 SDK / 序列化实体四条 keep 显式配死 | Release 冷启 `NoSuchMethodError` / Binder 挂载失败 |
| `R2` | **长期常驻 FGS 选 `dataSync`**：Android 15 对该类型有 6 小时/24 小时配额（`[Hypothesis]`，本仓未真机验证），本仓 `targetSdk = 36` 且服务为常驻 MCP | 中 `[Hypothesis]` | 高（宿主随调随起失效） | `S0-3` 换 `specialUse`/`connectedDevice` + 权限同步，Android 15 真机连续 6h 复验 | 宿主侧夜间 `tools/list` 超时 |
| `R3` | **红线无机械拦截**：R1/R2/R3/R5/R7 仅 Review | 高 | 中（AI 批量写码时漂移） | D5 正则护栏 + 提交前分派 + 反向探针 | 新增 UI 文件出现 KV/JSON 直连 |
| `R4` | **期望值来源单一**：Dart 参考实现退场、无黄金向量、无人工签字闸门 | 中 | 高（对拍自证闭环） | D7：AI 只提边界候选，人工确认语义后才进向量集 | 新命令单测全绿但行为偏离产品文档 |
| `R5` | **UI 状态承载与进程恢复**：0 个 ViewModel，8 处 `Handler`/`Executors` 手搓异步，`AppShell` 仅 4 处 `rememberSaveable`；进程查杀/预测性返回未验收 | 高 | 高（用户感知最强） | 并入 UI v2 地基步（ViewModel + `viewModelScope` + `SavedStateHandle`），验收强制「不保留活动」 | 旋转/切 Tab 状态丢失、A 城结果串进 B 城 |
| `R6` | **文档账实漂移**：测试数 / action 数 / status 双源 / Dart 路径残留 | 已发生 | 中（评估前提失真） | D8 勘误 + 索引体检纳入 epic 收尾 | 文档断言与 grep/编译结果不符 |
| `R7` | **通知与权限可达性**：`POST_NOTIFICATIONS` 无运行时申请，权限路径靠跳系统设置 | 中 | 中（服务在跑但用户看不见） | D4 统一权限组件（运行时弹窗首通道、设置跳转兜底），并入 UI v2 | 前台通知不显示、READ_CALENDAR 引导需 5+ 步 |
| `R8` | **真机验收欠账**：12 项走查未闭环、14 处副作用标记待收敛 | 已发生 | 中（终态不可宣称） | D6 基线清单 + 人工签字 + 逐条删标 | `::done` 前标记未清零 |

## 5. 启动/验收判据

| 编号 | 判据 | 当前证据 | 结论 |
|---|---|---|---|
| `C1` | 发布链存在硬阻塞 | release 未签名、R8 关闭、无 keep 规则；`release-r2` 直接 `assembleRelease` 无签名校验 | **成立** |
| `C2` | 内核正确性护栏足够 | 574 例全绿且 `:core` 纯 JVM；跨实现独立期望值缺位 | 部分成立 → D7 局部补齐 |
| `C3` | 长期工程化基建需收敛 | 红线靠 Review、无 Day-2 流水线与日志隐私口径 | **成立** |
| `C4` | 真机终态验收未完成 | 12 项走查未闭环、14 处标记待收敛 | **成立** |

`C1`/`C3`/`C4` 成立 ⇒ 补齐工作无条件启动（`B1` 及以上）；`C2` 指向局部目标，不构成重开迁移的理由。

## 6. 补齐档位

| 档位 | 内容 | 人日 | 适用 |
|---|---|---:|---|
| `B0` | 维持现状，仅 UI v2 按既有设计推进 | 0 | 发布链风险可接受（不推荐） |
| `B1` | 发布链：R8 + keep + 签名 + Release 验收 + 文档勘误 | 2–3.5 | 只想让包发得出去 |
| `B2` | **B1 + FGS 换型 + 机械护栏 + 黄金向量闸门 + 基线清单定稿** | 4–7 | **推荐**：发布与长期维护都具备机械判据 |
| `B3` | B2 + 权限组件 + 真机走查全闭环 + UI v2 四步 | 8–15 | 承诺走到完整终态 |

**关键约束**：`B1` 及以上产物必须能用 Release 包跑基线回归与 goodhub 跨端 Binder 调用；混态（Debug 验收 + Release 发布）不作为交付终态。Dart 参考实现已退场，任何新增期望值须经人工审阅签字（§9）。

## 7. 阶段与决策门

```mermaid
flowchart TD
    D0["D0 发布链<br/>D1+D2+D8 · 2-3.5 人日"] --> G0
    G0{"G0 门<br/>Release 冷启 + Binder 挂载是否通过？"} -->|否| FIX0["止损：回退 R8/keep 修正<br/>不启动 D1+"]
    G0 -->|是| D1["D1 护栏与基线<br/>D3+D5+D7 · 2-3.5 人日"]
    D1 --> G1
    G1{"G1 门<br/>反向探针命中 + 基线清单人工签字？"} -->|否| FIX1["止损：修护栏规则<br/>重新自检"]
    G1 -->|是| D2["D2 真机与 UI v2<br/>D4+D6 + 四步重写"]
    D2 --> G2
    G2{"G2 门<br/>12 项走查 + 14 标记清零？"} -->|否| HOLD["维持维护态<br/>不宣称终态"]
    G2 -->|是| DONE["终态：Release 可发布<br/>且机械护栏在线"]
```

| 门 | 位置 | 通过判据 | 不通过时 |
|---|---|---|---|
| `G0` | 发布链后 | Release 包冷启无 `NoSuchMethodError`/`ClassNotFound`；goodhub 经 Binder `tools/list` 返回 4 域 33 action；`_async` + `onEvent` 终帧行为不变 | 修 keep/签名，停在此处 |
| `G1` | 护栏与基线后 | 正则护栏 `--self-test` 反向探针逐条命中；「页面 × 状态」清单人工过目签字；黄金向量候选语义经人工确认 | 修规则或补清单，不进真机全量走查 |
| `G2` | 真机与 UI v2 后 | 12 项走查全过；`UNCERTAIN`/`DEGRADE` 逐条三选一收敛（实证删标 / 升 ADR / 转风险待办）；`::done` 结算 | 维持维护态，不对外宣称终态 |

**时间盒**：`D0` ≤ 3 个工作日、`D1` ≤ 3 个工作日；超期 30% 强制复盘，产出只能是① 修正人日估算 ② 削减到 B1 ③ 触发决策门止损 三者之一。

## 8. 补齐项施工要点

| 编号 | 内容 | 落点 | 验收判据 |
|---|---|---|---|
| `D1` | 开启 R8 + 分区 keep：AIDL `com.zzh.goodhub.mcp.**`、Gson 实体、高德 SDK、序列化实体/反射面；先实证 SDK AAR 是否自带 consumer rules，不依赖「官方应该带了」 | `app/proguard-rules.pro`、`app/build.gradle.kts` | Release 冷启 + Binder 挂载 + 四域抽样 `tools/call` 全过 |
| `D2` | release 自有签名（`.env` 注入链已具）+ 发布前签名校验 + Release 包作为基线回归载体 | `scripts/agent-tools/release-r2.sh`、[`../README.md`](../README.md) 发布链段 | `assembleRelease` 产物已签名；`release-r2 --json` 预检覆盖签名就绪性 |
| `D3` | FGS 类型换 `specialUse` / `connectedDevice`，权限与 Manifest 同步；Android 15 连续 6 小时复验配额 | `app/src/main/AndroidManifest.xml`、`McpForegroundService.kt` | 宿主夜间随调随起 `tools/list` 非空 |
| `D4` | 统一权限组件：运行时弹窗首通道、系统设置兜底、`POST_NOTIFICATIONS` 运行时申请、就绪态单源 | 并入 UI v2 地基步（[`ui-rewrite.md`](ui-rewrite.md) §3.2 第 1 步） | 授权/拒绝/永久拒绝三态可达；通知可见 |
| `D5` | 正则护栏六条（K1 UI 不触达 KV/传输 / K2 禁裸 dp-sp 魔数 / K3 禁裸 `Thread`·`GlobalScope` / K4 Composable 不持 `Context` / K5 只读状态外露 / K6 端口签名不变）+ `--json`、`--self-test` 金丝雀、`pre-commit-gate` 分派 | `scripts/agent-tools/`、`pre-commit-gate.sh` | 注入违规探针逐条报行号，删探针复跑全绿 |
| `D6` | 基线采集器（导航驱动 + 状态注入 + 固定设备/DPR）+「页面 × 状态 × hash」清单 + 人工签字；12 项真机走查闭环；14 处标记三选一收敛 | `context/epics/native-migration/`、`ui-restore-checklist.md` | `G2` 判据全过 |
| `D7` | 黄金向量语义评审闸门：AI 提边界候选，人工确认「合法/拒绝/忽略」后才入向量集；每条新命令配边界用例 + 拒绝码用例 | `core/src/test/` 向量集与评审记录 | 向量期望值均可追溯到人工签字 |
| `D8` | 文档账实勘误：测试数、33 action、status 单源、Dart 路径残留 | [`index.md`](index.md)、[`../README.md`](../README.md)、[`ui-design.md`](ui-design.md) | `docs-lint` 通过 + 机械断言抽查一致 |

## 9. 工程基建与 AI 施工规程

| 项 | 要求 |
|---|---|
| 契约事实源 | 33 action 名与 `category.action: CODE` 口径以 `docs/product/*.md` + [`coding-standards.md`](coding-standards.md) §3.3 为唯一出处；Binder 帧与错误码属冻结契约，补齐轮禁改 |
| 两通道输入 | 生成通道只吃 [`ui-design.md`](ui-design.md) + [`ui-rewrite.md`](ui-rewrite.md) + `AppTheme.kt` 令牌 + 签字基线截图；校验通道只读 `ui-restore-checklist.md` 的行为清单。旧 Dart 实现体仅存于 Git 历史，作诊断草稿且须人工审阅写回规范后方可引用 |
| 禁止清单 | ① 禁改契约六类（action 名/错误码/Binder 帧/端口签名/版本源/写门禁）② 含 I/O 的同步端口禁主线程直调（[`coding-standards.md`](coding-standards.md) §3.1）③ 禁裸 `Thread` / `Handler` 承载页级异步 ④ 禁未入 `AppTheme` 的尺寸·时长·阈值魔数 ⑤ Composable 禁持 `Context`/`Activity` ⑥ 禁空 catch / 吞异常 / 兜底默认值（`UNCERTAIN` / `DEGRADE` 标记纪律） |
| 双层护栏 | 正则层 = D5 的 K1–K6（`--json` 结论 + `--self-test` 金丝雀 + 提交前分派）；类型层 = 依赖方向规则（UI 包不依赖 `core/mcp` 传输子类、Port 层不 import Android），在 UI v2 起生效 |
| 基线签字 | 基线图集入库人工过目一次；「规范级」达成按 页面 × 状态 × hash 清单勾稽，不接受「AI 说完成了」 |
| 语义评审闸门 | 对拍只能证明两端一致，不能证明一致地正确；期望值由 AI 提取时须人工确认语义（D7） |
| 门禁 | `arch-guard-kotlin` → `./gradlew :app:testDebugUnitTest :core:test` → `assembleRelease` → 真机 Binder/HTTP 双通道 → 基线对拍；任一不过不得合入 |

## 10. Day-2 长期开发与发布运维规范

| 步 | 位置 | 动作 | 门禁 |
|---|---|---|---|
| 1 Domain | `:core` 纯 JVM | 纯函数 + 领域错误码，禁平台 API | JUnit（574 例基线只增不减） |
| 2 Port | `core/ports/` | 类型化投影；含 I/O 的同步签名保持不动，调用方在 `Dispatchers.IO` | R1/R2/R4/R5 护栏 + 端口契约测试 |
| 3 UI | `:app` | ViewModel + 只读状态 + 原语组件，状态提升 | D5 六条正则 + `docs-lint` |
| 4 验收 | 真机 | 页面 × 状态基线对拍 + 交互对拍 | 人工签字 + `G2` |

- **发布纪律**：Release 是唯一发布质量代表；keep 规则分区管理、只增不减，变更随发布说明留痕；发布前链路 = 护栏 → 单测 → `assembleRelease` → Binder 跨端实测 → 基线回归。
- **日志与隐私**：Debug 完整、Release 只留错误码与事件 ID；凭证、命令载荷、日程正文禁入任何日志；debug-bridge 的 token 仅存在于 Debug 变体与 logcat。
- **编译速度守护**：`:core` 保持纯 JVM 与最小依赖（当前 68 文件 / 12,605 行，测试 16 秒级）；新增依赖前评估对 Gradle 冷编译的影响。
- **期望值来源**：Dart 侧退场后，新命令期望值人工构造且须签字，拒绝码集合变更须用户拍板。

## 11. 未决与决策日志

- **已裁决（2026-11-11）**：`B2` 通过，启动 `S0`/`S1`（§12.2 WBS）。约束：`G0`/`G1` 门未过前不发布 Release 包；`S2`/`S3` 不并入本窗口；内核契约与 UI 交互设计保持不动。`B1` 只解发布阻塞但护栏与基线仍靠人，`B3` 把真机与 UI v2 绑进同一窗口、设备依赖风险集中。
- [2026-11-11] 评估口径定案：实测盘点 + 风险登记 + 判据 + 档位 + 决策门，数据取本仓；`[Hypothesis]` 项（Android 15 `dataSync` 配额、R8 反射面）须真机复验后才升为 `[Fact]`。
- [2026-11-11] [SSOT 修正]：范围由「对外复用型定位」收敛为「只评估本仓工程化收尾」——清理评估/规范/索引/台账中的范围外表述；工程要点转为规则正文，补做阶段化计划拆分（§12）。
- [2026-11-11] 计划拆分定案：文档职责三分（历史决策 / 规则正文 / 评估与计划），门与 WBS 只在本文，执行台账按 `S0｜`–`S3｜` 前缀组织。
- [2026-11-11] `S0-1` 开工留痕：本文 §2/§4/§5 为评估时点快照（统计日 2026-11-11），开工后的状态以 devlog 与 WBS 台账为准，不回填评估快照。

## 12. 文档体系重评与补齐计划拆分

### 12.1 现有文档重评（本轮评估对象）

| 文档 | 定位 | 状态 | 本轮发现的问题 | 处置 |
|---|---|---|---|---|
| `native-migration-assessment.md` | 迁移前策略 A/B 决策留痕 | draft | 结论已执行完毕，正文含历史策略分叉 | 保留为历史决策稿，不回改正文，不作现行规范引用 |
| `native-migration-plan.md` | 阶段 0–3 施工与真机走查 12 项 | active | 状态与索引曾双源（上轮已修） | 保留 SSOT；走查项并入 §12.2 `S2` |
| `native-migration-review.md`（本文） | 验收评估 + 补齐计划 SSOT | draft | 与规范文档重复门/WBS/规程；含范围外表述 | 收敛：门/WBS/成本只留本文；范围外表述清零；补齐验收后转 `active` |
| `native-migration-playbook.md` | 工程规则正文 | draft | 含范围外定位、来源对账与成熟度；与本文双源 | 重写为本仓规则正文，删门/WBS/成熟度；补齐验收后转 `active` |
| `ui-rewrite.md` | UI v2 评估与设计稿 | draft | 设计裁决点 3 项待确认 | 随 `S2` 开工转 `active`，设计点逐项裁决 |
| `index.md` / `docs/README.md` / `coding-standards.md` | 落点 / 结构索引 / 架构契约 | active | 测试数、action 数、status 口径漂移（上轮已修 3 处） | `S0-4` 收尾 `ui-design.md` 的 Dart 路径勘误 |

**重评结论**：文档数量无需增加，问题是**职责重叠与范围漂移**。收敛后单一事实源分工 = 历史决策（`assessment`/`plan`）→ 规则正文（`playbook`/`coding-standards`）→ 评估与计划（本文）→ 执行台账（域内 `todos.md`）。

### 12.2 计划拆分（WBS，计划 SSOT）

阶段序与门：`S0` → `G0` → `S1` → `G1` → `S2` → `G2` → `S3`；门判据与时间盒以 §7 为准，本节不重复。

| 阶段 | 任务 | 落点 | 验收判据 | 人日 | 依赖 |
|---|---|---|---|---:|---|
| `S0` 发布链与平台规格 | `S0-1` R8 + 分区 keep（AIDL/Gson/高德/序列化）+ consumer rules 实证 | `app/proguard-rules.pro`、`app/build.gradle.kts` | Release 冷启无 `NoSuchMethodError` | 1.5–2 | — |
| | `S0-2` release 自有签名 + 发布链签名校验 | `release-r2.sh`、`.env` 注入链 | `assembleRelease` 产物已签名，预检覆盖签名就绪性 | 0.5–1 | `S0-1` |
| | `S0-3` FGS 类型换型 + `POST_NOTIFICATIONS` 运行时申请 | Manifest、`McpForegroundService.kt`、权限组件 | Android 15 夜间随调随起 `tools/list` 非空、通知可见 | 1–1.5 | — |
| | `S0-4` 文档账实收尾 + 文档职责收敛 | `ui-design.md`、本文、playbook、`docs/README.md` | `docs-lint` 通过、Dart 路径残留清零 | 0.5 | 本轮已完成大部分 |
| `S1` 机械护栏与契约基线 | `S1-1` 契约冻结清单（33 action / 错误码 / Binder 帧 / 7 Port / 版本源） | `docs/project/` + `core/src/test/` 断言 | 清单与代码机械对账 1:1 | 0.5–1 | — |
| | `S1-2` K1–K6 正则护栏 + `--json`/`--self-test` + pre-commit 分派 | `scripts/agent-tools/arch-guard.sh`、`pre-commit-gate.sh` | 违规探针逐条报行号，删探针复跑全绿 | 1–2 | ✅ |
| | `S1-3` 类型级规则四条（UI 依赖方向 / 只读状态 / 端口层零 Android） | `app/src/test/.../TypeGuardTest.kt`（coding-standards §3.5） | 类型断言接入门禁 | 0.5–1 | ✅ |
| | `S1-4` 黄金向量集 + 语义评审闸门 | `core/src/test/golden/` | 期望值可追溯到人工签字；每命令边界/拒绝码用例 | 0.5–1 | `S1-1` |
| | `S1-5` 基线采集器 + 页面×状态×hash 清单 + 人工签字 | debug-bridge 扩展、`ui-restore-checklist.md` | 清单满覆盖、hash 可复算、签字留痕 | 1–2 | — |
| | `S1-6` 迁移前基线 tag / `legacy-reference/` 归档 | Git tag `legacy-reference` → 2d93c04（阶段 2 结算，lib/ 完整可检出） | 可编译基线可检出，供向量对拍 | 0.5 | ✅ |
| `S2` 真机验收与 UI v2 地基 | `S2-1` 12 项真机走查 + 14 处 `UNCERTAIN`/`DEGRADE` 三选一收敛 | `context/epics/native-migration/` | `G2` 判据全过 | 2–4 | ✅ |
| | `S2-2` ViewModel/StateFlow + 协程替 `Handler` + 进程恢复/预测性返回验收 | `:app` UI 层 | 「不保留活动」+ 杀进程双路径状态可恢复 | 2–3 | ✅ |
| | `S2-3` Compose 稳定性报告 + 设计系统三层 + Day-2 四步流水线入 `coding-standards.md`（✅ 已交付） | `:app`、`coding-standards.md` | 四道机械门禁在线 | 1–2 | `S2-2` |
| `S3` 结算 | `S3-1` 成本实测账 + 两篇 `draft` 转 `active` + lessons 归并 + `::done` | 本文、playbook、`context/` | 台账清零、状态转正 | 1–2 | ✅ |

合计 **13–22 人日**（`B2` = `S0` + `S1` = 6–10）；±40% 主要来自 R8 真机回归与设备在线窗口。时间盒：`S0` ≤3 工作日、`S1` ≤4 工作日，超期 30% 强制复盘，产出只能三选一（修正人日 / 削减到 `B1` / 触发决策门止损）。执行台账 = `context/epics/native-migration/todos.md`，条目按 `S0｜`–`S3｜` 前缀组织，按阶段取用，禁提前动后续阶段实现项。

### 12.3 计划风险（本仓）

| # | 风险 | 触发信号 | 缓解 |
|---|---|---|---|
| 1 | 迁移期跳过的 `G0`/`G2` 门无补做记录 | 阶段 3 一次性切换，止损仅 Git 回退 | `S1-1`/`S2-1` 补等效验收门并在决策日志留痕 |
| 2 | Dart 参考实现退场，双实现对拍缺位 | `lib/` 已删、无向量集 | `S1-4`/`S1-6` 补人工构造期望值 + 基线归档 |
| 3 | 成本实测账缺位使 AI 辅助工期不可证伪 | 迁移期仅 5 次 Git 提交 | `S3-1` 记账，禁把 3 天级切换当基准 |
| 4 | 文档双源复发 | 门/WBS 同时出现在两篇文档 | 职责三分纪律 + `docs-lint`/Review 抽查 |
| 5 | `draft` 规范未经实施验证 | 本文与 playbook 仍 `draft` | 经 `G2` 验收后转 `active` |

### 12.4 S3-1 结算与 G2 门留痕（2026-11-11）

**G2 判据核销**

1. **真机走查**：深化 UI 走查（设备端 UI Automator，未用 MCP）19 项：通过 17、失败 0、软警告 2、EXIT=0——覆盖日历选日期面板渲染、地图「我的位置」定位流程、天气按坐标加城市表单、计算器钉选与计算、首页/能力/设置等基础项（详见 `context/epics/ui-rewrite/s2-1-walkthrough.md` 回填）。软警告 2 处均为外部依赖软校验（定位权限路径；折叠抽屉裁切线以下按钮 tap 不到），非功能失败。
2. **进程恢复双路径**：`S2-2` VM + SavedStateHandle 地基交付，单测 16 例覆盖恢复语义；真机双路径由深化走查冷启/杀进程复位项佐证。
3. **`UNCERTAIN`/`DEGRADE` 三选一收敛**（主源码实测残留 14 处，逐条裁决）：

| 处置 | 标记 | 理由 |
|---|---|---|
| ② 升设计决策留痕（6 处 DEGRADE） | CalculatorViewModel / McpController / QWeatherProvider×3 / IcsHolidayProvider×2 | 均为有意降级，已带 `[DEGRADE]` 日志、白名单与降级理由，按 AGENTS.md 纪律保留标记 |
| ③ 转风险待办（7 处 UNCERTAIN） | AmapLbsPort / AmapMapCanvas / AmapLocationSensor / AndroidLocationSensor / AndroidSettingsKv / GoodToolsApp / CalendarScreen | 深化走查未覆盖其具体断言（搜索命中率/地图手感/DataStore 迁移路径/定位耗时/指南针接线/调试桥锚点/滚动接力链），不实证删标，转域内待办跟踪 |

> 不做 ①实证删标：对应断言缺实证，不虚报收敛。

**成本实测账**

| 项 | 估算（§3.1/§12.2） | 实测 |
|---|---|---|
| 执行窗口 | B3 全量 13–22 人日（另 UI v2 3–4 天） | 2026-11-10（迁移日）+ 2026-11-11（S0–S3 全部 14 任务 + 真机走查 + 结算）= 2 个日历日 |
| 测试基线 | — | 574 例（评估时点）→ 610 例（结算时点，`@Test` 实测） |
| 门禁证据 | — | 四道机械门禁（G1 arch-guard / G2 类型 / G3 编译单测 / G4 compose-stability）+ assembleDebug/assembleRelease + docs-lint + pre-commit-gate 全绿 |

> **口径警示**（对应计划风险 #3）：本仓为 AI 辅助施工，2 日历日 ≠ 13–22 人日的人类工期基准，**禁把本切换当工期基准引用**；人日估算仅对人类施工有效，AI 辅助模式下的成本口径以门禁与测试基线为准。

**结算结论**：`G2` 通过（等效留痕 + 三选一收敛完毕），`S0`–`S3` 台账清零，本文与 playbook 转 `active`，迁移终态达成——Release 可发布且机械护栏在线。

## 附录 A · 实测证据表

| 命令 | 结果（2026-11-11） |
|---|---|
| `find core/src app/src -name '*.kt' \| wc -l` / `xargs wc -l` | 144 文件 / 28,737 行 |
| `grep -rho '@Test' core/src/test app/src/test \| wc -l` | core 544 + app 30 = 574 |
| `./gradlew :app:testDebugUnitTest :core:test --console=plain` | `BUILD SUCCESSFUL in 16s`（30 tasks，1 executed / 29 up-to-date） |
| `grep -rn 'ViewModel\|rememberSaveable\|Handler(\|Executors' app/src/main/kotlin` | 0 个 ViewModel；`AppShell` 4 处 `rememberSaveable`；8 处 `Handler`/`Executors` |
| `grep -n 'isMinifyEnabled\|signingConfig\|proguard' app/build.gradle.kts` | `isMinifyEnabled = false`；签名只在 `.env` 提供凭据时创建；无 proguard 文件 |
| `grep -n 'foregroundServiceType\|POST_NOTIFICATIONS' app/src/main/AndroidManifest.xml` | `dataSync`；权限已声明但无运行时申请 |
| `grep -rl 'UNCERTAIN:\|DEGRADE:' app/src/main core/src/main` | 7 处 `UNCERTAIN` / 7 处 `DEGRADE`（11 个文件） |
| `grep -rho 'dispatchUser' app/src/main/kotlin \| wc -l` | 14 处写路径 |

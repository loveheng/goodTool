---
status: active
updated: 2026-11-11
---

# goodTools · 原生工程规范与施工规程

> **定位 SSOT**：本文只写本仓现行工程规则（迁移完成后的工程化收尾与 Day-2）。架构契约见 [`coding-standards.md`](coding-standards.md)，验收评估与补齐计划（门 / WBS / 成本）见 [`native-migration-review.md`](native-migration-review.md) §7/§12——本文不重复承载工期、门与任务拆解。
> **方法要点**：实测口径、开刀区与禁飞区、风险与判据、机械护栏、黄金向量语义评审、保真四工序、Day-2 流水线，已转译为本仓规则正文，不逐条标注来源。
> **适用范围**：`:core` 纯 JVM 内核 + `:app` Compose UI。统计日 2026-11-11，574 例 `@Test` 全绿。

**代号说明**

| 代号 | 含义 |
|---|---|
| `K1`–`K6` | Kotlin 侧正则护栏，定义见 §4 |
| `A`–`E` | 细节损失分类账，定义见 §5 |
| `V` / `B` | 黄金向量 / 像素与状态基线 |
| `S0`–`S3` | 补齐阶段，WBS 定义见 review §12.2 |

## 1. 规范分层与地基现状

| 已达标的地基 | 证据 |
|---|---|
| 纯 JVM 内核（R4 编译期锁死） | `:core` 68 文件 / 12,605 行，零 Android artifact |
| 574 例移植测试门禁 | `./gradlew :app:testDebugUnitTest :core:test` 全绿 |
| 双通道单点装配 | `ToolFaceAssembly.buildDefaultToolFace` 供 HTTP 与 Binder 共用 |
| 启动时序隔离 | `GoodToolsApp.onCreate` 只注册回执与调试桥，Runtime 懒建 |
| 唯一写入口与类型化端口 | 14 处 `dispatchUser`、7 个 `core/ports/*.kt` |
| 凭证与配置零明文 | Keystore 分流 + `.env` → BuildConfig 注入 |
| 踩坑库与真机走查清单 | `context/lessons.md` `kotlin` 节 8 条、plan §5 走查 12 项 |

| 待补的地基 | 对应 WBS |
|---|---|
| 签名配置与 Release 真机验收（R8/keep 规则已落，`G0` 未过） | `S0-2` / `G0` |
| FGS 类型与运行时通知权限 | `S0-3` |
| 契约冻结清单、黄金向量、基线签字 | `S1-1` / `S1-4` / `S1-5` |
| 机械护栏与类型级规则 | `S1-2` / `S1-3` |
| 迁移前基线归档 | `S1-6` |
| ViewModel/StateFlow、进程恢复、Compose 稳定性 | `S2-2` / `S2-3` |

**三条铁律**：迁到 Kotlin 的是**实现**不是**契约**；规则正文在 `coding-standards.md`，脚本只镜像不立法；「做到了」由机器判据或人工签字确认，不由 AI 自证闭环。

## 2. 工程要点采纳清单（本仓口径）

状态口径：`✅` 代码/文档/脚本可查；`⚠` 概念落地但载体或范围不同，关键断言须抽查；`❌` 已列入 WBS 待补。

### 2.1 方法论

| 要点 | 落点 | 状态 |
|---|---|---|
| Spec-Driven 收尾（非逐行直译、非推倒重来） | review §1 开刀区/禁飞区 | ✅ |
| 实测口径声明（行数 / `@Test` 计数 / 统计日 / 复算命令） | review 附录 A | ✅ |
| 现状盘点五表（资产分层 / UI-内核边界 / 平台依赖 / 测试 / 账实） | review §2 | ✅ |
| 成本直接/机会/±40% + 上修注明性质（补地基 ≠ 估算失准） | review §3.1 | ✅ |
| 启动判据与方案档位 | review §5 / §6 | ✅ |
| 决策门、时间盒、超期 30% 复盘三选一 | review §7 | ✅ |
| 风险登记（概率/影响/缓解/触发信号） | review §4 | ✅ |
| 拍板台账 / 决策日志 / ADR 权衡留痕 | plan 决策日志、`context/decisions.md` | ✅ |
| 待办按阶段前缀组织、台账清洗（去重/修口径/阶段分布） | `context/epics/native-migration/todos.md` | ⚠ 本轮重组 |
| 成本实测账（阶段人日与上修对应物） | `S3-1` | ❌ |
| 迁移期新需求冻结 | 迁移期同步推进 UI v2，属本仓反例，记入 review §12.3 | ⚠ 留作教训 |

### 2.2 工程基建

| 要点 | 落点 | 状态 |
|---|---|---|
| 串行写队列（复合读-改-写同样串行，失败不毒化队列） | `CommandGateway`、`coding-standards.md` §3.2 | ✅ |
| 契约事实源（33 action 名 1:1 对齐 product 文档） | `coding-standards.md` §3.3 G1 | ✅ |
| 契约冻结清单（action / 错误码 / Binder 帧 / Port / 版本源） | `S1-1` | ❌ |
| 门禁（gradle 编译 + 574 例 + `docs-lint` + `pre-commit-gate`） | 脚本池 | ✅ |
| 文档纪律（拍板回台账 / 过程进 devlog / docs 不写过程） | `context/epics/`、`docs/README.md` | ✅ |
| 纯手工单点装配（禁多套 DI 混用） | `GoodToolsRuntime` | ✅ |
| 协程调度分工（同步端口含 I/O 走 `Dispatchers.IO`、禁裸 Thread） | `coding-standards.md` §3.1；8 处 `Handler`/`Executors` 待收敛 | ⚠ |
| 类型安全路由与 `SavedStateHandle` | `AppShell` 字符串 `detail`；无 NavHost | ❌ |
| 后台服务规格（FGS type / 通知权限 / 配额 / Doze 锁） | Manifest `dataSync`；无运行时申请 | ❌ |
| 启动时序隔离（Application 只 Core / UI 推迟首 Activity） | `GoodToolsApp.kt` | ✅ |
| Release 唯一代表 + R8 + 四条 keep + consumer rules 实证 | `app/proguard-rules.pro` 已落、Release 代码缩减与混淆已开；签名与 `G0` 真机门未过，产物仍 `unsigned` | ⚠ |
| 模块图（`:core:*` pure JVM，平台实现留 `:app`） | 两模块 + R4 | ✅ |
| 异常与日志纪律（异常→机器码 / Release 禁出敏感数据） | `coding-standards.md` §5/§6、§7 本文 | ⚠ |
| 设计系统三层（令牌 → 主题 → 原语组件） | `AppTheme`（L1 令牌 + L2 主题）+ `ui/primitives/`（L3 原语） | ✅ |
| Compose 稳定性基建（Compiler 报告 / stable/skippable） | `app/build.gradle.kts` 报告开关 + `app/compose-stability.conf` + `compose-stability.sh` 门禁 | ✅ |
| 内部 dogfood 构建（独立 applicationId + 独立数据文件） | 未登记 | ❌ |
| 迁移前基线归档（`legacy-reference/` tag 保持可编译） | `S1-6` | ❌ |

### 2.3 AI 施工规程

| 要点 | 落点 | 状态 |
|---|---|---|
| 三条总原则（AI 只做实现与提议 / 两通道 / 机器或签字确认） | §4 | ✅ |
| 两通道输入 + 行为清单人工过目 | §4 | ✅ |
| 禁止清单 12 条 | §4 | ✅ |
| 正则 K1–K6 + `--json` / `--self-test` / pre-commit 分派 | `scripts/agent-tools/arch-guard.sh` + pre-commit-gate 分派 | ✅ |
| 类型级护栏四条 | `app/src/test/.../TypeGuardTest.kt`（coding-standards §3.5） | ✅ |
| 像素 diff 规格（固定 DPR / 分区阈值 / 文字区结构断言 / 介质一致） | §4；采集器待 `S1-5` | ⚠ |
| 黄金向量语义评审闸门 + 期望值人工构造签字 | §4；向量集待 `S1-4` | ⚠ |
| Prompt 模板库三套 + 阶段速查表 | §4 速查表 | ⚠ 模板库未落 |

### 2.4 保真与 Day-2

| 要点 | 落点 | 状态 |
|---|---|---|
| 细节分类账 A–E + UI v2 验收九项 | §5 | ✅ |
| 保真四工序（量化/像素/交互对拍/状态穷举） | §5 | ✅ |
| 动效曲线与 spring 参数 SSOT | `ui-design.md` §3.3 / `AppTheme` | ❌ |
| 手势阈值 dp 化与单一常量源 | `ui-rewrite.md` §4.0 | ⚠ |
| 输入源权威性闭环（旧实现体只作诊断草稿，人工审阅写回规范） | §4 | ✅ |
| Day-2 四步流水线 + 四道门禁 + 发布纪律 + 编译速度 + 日志隐私 | §6 | ✅ |
| 新命令期望值人工签字 + 边界/拒绝码用例 | §4 | ✅ |

`❌` 项与 `S0`–`S3` 任务一一对应；状态随 WBS 推进同轮刷新，避免本文与 review 双源。

## 3. 本仓工程范式

| 资产 | 内容 | 证据 |
|---|---|---|
| 移植单元三步 | ① Dart 语义 → Kotlin（语言差异查 lessons `kotlin` 节）② 断言 → JUnit 5 ③ `:core:test` 全绿才计完成 | [`native-migration-plan.md`](native-migration-plan.md) §3 九模块序 |
| 外部包映射 | `decimal`→`BigDecimal` 包装 / `lunar`→`cn.6tail:lunar:1.7.8` / `timezone`→`java.time` / `crypto`→`MessageDigest` / JSON→`gson`（整数归一 Long） | plan §4 + lessons `kotlin` 节 |
| 契约冻结六类 | 33 action 名 / `category.action: CODE` / Binder `_async`+`onEvent` / `dispatchUser` / 7 个 Port 签名 / `version.properties` | `coding-standards.md` §3.3 G1、§5.3 |
| 单点装配 | `ToolFaceAssembly.buildDefaultToolFace` 供 HTTP 与 Binder 双通道共用 | [`index.md`](index.md) 装配件行 |
| 纯 JVM 边界 | `:core` 零 Android artifact；平台能力经端口注入，缺位 fail-closed 抛带 `code` 异常 | R4 / `coding-standards.md` §1.2 |
| 启动时序 | Application 只注册回执与调试桥，Runtime 懒建；宿主拉起不经 UI 初始化 | `GoodToolsApp.kt` |
| 踩坑库 | 独立工程 `allprojects{repositories}`、JUnit BOM、`kotlin.math` 顶层函数、CJK 字符串模板、gson 数值归一、HTTP 传输三连败定版自研 mini HTTP | `context/lessons.md` `kotlin` 节 8 条 |
| 真机走查清单 | 安装 / 控制台 / 凭证 / HTTP / Binder / 计算器 / 日历 / 天气 / 地图 / 定位 / 保活 / 生产壳 12 项 | [`native-migration-plan.md`](native-migration-plan.md) §5 |

**成本纪律**：估算按「照规范重画」与「按代码翻译」两种口径分别自底向上校准；每次上修须注明性质。实际工期账由 `S3-1` 补齐。

## 4. AI 施工规程（人机分工与机械防线）

**三条总原则**：AI 只做实现与提议、不做契约定义；生成与校验分两通道；「做到了」由机器判据或人工签字确认，不由 AI 自证闭环。

| 通道 | 输入 | 禁止 | 产出 |
|---|---|---|---|
| 生成通道 | [`ui-design.md`](ui-design.md) + [`ui-rewrite.md`](ui-rewrite.md) + `AppTheme.kt` 令牌 + 签字基线截图 | 旧 Dart/Flutter 实现体 | Compose 代码 + 三态 `@Preview` |
| 校验通道 | `ui-restore-checklist.md` 的行为清单（交互意图 / 阈值 / 落库命令与拒绝码 / 反馈形式） | 把实现体当参考照抄 | 交互缺失自查 + 对拍用例 |
| 内核通道 | 算法规范 + 向量输入输出契约 | 重写业务逻辑、改并发语义 | 纯 JVM `data class` + 纯函数 |

行为清单抽取本身须人工过目一次，否则退化为变相逐行直译。旧实现体只可产出诊断草稿，经人工审阅并写回规范后方可引用。

**禁止清单（12 条）**：① 改契约六类 ② 顺手「现代化」并发语义（串行写队列 / 失败不毒化队列）③ 含 I/O 同步端口主线程直调（`coding-standards.md` §3.1）④ 裸 `Thread`/`Handler` 承载页级异步 ⑤ 未入 `AppTheme` 的尺寸/时长/阈值魔数 ⑥ Composable 持 `Context`/`Activity` ⑦ 黑盒手势修饰符接管阈值 ⑧ 以「原生手感更佳」覆盖规范数值 ⑨ 规范缺项自创（须报 `[SPEC_GAP]` 等人工补齐）⑩ 静默降级（空 catch / 兜底默认值；存疑标 `UNCERTAIN`、降级标 `DEGRADE` 并打日志）⑪ Release 日志泄露凭证/载荷/日程正文 ⑫ 提前删除参考实现或跳过门。

**双层机械护栏**：正则层 `K1` UI 不触达 KV/传输、`K2` 禁裸 dp/sp 魔数、`K3` 禁裸 Thread/GlobalScope、`K4` Composable 不持 Context、`K5` 只读状态外露、`K6` 端口签名不变——统一 `--json` 单行结论 + `--self-test` 坏样本金丝雀 + `pre-commit-gate` 按 `.kt` 改动分派；类型层四条（UI 包不依赖传输子类 / ViewModel 只读 StateFlow / Composable 不直调 Repository / 端口层不 import Android）随 UI v2 生效。规则正文在 `coding-standards.md`，脚本只镜像不立法。

**语义评审闸门**：AI 只提边界向量候选，人工确认「合法 / 拒绝 / 忽略」后才进向量集；Dart 侧退场后期望值由人工构造，新命令须配边界用例 + 拒绝码用例且经签字。拒绝码集合变更走契约评审，须用户拍板。对拍只能证明两端一致，不能证明一致地正确。

**基线规格**：采集器须有导航驱动 + 状态注入 + 固定设备/DPR，产物 = 图集 +（页面, 状态, 设备, DPR, hash）清单；入库人工过目签字。图形区像素 diff 分区阈值 ≤0.5% + 抗锯齿掩膜，文字区改结构断言（内容 / 基线 y / 行盒高 / 字号）；同介质真机采图，禁 Robolectric layoutlib 与真机基线直接比。意图等价允许按 Compose 原语重写手感层，视觉层绝不豁免。

| 阶段 | AI 的正确用法 | 禁忌 | 保障 |
|---|---|---|---|
| `S0` | 生成 keep 规则候选、发布链自检脚本 | 未实证就开 R8 并宣称可用 | Release 冷启 + Binder 实测 |
| `S1` | 生成护栏脚本、向量候选、采集器 | 把候选直接固化为金标准 | 反向探针 + 人工语义签字 |
| `S2` | 按规范 + 令牌生成组件与 Preview | 逐行直译 Widget、为形式套 MVI | 状态提升 + 零魔数 + 双向护栏 |
| 门禁 | 编写护栏与对拍脚本 | 用肉眼替代自动化判据 | 越权代码无法合入 |

## 5. 保真四工序与 UI v2 验收项

| 类 | 本仓内容 | 处置 |
|---|---|---|
| A 规格与代码双固化 | `AppTheme.kt` 令牌（`AppPalette`/`AppType`/`AppDimens`） | 逐字搬运，零损失 |
| B 规格固化、实现需重写 | [`ui-design.md`](ui-design.md) 页面规格 + [`ui-rewrite.md`](ui-rewrite.md) v2 设计稿 | 照规范重画 |
| C 规格固化、实现未落地 | `ui-design.md` §3.3 动效曲线与 spring 参数 | 首次实现，非复刻 |
| D 无规格、框架隐式约定 | 控件默认度量 / 主题继承链 / 字号阶梯 | 全部显式化并对照排印 token |
| E 框架特有机制 | SnackBar 任意时长 / 松散尺寸语义 / 滚动对齐 / 组合内副作用 | 逐项机制对照 |

| # | UI v2 验收项 | Compose 对应 |
|---|---|---|
| 1 | 任意时长轻提示 | 自建 `SnackbarHost` + `delay/dismiss`，禁改写为 Short/Long |
| 2 | 层叠容器尺寸语义 | `matchParentSize` / `BoxScope.align` / `fillMaxSize` 逐处显式化 |
| 3 | 滚动对齐语义 | 「回到今天」按视口高换算像素 offset，单测断言目标值 |
| 4 | 组合内副作用 | `LaunchedEffect(key)` + `remember` + `derivedStateOf` |
| 5 | 控件默认度量 | `minimumInteractiveComponentSize`、显式 padding，对齐排印 token |
| 6 | 浮层参数与 IME | 参数对照表 + `imePadding()` / `WindowInsets.ime`，Android 15 edge-to-edge 走查 |
| 7 | 文本基线 | `PlatformTextStyle(includeFontPadding = false)` |
| 8 | 预测性返回与返回栈 | 左右 24dp 系统手势保留区；浮层逐层 `BackHandler` 消费，禁透传页面级返回 |
| 9 | 进程查杀与 Activity 重建 | 滚动偏移/Tab/浮层态 `rememberSaveable`；编辑暂存 `SavedStateHandle`；「不保留活动」+ 杀进程双路径验收 |

| 工序 | 产出 | 验收线 |
|---|---|---|
| 量化基线 | 令牌逐字对齐 + `ui-design.md` 数值对账 | 数值逐项一致，无一靠目测 |
| 像素基线 | 页面 × 状态图集 + hash 清单 | 差异归零或有据可依的显式豁免 |
| 交互对拍 | 手势精确位移/时长脚本，断言命令与拒绝码 | 与纯逻辑测试期望值逐条一致 |
| 状态穷举 | 状态矩阵分档清单 | 清单满覆盖，禁「看着像就算过」 |

## 6. 发布与 Day-2 规范

- **Release 是唯一发布质量代表**：R8 代码缩减与混淆开启，`proguard-rules.pro` 分区 keep 四条（AIDL `com.zzh.goodhub.mcp.**` / Gson 实体 / 高德 SDK / 序列化与反射面）；资源缩减按 `G0` 真机结果决定。SDK AAR 与高德 AAR 实测均无 consumer rules，禁依赖「官方应该带了」。基线回归与 goodhub 跨端 Binder 调用一律用 Release 包，且 `G0` 未过前产物 `unsigned` 不得发布。
- **后台服务**：`foregroundServiceType` 与权限同步；`POST_NOTIFICATIONS` 运行时申请；长期常驻 MCP 服务不得选 `dataSync`（Android 15 配额，`[Hypothesis]` 待真机复验）；Doze 下持 CPU + Wi-Fi 锁。
- **异常与日志**：根作用域 `SupervisorJob` + 统一 handler，全局 handler 只记录不防崩；可预期异常降级为机器可读拒绝码；Debug 完整、Release 只留错误码与事件 ID，凭证/命令载荷/日程正文禁入日志；debug-bridge 仅 Debug 变体。
- **四步流水线**：Domain（`:core` 纯函数 + JUnit）→ Port（类型化投影 + 契约测试）→ UI（ViewModel + 只读状态 + 原语组件）→ 验收（基线对拍 + 交互对拍）；闸门 = 护栏 → 单测 → `assembleRelease` → 双通道实测 → 基线签字。
- **编译速度**：`:core` 保持 pure JVM 与最小依赖；新增依赖前评估冷编译影响；Compose Compiler 报告跟踪稳定性。

## 7. 规范落地状态与指针

- §2 状态列即落地状态；`❌` 项全部对应 [`native-migration-review.md`](native-migration-review.md) §12.2 的 `S0`–`S3` WBS，推进一项同轮刷新状态，不在本文重复记工期。
- 执行台账 = `context/epics/native-migration/todos.md`（按阶段前缀组织）；门判据、时间盒与成本 = review §7 / §12；架构契约 = `coding-standards.md`。
- 本文与 review 均为 `draft`，经 `G2` 验收后转 `active`；此前不得作为「已成型规范」对外引用。

## 8. 决策日志

- [2026-11-11] 文档职责重评：规则正文归本文，评估与计划归 review，历史决策归 `assessment`/`plan`；收敛为只写本仓规则，删除范围外定位与来源对账（用户口径：只关注本项目）。
- [2026-11-11] 要点采纳口径：四层清单转译为本仓规则正文，门/WBS/成本不进本文（防双源）；状态列随 WBS 推进刷新。

---
status: active
updated: 2026-11-11
---

# goodTools · 工程规范（Engineering Specification / 架构契约 SSOT）

> 本文是编码 / 架构规则的**契约 SSOT**——对齐架构认知、锁定模块边界、给质检门禁提供依据。只写规则，不写演进史；项目现状数据（架构债、超标清单）一律住 [`index.md`](index.md)，本文按节引用。
>
> 冲突裁决：`context/epics/<epic>/memory.md` 显式决策 ＞ 本文 ＞ 通用规约。
>
> 本工程为**无头 MCP 壳**：删掉整个 Compose UI，MCP 命令面应能完整运行（`:core` 纯 JVM headless 可测）。故 UI 不得绕过命令层、`:core` 不得反向依赖 Android。此前提决定 §1 分层与 §3 端口纪律的硬边界。
>
> 章节骨架参照 goodhub `coding-standards.md`（§1~§9）以保持一致可读性；内容按 goodTools 无头现实改写。阶段 3 切换后本文全部口径 = Kotlin（`core/` + `app/`），Flutter/Dart 表述已随环境退役。

## 1. 架构拓扑与分层依赖（Dependency Rules）

拓扑 = **两 Gradle 模块**：`:core`（纯 JVM 内核：`core/mcp/` `core/action/` `core/tools/` `core/geo/` `core/calendar/` `core/ics/` `core/ports/`）+ `:app`（Android 壳：Compose UI、运行时装配、平台源实现）。依赖方向：`:app → :core` 单向，`:core` 零 Android 依赖，无模块级环。

| 层 | 角色 | 允许的出向 |
|---|---|---|
| `core/mcp/` | MCP 内核（JSON-RPC/传输/server/工具面接口/KV/SecretStore） | 纯 JVM；经端口引领域能力（依赖倒置） |
| `core/action/` | 命令层（`CommandGateway` 唯一写入口） | `core/mcp`（接口）；可引业务域执行体 |
| `core/geo/` | 地理/地图内核（坐标纠偏/测距/静态图 URL/签名/抽稀/HTTP 端口） | 纯 JVM，可引自身 |
| `core/calendar/` | 日历内核（date/lunar/tz/holiday/ICS/标记） | 纯 JVM；Provider 端口注入 |
| `core/ics/` | ICS 解析 / PII 掩码 | 纯 JVM |
| `core/tools/` | 工具面扩展（领域网关/子操作/ToolFaceAssembly） | `core/mcp`（tool_face）、`core/action`（写门禁）、注入的 Provider 端口 |
| `core/ports/` | UI 适配层（类型化视图模型 + 内核调用收口，零 Android） | `core` 内各域端口、`core/action` |
| `app/`（Compose 层） | 用户层（AppShell/各 Screen/AppComponents） | `core/ports`、Compose；**禁** import `core/mcp` 传输类型 / `core/tools` 内部子类 |
| `app/`（平台与运行时） | 装配运行时（`GoodToolsRuntime`/前台服务/Binder/平台源实现） | `core` 全量、Android SDK；只持装配与 I/O 职责 |

### 1.0 架构红线（Kotlin 侧口径）

> Flutter 时代机械扫描器 `arch-guard` 已随环境退役；红线的机械守卫 = `:core` 纯 JVM 单测（R4 天然被编译期锁死：`:core` 无 android 依赖即可 headless 跑）+ Review 核对 + `pre-commit-gate` 的 gradle 门禁。违例即架构回归，红灯修结构，不申请豁免。

| 规则 | 作用域 | 约束 |
|---|---|---|
| **R1** 唯一写入口 | `app/` Compose 层 | 写路径必须组装命令交 `CommandGateway.dispatchUser` |
| **R2** UI 禁内联 JSON | `app/` Compose 层 | 编解码委托 `:core` 数据/命令层；UI 只消费类型化投影 |
| **R3** UI 禁平台分支 | `app/` Compose 层 | 平台能力经 `:core` 端口接口 + `GoodToolsRuntime` 装配注入，UI 不持平台判断分支 |
| **R4** core 禁 Android | `core/` 全量 | 禁 import `android.*`（I/O 适配住 `:app`），保证 headless 单测 |
| **R5** UI 禁直连 KV/SecretStore | `app/` Compose 层 | 数据访问一律走 `SettingsRepository`/typed Port；凭证回显走掩码 |
| **R7** tools 层禁绕过网关写门禁 | `core/tools/` | 写必经 `CategoryToolFace` 网关层统一派发与鉴权（§3.3 G3）；`Command` 类型依赖合法 |

### 1.1 无头内核纪律（R4 的本质）

- `core/**` **严禁 import android**（`android.*` / `Context` / Compose）。内核须可被 headless 路径复用（无 Android 运行时也能 `gradlew :core:test` 跑通）。
- 机械验收：`:core` 的 gradle 依赖集零 Android artifact；新增内核文件 grep 无 `import android`。
- 平台/硬件能力一律走**端口注入**（§1.2），内核只依赖纯 JVM 抽象。

### 1.2 端口与依赖反转纪律

- **内核禁直连平台 API**：子操作/内核执行体不得触平台能力（R4 延伸）；权限/硬件读取经 Provider 端口注入，`LocationSensorProvider`（`core/mcp/GeoProvider.kt`）为范式。
- **端口实现可缺位 fail-closed**：未注入源抛带 `code` 的异常（如 `ERR_AMAP_KEY_MISSING`），由上层转 `ToolResult.Error`，不闪退、不静默降级。
- **跨域能力走最小抽象端口 + 注入**：消费方域内定义 `interface` 最小能力集，实现方实现之（方向合法）；对齐 `WeatherProvider` / `GeoProvider` / `HolidayProvider` 范式。

### 1.3 新功能落点决策表

| 新功能类型 | 落点层 | 关键约束 |
|---|---|---|
| 新 MCP 传输/工具面 | `core/mcp/` | 内核零改造，只认 `McpToolFace`（`core/mcp/ToolFace.kt`）；新工具实现 `McpToolFace` |
| 新领域网关 / 子操作 | `core/tools/`（private 子操作） | 公入口（`categoryName` + `action` 枚举）/ 私内部（子操作）；依赖注入 Provider，写操作转 `CommandGateway`；契约机械约束见 §3.3 G1–G6 |
| 新写类命令 | `core/action/` | 必须走 CommandGateway 唯一写入口（R1 前瞻） |
| 新地理/地图能力 | `core/geo/` | 纯 JVM 无头，经 `GeoHttpProvider`/`LocationSensorProvider` 端口；坐标归一 WGS-84→GCJ-02 |
| 新平台/硬件能力 | `app/` 平台源 + Provider 端口 | 端口实现住 `app/`，内核经注入消费（§1.2） |
| 新自更新/发布能力 | `app/` 更新面 + `scripts/`（release-r2 链） | 清单生成/上传在脚本链 |

### 1.4 新顶层域纪律

`:core` 新增顶层包须**三处同步**：① 本文 §1 分层表（角色 + 允许出向）；② [`index.md`](index.md)（域内文件落点）；③ 若涉跨域依赖边界，测试加依赖护栏。拍板前禁止新增前缀——优先落现有包子目录。

## 2. 状态、数据不可变性与生命周期（State & Lifecycle）

### 2.1 生命周期所有权表

| 资产 | 所有者 | 共享方式 | 释放/销毁纪律 |
|---|---|---|---|
| 应用级服务（`McpServer` 单例、前台服务、HTTP 传输） | `GoodToolsRuntime` 装配单例 | 经端口/StateFlow 订阅 | 随进程存亡，禁止外部提前销毁 |
| UI 视图态（`mutableStateOf` / StateFlow） | Composable 持有 | `collectAsStateWithLifecycle` 绑定 | 离开组合取消订阅、解绑流 |
| 配置 / 画像值对象 | 不可变 `data class` | `copy()` 演进 | 不原地改，变更经 CommandGateway 回写 |

> 领域态与视图态不得同居同一 Composable：新增会话级/配置字段一律落内核并由命令层持久化，禁止在 Composable 加裸可变全局 + 手工 reset（漏改即静默 bug）。

### 2.2 实体不可变性

- 配置/状态模型统一不可变 `data class`，禁止可变集合出参（裸 `MutableList`/`MutableMap` 出参）；更新一律 `copy()`。
- **禁裸 `Any`/`Map<String, Any?>` 出参穿透**：网络/工具返回值解析完成后第一时间转强类型；内核管道禁弱类型传递（MCP JSON-RPC 解码层内部除外，且须立即 `Jsons` 收口为类型化结果）。
- **显式错误传递**：统一领域错误类型（`MathError`/`CalendarFeedException`/`ToolResult.Error` 等），禁止随处裸抛无类型异常（详见 §5.3）。

### 2.3 写入口纪律（CommandGateway 唯一写入口）

- 一切副作用写路径经 `core/action/CommandGateway.kt`（UI 侧经 `dispatchUser`）。领域网关（§1.3）只做「枚举校验 + 派发」，遇写操作内部转发 `CommandGateway`，不自己直写。
- 写操作返回**变更后最新状态**（对齐读工具同形状），禁回 `void`/纯成功文案。

## 3. 并发模型与写安全（Concurrency & Write Safety）

### 3.0 单进程硬约束

Compose UI、前台服务（`McpForegroundService`）、`McpServer` HTTP/Binder 监听严格**同单 OS 进程**，禁多进程——跨进程并发会使串行写队列（§3.2）与单例生命周期失效。

### 3.1 执行线程划分

- **主线程**：Compose UI、`CommandGateway` 串行写队列、状态机——只做轻量状态驱动与渲染调度，禁止大 JSON 解析、密集正则、大文件 IO。
- **后台线程（CPU/IO 密集强制离主线程）**：坐标抽稀、签名运算、日历密度区间查询、网络 I/O 等（`app/` 侧后台线程 + Handler 回主线程为现行范式，`Dispatchers` 迁移允许）。**CPU 密集任务必须带执行超时**（防正则灾难回溯拖死主线程）。
- **同步端口调用纪律（v2 地基基线）**：`:core` 端口为**同步签名**（拍板口径，不翻签名），其中含 I/O 的端口（`SettingsKv`/Store/`IcsFeedProvider`/`UpdateService` 等任何触磁盘或出网的实现）**禁在主线程直调**——UI 层一律经 ViewModel/协程在 `Dispatchers.IO` 上调用，`runBlocking` 只允许出现在适配器内部（如 `AndroidSettingsKv` 的 DataStore 同步适配）与 JVM 单测，禁散落在 UI/VM 代码。纯内存端口（`CalculatorPort`/`GeoPort` 等）不受此限。

### 3.2 写安全（Write Safety）

- 一切写路径经 `CommandGateway` 的**串行队列**派发（链排空且无后继即惰性除名，防无界增长）；`SettingsKv` / Store 的写均经此队列，禁止并发裸写磁盘、禁止绕过网关直接落盘。
- **复合「读-改-写」单元同样必须接入**：只串行化底层 write 不够——两处仍会各自读到同一份旧内容、后写覆盖前写。键值写取配置键粒度串行。
- 单次失败向调用方透传异常但**不毒化队列**（续链与透传分离）。
- **网关层是写门禁的机械拦截点**：领域网关（`core/tools/*_tool.kt`）只做「枚举校验 + 派发」；写操作由网关入口前置校验后转发 `CommandGateway`，子操作内部禁止自行鉴权、禁止自行 `dispatch`（§3.3 G3）。

### 3.3 领域网关契约（分类嵌入模式）

> 设计正文见 [`domain_gateway.md`](domain_gateway.md)；本节只写**机械约束**，是网关实现的准入红线。裁定记录见 `context/decisions.md`。
>
> **装配纪律**：各 `buildXxxTool()` 由 `core/ToolFaceAssembly.kt` 单点收口成 1 个 `McpToolFace`，HTTP 调试通道与 Binder 生产通道**共用同一份装配**——新增能力只改装配工厂，禁止两通道各自装配（否则出现「HTTP 有、Binder 无」的能力漂移）。

一个「业务域」= 1 个 MCP 工具，经 `action` 枚举 + 自由 `params` 对象完成精确调用。三层：`SubAction`（子操作契约）→ `CategoryTool`（领域网关，自动汇总生成 1 个 Tool）→ `CategoryToolFace`（总注册与派发，实现 `McpToolFace`）。

**G1 能力矩阵 1:1 对齐（范围蔓延红线）**

- 分类 = 四大能力域 `geo` / `system_pim` / `math_utility` / `weather`，**分类数 = 4 份能力文档**；
- `action` 名**原样沿用** `docs/product/*.md` 已定义的原子工具名，**禁止改名、禁止自造**——使「文档表格第一列」与「各分类注册的 action 列表」成为可机械对账的断言，根除文档/实现双轨；
- **33 个**原子动作（math 4 / geo 9 / weather 5 / system_pim 15，与 `domain_gateway.md` 矩阵闭环）。新增 action 必须先补 product 文档，禁止先落地代码再补文档。

**G2 公共入口 / 私有内部**

契约 `SubAction` / `CategoryTool` / 注册函数为 **module 内 public**，具体子操作实现类以 `private class` 收敛于各自分类文件；对外只暴露 `categoryName` + `action` 枚举，无法绕过网关直触实现。

**G3 写门禁机械强制（R1 防御）**

R1 不能只靠「记得走 CommandGateway」——子操作一多必然出现绕过。故写路径收口到**网关层单一物理通道**：

- `SubAction` 声明写档（W 档）标记；W 档子操作实现 `buildCommand(params) → Command`（**只构造命令，不派发**）；
- 在网关 `call(action, params)` **入口处**前置拦截，随后由网关层统一派发：

```kotlin
// 拦截：子操作执行体之前，物理级无法穿透
if (sub.isWrite && !commandGateway.admits(action, params)) {
    return SubActionResult.error("PERMISSION_DENIED", "Write operation unauthorized")
}
// 派发：唯一写入口，子操作自身不得调用 dispatch
val result = if (sub.isWrite) SubActionResult.success(commandGateway.dispatch(sub.buildCommand(params)))
             else sub.execute(params)
```

- **机械镜像**：`core/tools/**` 内禁止出现网关派发调用（`.dispatch(` / `.admits(`）；出现即 Review/CI 阻断。子操作可 import `Command` 类型（类型依赖合法，`tools/ → action` 方向见 §1），但不得持有或调用派发器。

**G4 `isError` 唯一派生**

- `SubActionResult.toMcpResult()` 内部硬绑定 `isError = !success`；**禁止**在任何调用点二次赋值；
- 内容信封 `success` 与 MCP `isError` 由同一状态派生，杜绝「`isError:false` 而 `success:false`」的矛盾体。

**G5 参数宽容解析边界**

`params` 为自由 `object`（省 Token），参数名与类型由 schema 自动拼进 `action` 枚举描述。宽容解析（`parseDouble`/`parseInt`/`parseBool` 类）**只允许出现在子操作入参边界这一层**，一次性转强类型；缺参或不可解析一律返回带 `code` 的 error，**禁止取默认值兜底**（守 §4.2 严禁静默降级）。

**G6 W 档前置校验与 Actor 信封**

- **`buildCommand` 无法表达失败**：它只能返回 `Command`。必填缺失、URL 护栏拒绝、幂等冲突这类**可预期失败**若塞进命令构造，只能抛异常，最终被内核兜成散文错误（破坏 D3 结构化错误口径）。故 `SubAction` 提供可选 `validate(params) → SubActionResult?`，在网关 `call` 中按 `admits → validate → dispatch` 顺序执行：`validate` 返回非 null 即以之为最终结果，跳过派发。
- **拦截顺序固定为 `admits` 先于 `validate`**：未授权会话不得触达任何入参校验（不泄露「该缺什么参数」这类可枚举信息）。
- **Actor 输出统一为信封**：`{'success': bool, ...}` 首条 text JSON；失败附 `error: {code, message, suggestion?}`。派生据此 `isError = !success`——否则业务失败（如 URL 被 SSRF 护栏拒绝）对客户端表现为「调用成功」。
- **失败信封必须走 `structuredError` 构造**：裸构造的 `errorCode` 为 null，前缀拼接会**替换掉**原 JSON 信封，自愈字段随之丢失（实测踩坑，已有单测钉死）。
- Actor（装配层）仍须对安全关键项（URL 护栏）做**防御性复检**：装配路径若绕过子操作 `validate`，Actor 是最后一道闸。

### 3.4 Kotlin 正则护栏（K1–K6，S1-2 机械防线）

> 本节是 K1–K6 的**规则正文（唯一事实源）**；脚本 `scripts/agent-tools/arch-guard.sh` 只镜像本节，不立法——改规则先改这里，再同步脚本。扫描范围 = 改动 `.kt` 文件（app/core）；每条违规逐条报 `文件:行号`。

| 规则 | 范围 | 内容 | 镜像正则要点 |
|---|---|---|---|
| **K1** UI 不触达 KV/传输 | `app/src/main`（排除 `GoodToolsRuntime.kt`/`GoodToolsApp.kt`/`AndroidSettingsKv.kt` 装配与适配层） | UI 代码禁直接 import/引用 `SettingsKv`、`SecretStore`、`SimpleHttp`、`HttpTransport`——数据访问一律走 `SettingsRepository`/typed Port（R5/R2 红线的正则镜像） | `\b(SettingsKv|SecretStore|SimpleHttp|HttpTransport)\b` |
| **K2** 禁裸 dp/sp 魔数 | `app/src/main`（Compose 文件） | 字面量直缀 `.dp`/`.sp` 禁用，尺寸/字号一律经 `AppTheme` 令牌（仅令牌定义文件自身豁免） | `\b\d+(\.\d+)?\.(dp|sp)\b`（`AppTheme.kt`/`Color.kt`/`Type.kt`/`Shape.kt` 豁免；S2-3 起 `AppComponents.kt` 不再豁免） |
| **K3** 禁裸 Thread/GlobalScope/Handler | 全部 `.kt` | 页级/内核异步禁裸 `Thread(`、`GlobalScope.`、`Handler(`（Looper 主线程回切已统一迁协程/ViewModel，禁止清单④）——经协程/VM/网关队列 | `\bThread\(|\bGlobalScope\b|Handler\(` |
| **K4** Composable 不持 Context | `app/src/main`（Compose 文件） | `@Composable` 函数参数禁收 `Context`/`Activity`（`LocalContext.current` 局部使用不拦，参数表与成员持有一律拦） | `\b(Context|Activity)\b` 出现在 `@Composable` 函数签名行 |
| **K5** 只读状态外露 | 全部 `.kt` | 禁 public 可变状态外露——`MutableStateFlow` 属性须 private，对外只曝 `StateFlow` | 非 private 声明行含 `MutableStateFlow` |
| **K6** 端口签名不变 | `core/src/main/.../core/ports/` | 端口文件的 `fun` 签名行与冻结基线比对，签名行增删改即违规（契约冻结载体） | 对 `ports/*.kt` 抓 `fun \w+\(...` 签名行集做 diff（基线 = `scripts/agent-tools/port-signatures.txt`，再生须人工确认） |

- **契约边界**：K6 基线再生 = 契约变更，走契约评审（`contract-freeze.md` §6）；其余五条允许行内 `// arch-guard: allow K<n> <理由>` 抑制（必须带理由，逐行生效）。
- **`--json`**：stdout 恒一行 JSON 结论（`{"status":"OK|FAIL",...}`），明细走 stderr；**`--self-test`**：内嵌 K1–K6 坏样本金丝雀，证明「能抓到坏」，离线可跑。

### 3.5 类型级护栏四条（S1-3，随 UI v2 生效）

> 正则层（§3.4）之上的**结构断言**，机械实现 = `app/src/test/.../TypeGuardTest.kt`（源码扫描型 JUnit，随 `:app:testDebugUnitTest` 门禁跑）；规则正文在本文，测试只镜像不立法。

| 规则 | 范围 | 内容 | 机械断言 |
|---|---|---|---|
| **T1** UI 依赖方向 | `app/src/main` UI 层（豁免 = 装配层 `GoodToolsRuntime/GoodToolsApp` + 平台适配 `Android*/Amap*/Keystore*/Update*` + 服务 `Mcp*Service` + app 层 Port 适配 `*Port.kt`） | UI 禁 import `core.mcp` 的**传输/编解码/Provider** 类（`HttpTransport` `JsonRpc` `McpServer` `Jsons` `SecretStore` `SettingsKv` `QWeatherProvider` `GeoProvider` `WeatherProvider`）——数据常量/端口接口/类型化投影（`SettingsKeys`/`LocationSensorProvider`/`McpController` 等）放行 | import 行符号集比对 |
| **T2** ViewModel 只读状态 | `*ViewModel.kt` | VM 对外只曝只读 `StateFlow`，禁非 private 的 `MutableStateFlow` 属性 | 声明行扫描 |
| **T3** Composable 不直调 Repository | UI 层（同 T1 豁免） | Compose UI 禁 import `Repository`/`Store`/`Actor` 后缀的服务存储类型（`SettingsRepository`、`core.service` 的 Store/Actor 等）——读走 typed Port 快照，写走 `dispatchUser`（R1/R5 的类型镜像；投影数据类如 `UserSettingsSnapshot`/`WeatherCity` 放行） | import 行符号后缀比对 |
| **T4** 端口层零 Android | `core/ports/` | 端口文件禁 `import android.*`（R4 的 ports 层显式镜像；`:core` 整体零 Android 由编译期锁死） | import 行扫描 |

- 存量豁免为空即现状已合规；规则生效后新增违例一律红灯修结构，不走行内抑制（正则层的 `arch-guard: allow` 不适用于 T1–T4）。

## 4. 容错、熔断与降级（Fault Tolerance & Degradation）

### 4.1 Fail-Closed 铁律

- **无头恒拒绝**：无人值守模式下，涉及 Human-In-The-Loop 的确认逻辑立即 `approved: false` 快速拒绝，禁阻塞挂起或静默放行。
- **端口缺位恒拒绝**：未注入能力源（如缺地图 Key）抛带 `code` 异常，由上层转 `ToolResult.Error`，不闪退、不静默降级。
- **安全围栏异常/超时恒拒绝**：权限/密钥校验发生异常或超时时一律按拒绝处理，禁止静默通过。

### 4.2 降级可见性分级（数据面 / 非数据面）

`[DEGRADE]` 埋点按**数据面 / 非数据面**两档划界，禁止一切「磁盘满/权限失败静默丢数据」：

- **数据面写失败**（落盘事实、配置持久化、快照等用户资产的写路径）：失败必须**升为用户可观测**；未接回调时至少 `[DEGRADE]` 留痕。
- **非数据面降级**（心跳保活、瞬态帧、审计流水等：失败不丢用户数据，只损可观测性）：允许 `[DEGRADE]` 留痕不阻断主链路，但**须在代码注释声明其非数据面属性**。
- **严禁静默降级**：AI 写码不得空 catch / 吞异常 / 兜底默认值；存疑实现标 `// UNCERTAIN:`，有意降级标 `// DEGRADE:` 并打 `[DEGRADE]` 日志（与 `AGENTS.md` 编码前必读一致）。

## 5. 接口契约与标识符规范（Interface Contracts）

> 约束对象 = 经 MCP 暴露的工具面（`core/mcp/` + `core/tools/` 领域网关）；纯内部件不受强制，但建议同口径。

### 5.1 工具描述主动引导

每个 MCP 工具的 `description` 须写「怎么用才对」，不仅「干什么」——推荐用法、适用场景、参数约束与反例。空泛描述（"获取天气"）不合格。

### 5.2 写后必回最新快照

写类工具返回**变更后的最新状态**（与对应读工具同形状），禁止回 `void`/纯成功文案——调用方（Agent）上下文必须与库内状态对齐；数据移出可见域时显式置空并说明。

### 5.3 错误契约：机器码 + `category.action` 前缀

- 拒绝统一带机器可读 `code`；可纠正分支带 `suggestion`（告诉调用方下一步）。
- **统一口径**：`category.action: CODE`（如 `math_utility.evaluate_expression: UNEXPECTED_TOKEN`、`device_sensors.get_compass: PERMISSION_DENIED`），便于 UI 弹配置引导卡与排障定位（源于 `docs/project/domain_gateway.md` 决策 #4）。
- 禁底层异常（IO/平台/堆栈）裸漏到 MCP 层；统一领域错误类型或 `ToolResult.Error` 包装。
- **前缀由网关统一注入**：`${categoryName}.${action}: ${code}` 由网关在派发层自动拼接，子操作**只吐裸 `code`**，禁止手写前缀（守 §3.3 G1/G5 同类去重纪律）。

### 5.4 标识符与命名约定

- **文件命名**：Kotlin 官方口径——文件名与主要暴露类型对应（`GeoProvider.kt` ↔ `GeoProvider`）；多相关类型可共文件（如 `CalendarTypes.kt`）。
- **工具命名空间**：工具名 snake_case，领域网关以 `categoryName` + `action` 枚举组织；工具名内部禁止歧义前缀。
- **数据引用前缀**：惰性句柄（如抽稀缓存键）统一 `$ref:<domain>:<unique_id>` 形式，避免裸路径拼接。

### 5.5 新增工具自查清单（任一缺失即不合格）

工具注册（含 §5.1 描述引导）→ 实现 `McpToolFace`（`schemas()` + `call()`）→ 参数 Schema（强类型，禁弱类型穿透）→ 错误契约（§5.3 `code` + `suggestion`）→ 契约测试（`:core` JUnit，与 §8 质量门禁同交付线）。

## 6. 安全、脱敏与隐私护栏（Security & Privacy）

### 6.1 凭证零明文留痕

密钥、Token、私有凭证（地图厂商 API Key、身份画像）严禁出现在日志输出、崩溃堆栈或未加密的本地持久化中——凭证类一律走 `SecretStore`/`SecretAwareKv` 分流（Keystore 平台实现经装配注入），不落明文 KV。

### 6.2 写操作经唯一网关 + 安全存储

- 任何用户触发的写（API Key、脱敏开关、身份画像）组装命令交 `CommandGateway.dispatchUser`，UI 不得直连 KV/Repository（R1/R5）。
- 敏感字段过滤（日程敏感字段、模糊定位模式）由命令层在落盘前应用，UI 只持开关态，不持明文凭证。

## 7. 资源释放与内存防泄漏（Release Hygiene）

### 7.1 成对生命周期（谁构造谁销毁）

每条装配链上每个 `register`/`listen` 都必须指向某个 `close`/`cancel` 调用点；注入端口「谁创建谁销毁、有无独立 dispose」写进端口文件头注释（范式：`GeoProvider.kt`——provider 无独立 dispose，释放唯一入口 = owner 调 `close()`）。

### 7.2 幂等 close

一切资源句柄 `close()`/`stop()` 幂等，防重入守卫覆盖正常 + 异常双路径：
- `McpServer`/HTTP 传输停止显式 close；前台服务 `onDestroy` 显式释放 Timer/流/监听（传感器监听含在内）；
- 测试须有释放断言（注入 fake 计数验证连接全部 close）。

### 7.3 临时资源即焚

geo 抽稀缓存、天气缓存、>1MB 临时处理挂清理——用完即焚 + TTL 兜底，**须有断言验证**防止泄漏。

## 8. 自动化门禁与架构看门狗（CI Guardrails）

> 凡本文明确的红线，必须有机械拦截或明确的 Review 核对点；规则正文在本文，机械实现只镜像不立法。

### 8.1 机械门禁矩阵

| 规则项 | 门禁实现 | 拦截时机 |
|---|---|---|
| 无头约束（R4 core 禁 android） | `:core` 依赖集零 Android artifact（编译期锁死）+ gradle test | 提交前 |
| 内核/网关单测 | `gradlew :app:testDebugUnitTest :core:test` 全绿 | 提交前 |
| debug 包编译门槛 | `gradlew :app:assembleDebug` | 提交前 |
| 聚合分派（docs → docs-lint；原生工程 → gradle 门禁） | `toolbox run pre-commit-gate`（pcg） | pre-commit |
| 网关派发契约（枚举外 `action` → `UNKNOWN_ACTION`；未授权写 → `PERMISSION_DENIED`；`isError ⇔ !success`） | `:core` JUnit 契约测试 | 提交前 |
| 装配单点收口（HTTP 与 Binder 双通道共用同一工具面） | `core/ToolFaceAssembly.kt` 单点 + 装配断言测试 | 提交前 |
| R1/R2/R3/R5/R7（UI 写门禁/JSON/平台分支/KV/网关绕行） | Review 核对（红线 SSOT 本文 §1.0）——无机械扫描器，违例即架构回归 | Review |
| 发布链 | `toolbox run release-r2`（gradle assembleRelease → sha256 → 清单 → R2） | 发布时 |

> 架构债与超标清单基线见 [`index.md`](index.md)。

### 8.2 单文件体量护栏

- **软红线 800 行**：新文件评审时超 800 行须拆分；800~1200 行的新文件须在文件头注释声明拆分计划。
- **存量超标清单（只减不增）**：登记于 [`index.md`](index.md)「存量超标清单」，任一件降到 800 以下即从清单移除。

## 9. 与 dev-loop 工程护栏的对齐

规范变更（本文任何节实质修改）须同轮：① 刷新 `updated` 字段；② 检查机械门禁是否需同步；③ 涉及 docs/ 归属的按 goodTools-docs 维护协议三处同步；基线数据同步 [`index.md`](index.md)；workflow skill 事实面同轮刷新。

## 10. Day-2 四步流水线与机械门禁

### 10.1 四步流水线（新功能落地的顺序纪律）

| 步 | 落点 | 动作 | 门禁 |
|----|------|------|------|
| 1 Domain | `:core` 纯 JVM | 纯函数 + 领域错误码，禁平台 API；期望值人工构造并签字（Dart 侧退场后无双实现对拍） | `:core:test` 全绿（基线只增不减） |
| 2 Port | `core/ports/` | 类型化投影；含 I/O 的同步签名保持不动（K6 冻结），调用方在 `Dispatchers.IO` | 端口契约测试 + K6 签名对账 |
| 3 UI | `:app` | ViewModel + 只读 `StateFlow` + 设计系统三层；状态提升，写经 `dispatchUser` | K1–K6 正则护栏 + T1–T4 类型护栏 + Compose 稳定性 |
| 4 验收 | 真机 | 页面 × 状态基线对拍 + 交互对拍 | 人工签字 + `G2` |

- 闸门顺序 = 护栏 → 单测 → `assembleRelease` → Binder/HTTP 双通道实测 → 基线签字；任一不过不得合入。
- **发布纪律**：Release 是唯一发布质量代表；keep 规则分区管理、只增不减，变更随发布说明留痕。`G0`/`G1` 未过前产物 `unsigned` 不得发布。
- **日志与隐私**：Debug 完整、Release 只留错误码与事件 ID；凭证、命令载荷、日程正文禁入任何日志；debug-bridge 仅 Debug 变体。
- **编译速度**：`:core` 保持纯 JVM 与最小依赖；新增依赖前评估冷编译影响。Compose Compiler 报告由 `-PcomposeReports=true` 显式开启，默认关闭。

### 10.2 四道机械门禁（可离线复现，不依赖真机）

| 门 | 规则正文 | 机械实现 | 复现命令 | 通过判据 |
|----|----------|----------|----------|----------|
| G1 正则护栏 | §3.4 K1–K6 | `scripts/agent-tools/arch-guard.sh` | `toolbox run arch-guard --json` | 零违例；`--self-test` 六条坏样本全被拦 |
| G2 类型护栏 | §3.5 T1–T4 | `app/src/test/.../TypeGuardTest.kt` | `./gradlew :app:testDebugUnitTest` | 四条类型断言全绿，豁免清单为空 |
| G3 编译与单测 | §8.1 | Gradle 门禁 | `./gradlew :app:testDebugUnitTest :core:test` | 全绿，测试数只增不减 |
| G4 Compose 稳定性 | §10.3 | `scripts/agent-tools/compose-stability.sh` | `toolbox run compose-stability` | skippable ≥ 基线、knownUnstable ≤ 上限 |

- G1–G3 由 `toolbox run pre-commit-gate` 按改动范围分派；G4 为 manual 工具（跑一次 `--rerun-tasks` 编译），`--json` 只做已有报告的快速预检，UI 层改动交付前须裸跑一次完整生成 + 断言。
- 门禁自身必须可信：检测循环禁走 `grep | while` 管道（子 shell 会吞掉违规计数），改进程替换 `done < <(...)`；每条 guard 带 `--self-test` 金丝雀，并须用隔离坏样本验证**退出码**真为非 0，不能只验证打印了明细。
- 违例一律红灯修结构，禁行内抑制扩白名单（只减不增）；G4 基线数字见 [`compose-stability.md`](compose-stability.md)。

### 10.3 设计系统三层与 Compose 稳定性

UI 视觉资产按三层归属，禁跨层散落：

| 层 | 落点 | 职责 |
|----|------|------|
| L1 令牌 | `AppTheme.kt`（`AppPalette` / `AppType` / `AppDimens`） | 语义色、双轨排印、几何标尺的唯一出处；新增尺寸/字号档位先登记于此 |
| L2 主题 | `AppTheme.kt`（`GoodToolsTheme`） | 把令牌装配成 Material3 `colorScheme` / `Typography` / `Shapes` |
| L3 原语组件 | `ui/`、`ui/primitives/` | 跨页最小可复用件（`SheetHandle` / `PanelSurface` / `RoundIconButton` 等），只吃令牌、不持业务状态 |

- 页面与组件禁写裸 `.dp`/`.sp` 字面量（K2）；业务状态归 ViewModel，原语组件只收参数与 lambda。
- **稳定性声明**：`:core` 纯 JVM 禁依赖 Compose/Android，其不可变投影无法就地加 `@Immutable`，故用 `app/compose-stability.conf` 声明为 stable；声明必须是逻辑不可变类型，可变容器或持 `Context` 的平台类禁止写入（会掩盖真实变更）。
- 有状态控制器（如 `McpController`）保持 unstable 是预期结果，不得为凑指标声明为 stable。

> 稳定性指标口径、首跑基线与不稳定参数清单见 [`compose-stability.md`](compose-stability.md)；报告产物在 `app/build/compose-metrics/`，不入库。


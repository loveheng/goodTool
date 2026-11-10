---
status: draft
updated: 2026-11-09
---

# goodTools · Flutter → 安卓原生迁移评估文档（修正版）

> **结论（修正）**：技术可行，但「移除 Flutter」存在一个不可回避的分叉，决定成本与风险差 2 倍：
> - **策略 B（推荐）**：MCP 内核留 Dart（headless 引擎）+ UI/插件全原生 ≈ **2~3 人月**，内核零风险；
> - **策略 A**：内核 + UI 全量移植 Kotlin（唯一能拆 Flutter 引擎的路）≈ **4~6 人月**，内核高正确性风险。
>
> **决定性事实**：本仓产品本体是 **headless MCP 服务端**，MCP 内核（~13k 行纯 Dart）当前就跑在 **FlutterEngine 内**（`McpBinderService.initEngine()` 建独立 headless FlutterEngine 执行 `mcpBinderMain()`）。Dart 在 Android 上只能经 Flutter 引擎运行——**「拆引擎」与「留 Dart 内核」二者不可兼得**，这是整个迁移的核心前提。

## 1. 现状盘点（含测试与外部包基线）

| 维度 | 数据 | 对迁移的影响 |
|---|---|---|
| Dart 业务代码 | 117 文件 / ~26.2k 行 | 内核+service ~13k（产品本体）；UI ~10.6k（占 40%） |
| **MCP 内核** | `mcp/`(2.3k)+`tools/`(5.6k)+`geo/`(0.7k)+`action/`(0.3k) | **产品本体**，正确性关键（见 §3 修正评级） |
| **测试基线** | **635 tests 全过**（arch-guard R1~R8 门禁） | 内核正确性的**唯一护栏**；任何 Kotlin 移植必须同步移植/复验 |
| **外部 Dart 包** | `lunar` / `timezone` / `decimal` / `crypto` | 仓内无源码；移植 = 翻包内算法或找 Kotlin 等价物（lunar 1900–2100 农历/节气、timezone DST 是重算法） |
| 原生层现状 | `MainActivity` + `McpBinderService`(304 行) + `SecretStoreChannel` + `SystemCalendarChannel` | 保活/凭证/系统日历已是原生 MethodChannel，**替换插件的成熟范式已存在** |
| 平台依赖插件 | `flutter_foreground_task` / `geolocator` / `flutter_map` / `shared_preferences` / `path_provider` / `package_info_plus` | 均有原生对应物（ForegroundService / FusedLocation / AMap\|MapLibre / SharedPreferences / Context / PackageManager） |

## 2. 决定性技术真相（评估核心前提，草稿遗漏）

1. **内核跑在引擎里**：MCP 服务端不是「纯逻辑库」，它当前由 headless `FlutterEngine` 承载（`DartExecutor` 执行 `mcpBinderMain`）。生产通道（goodhub 经 Binder 拉起）与调试通道都依赖这个 Dart VM。
2. **Dart 无法脱离 Flutter 引擎在 Android 运行**：`dart compile exe` 只产桌面/服务端二进制，不针对 Android。Android 上 Dart 永远经 Flutter 引擎（`libflutter.so` + AOT `libapp.so`）加载，headless 模式也不例外（仍 `new FlutterEngine`）。
3. **推论**：
   - 想**拆掉 Flutter 引擎** ⇒ 内核必须**离开 Dart**（移植 Kotlin/JVM）——这是**策略 A**；
   - 想**保住 Dart 内核** ⇒ 引擎必须**保留**（headless，仅为 Dart VM）——这是**策略 B**；
   - 二者不可兼得。「移除 Flutter 依赖改为原生」这句话，在 Android 上必须二选一。

## 3. 分模块难度（修正内核评级）

| 模块 | 行数 | 策略 A 难度 | 策略 B 难度 | 说明 |
|---|---|---|---|---|
| MCP 内核（mcp+tools+geo+action） | ~8.9k | 🔴 高 | ⚪ 不动 | **草稿误评 🟢 低**：含 Decimal 精确表达式求值器（`0.1+0.2=0.3`）、11 量纲单位换算、RFC5545 ICS+RRULE 展开、农历/节气、时区 DST——全为正确性关键逻辑，非机械直译 |
| 外部包算法（lunar/timezone/decimal） | 包内 | 🔴 高 | ⚪ 不动 | 仓内无源码，须翻包内算法或引入 Kotlin 等价物（Joda 仅覆盖时区，农历/节气无现成等价物） |
| service 层 | 3.7k | 🟡 中 | 🟢 低 | 逐个核对 MethodChannel；B 下仅把 3 个 Flutter 插件换原生 channel，其余不动 |
| UI 层（ui/） | 10.6k | 🟠 中高 | 🟠 中高 | 两策略都重写 Compose；B 下 UI 成为 MCP server 的 RPC 客户端（消费内核结果，非直连 Dart 对象） |
| 635 tests | — | 🔴 高 | ⚪ 保留 | A 须移植内核相关测试到 Kotlin 作门禁；B 下 635 tests 原样继续护栏 |

## 4. 风险清单（修正）

| 风险 | 等级 | 对策 |
|---|---|---|
| **内核正确性漂移**（Decimal 精度/农历/RRULE/DST 重实现） | 高（仅 A） | 仅 B 可规避（内核不动）；A 下以移植后的内核测试为门禁逐条复验 |
| **635 测试移植**（A 独有） | 高 | 内核相关测试先行移植，作为移植验收门禁 |
| **外部包算法无等价物**（lunar 农历/节气） | 中高（仅 A） | 先翻 calendar 域（业务最重），lunar 算法逐函数移植 + 表驱动测试 |
| headless 引擎数据流重接线（B） | 中 | UI 经现有 JSON-RPC/Binder 协议消费内核，UI=RPC 客户端；MethodChannel 编解码各写兼容测试 |
| flutter_map → 原生地图（两策略共有） | 中 | 高德原生（GCJ-02 对齐，Key 审核）vs MapLibre（开源自持，瓦片源自建）——见 §7 |
| flutter_foreground_task → 原生前台服务 | 中 | 已有 `McpBinderService.kt` 底子，核对 Doze 下 CPU/Wi-Fi 锁等价性 |

## 5. 推进顺序（按策略）

### 策略 B（推荐）：内核留 Dart + 全原生 UI/插件

```
阶段 0  原生骨架收口：前台服务 + R2 自更新 + SecretStore 收口为纯 Kotlin 模块
        （McpBinderService 保留，继续承载 headless Dart 内核）
阶段 1  geo 页试点：flutter_map → 原生地图 Compose，验证「UI 作为 MCP server RPC 客户端」接缝
阶段 2  批量替换：weather / calendar / calculator / dashboard / settings（Compose，消费 ui_ports 投影口径）
阶段 3  插件清退：geolocator/flutter_foreground_task/flutter_map 全部换原生 channel；
        主壳 UI 由 Flutter 切 Compose，headless 引擎保留（仅 Dart VM）
```

### 策略 A：全量 Kotlin 移植

```
阶段 0  原生骨架收口（同 B）
阶段 1  内核移植：MCP 内核 + 外部包算法 → Kotlin，635 内核测试同步移植（验收门禁）
阶段 2  UI 重写：Compose（同 B 阶段 2）
阶段 3  拆 Flutter 引擎：Gradle 剥离 libflutter/libapp，applicationId 不变（com.goodhub.goodtools 保号）
```

## 6. 推荐（基于「深度系统集成」动机）

**推荐策略 B。** 理由：
1. 「深度系统集成」的收益点全在**系统集成面**——保活（ForegroundService）、定位（FusedLocation）、地图（原生）、凭证（Keystore）、UI（Compose 无障碍/平台组件）。**MCP 内核是业务逻辑，不承担系统集成**，移植它对「系统集成」目标**零额外收益**，却引入最高的正确性风险。
2. B 在系统集成面**完全达成**深度集成，成本减半（2~3 月 vs 4~6 月），且**不破坏 635 测试护栏**。
3. A 唯一多做的事 = 拆掉 Flutter 引擎本身，这只有在你有**硬性约束**（如「APK 内不允许第三方运行时」「包体/安全策略要求零外部 VM」）时才值得。

**若你确有「零 Flutter（含引擎）」的硬约束 → 选 A**，但须接受 4~6 人月 + 内核高正确性风险 + 635 测试移植。

## 7. 拍板结论（2026-11-09）

1. **【核心分叉】已选策略 A**（全量 Kotlin 移植，真无 Flutter 引擎）。理由：用户确认要彻底移除 Flutter（含引擎）。代价 = 4~6 人月 + 内核高正确性风险 + 635 测试移植，已接受。
2. **地图引擎 = 高德原生 SDK**（GCJ-02 原生对齐，与现有 REST/静态图内核坐标系一致；Native Key 申请周期见执行计划）。

> minSdk 现状 = **34**（MCP 插件 SDK 硬约束，见 index.md §4.3）。
> 执行细节见 `docs/project/native-migration-plan.md`（策略 A 分阶段执行计划）。

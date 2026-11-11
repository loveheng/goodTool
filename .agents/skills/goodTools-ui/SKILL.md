---
name: goodTools-ui
description: goodTools UI（用户层）开发与规范落点：Material 3 工业控制台视觉纪律、无头架构红线指针与验收要求。改 app/ Compose 页面、加组件前必读；规范正文 SSOT = docs/project/ui-design.md。
---

# goodTools · UI Skill（用户层）

> **规范正文 SSOT**：[`docs/project/ui-design.md`](../../../docs/project/ui-design.md)（Material 3 工业控制台风格；无头架构约束以 Kotlin 侧红线 R1–R7 为准）。本 Skill 只负责**代码落地纪律与防腐化门禁**，不复制设计正文；工程规则正文（分层/平台边界/门禁）在 `docs/project/coding-standards.md`，命令唯一出处 = goodTools-workflow skill——三者均只留指针，防双源。

## 关键落点速查

| 关注点 | 规范出处 | 代码落点 |
|---|---|---|
| 架构红线（R1 写门禁 / R2 内联 JSON / R3 平台分支 / R4 core 禁 android / R5 直连 KV） | `coding-standards.md` §1.0 | `app/src/main/kotlin/.../`（红线 SSOT = `coding-standards.md` §1.0） |
| 数据流（只读订阅 State，写必经 CommandGateway.dispatchUser） | `ui-design.md` §3.2（实时调用流） | `app/.../GoodToolsRuntime.kt` + `core/action/CommandGateway.kt` |
| 视觉规范（暗色语义 token / 等宽数值区 / textScaler / 暗色优先） | `ui-design.md` §1/§2/§4/§5（色彩/排印/交互/布局） | `app/.../AppTheme.kt`（色彩/字号/圆角/动效时长经 token，禁裸写） |
| 页面结构（仪表盘/沙盒/设置 三 Tab） | `ui-design.md` §3（界面模块规格） | `app/.../AppShell.kt` + 各 Screen（`AppComponents.kt` 共用组件） |

## 防腐化门禁（写 UI 代码的同轮红线）

- **平台隔离（R3）**：`app/` UI 层禁平台能力直连；特权能力一律经 `:core` 端口接口 + `GoodToolsRuntime` 装配期注入——规则与处置 = `docs/project/coding-standards.md` §1.2，**红灯修结构，不申请白名单**。
- **写门禁（R1）**：UI 禁直连 store/Repository 写，写路径组装命令交 `CommandGateway.dispatchUser`（唯写入口，`core/action/CommandGateway.kt`）。
- **内核禁反向依赖（R4）**：`:core` 禁 import android.*——无头系统硬约束，删 UI 全链路须可跑。
- **禁裸值**：色彩/字号/圆角/间距/动效时长全部取 `AppDimens`/`AppPalette`/`AppType` token，禁字面量（`ui-design.md` §2 零魔法值纪律）。

## 落地流程

1. **改前定位**：`docs/project/index.md` 查功能落点；改共享组件先 `find_references` 看影响面。
2. **写码**：新页面建 `XxxScreen.kt` + 挂 `AppShell` 导航；数据一律经 typed Port（CalculatorPort/CalendarPort/WeatherPort…），禁消费 MCP 文本信封。
3. **登记**：新增 Screen/组件**同轮**登记 `docs/project/index.md` 代码落点表；表结构与登记纪律见 goodTools-index skill，不在本 skill 重复。

## 验收

1. **架构护栏**：红线 R1/R3/R4/R5 无违例（Review 侧人工核对；`:core` 纯 JVM 单测绿即 R4 守住）。
2. **测试与构建**：`./gradlew :app:testDebugUnitTest :core:test` 全绿 + `:app:assembleDebug` 可构建（命令唯一出处 = goodTools-workflow skill）。
3. **视觉与手感**：真机走查按 `docs/project/ui-console.md` 清单（视觉走查项仍按 ui-console 基线执行）。

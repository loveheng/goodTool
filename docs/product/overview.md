---
status: active
updated: 2026-12-30
---

# goodTools · 产品概述

> **现状落点（阶段 3 切换后）**：工程已切 Kotlin 原生（`:core` 纯 JVM 内核 + `:app` Compose UI）；正文 Dart/Flutter 实现表述（`lib/**` 路径、`dart:io`、`package:timezone`、flutter_map 等）一律读作**历史设计基线**，能力契约面（action 名/错误码/坐标语义/出参形状）仍经 `ContractFreezeTest` 契约冻结对账有效。现状代码落点唯一事实源 = `docs/project/index.md`；工程规范 = `docs/project/coding-standards.md`。

## 定位

goodTools 是面向**外部 MCP 客户端（Agent）**的**「生活时空基座 / 辅助服务」**：一个低频直接打开、高频后台运行的 Android 常驻基础设施，把用户设备上的可信本地能力（计算、日历、地理、天气）经 MCP 协议暴露给授权的 Agent 调用，而非面向终端用户的内容消费 App。

核心命题：**Agent 可信地调用本地能力**。App 本身不生产内容流，只做能力的「裁判 + 通道」——你（人）持有数据所有权，Agent 经 MCP 只读/受限写，敏感写入（如外观、身份画像）仅你本人在 App 内自决。

## 解决的痛点

- 外部 Agent 需要本地的、可信的、低延迟的辅助工具（算一笔账、查今天日程、拿当前坐标与方位、问三日天气），但不应各自重造、也不应无节制触碰隐私。
- 设备能力散落在系统 API 与权限沙盒里，Agent 直接调用既不可信也无统一鉴权。goodTools 把它们收敛成一个带信任边界的 MCP 服务面。

## 四大能力（产品范围）

| 能力 | 提供什么 | 典型工具面形态 |
|---|---|---|
| 计算器（life_math） | 表达式求值、比例/单位换算等数值计算 | 一个求值工具，返回结果 + 中间态 |
| 日历（calendar） | 读取系统日历日程，供查询/排程 | 按日/区间查询事件，敏感字段可按策略过滤 |
| 地理信息（geo，含指南针） | 当前经纬度、GCJ-02 火星坐标、行政区名、两点测距、指南针方位 | 坐标读取、测距、方位查询 |
| 天气（weather） | 实时天气 + 1~7 天结构化预报 + 气象灾害预警 | 经可注入的 `WeatherProvider` 端口取数（真实源 `QWeatherProvider`，落点见 index.md） |

四大能力经统一的 `McpToolFace` 端口注册（`core` 侧 `ToolFaceAssembly.kt` 单点收口），新能力照此模板扩展，内核不感知具体业务。

## 系统形态

```mermaid
flowchart TD
    A[外部 MCP 客户端 / Agent] -->|生产通道: Binder IPC| B(McpBinderService SDK 服务)
    A -->|调试通道: HTTP 回环 127.0.0.1:8765| C[HttpTransport]
    B -->|handleJsonRpc 直连| E[McpServer 纯 JVM 内核 :core]
    C -->|handleJsonRpc| E
    E -->|schemas/call| F[McpToolFace 端口]
    F --> G[四大能力: 计算/日历/地理/天气]
    E -. pushSuggestion .-> H[App UI 弹提示]
    I[前台服务保活 CPU锁+Wi-Fi锁] -. 持活 .-> B
    I -. 持活 .-> C
```

- **常驻壳**：Android 前台服务保活，Doze 下持 CPU 锁 + Wi-Fi 锁，保证 Agent 随调随应。
- **无头内核**：`McpServer` / `McpToolFace` / `SettingsKv` 均为纯 JVM（`:core` 禁 android，R4），不依赖 UI 与平台 I/O（传输层才沾平台 I/O）。这意味着**删掉整个 UI，MCP 命令面仍完整可跑**——这是架构红线（R4）的底座。
- **双通道**：
  - 生产通道 = **Binder IPC**：goodhub 宿主经 `bindService(BIND_AUTO_CREATE)` 拉起 `McpBinderService`（SDK `GoodHubPluginService`），直连 `:core` `McpServer.handleJsonRpc`——tools/call 走 F1 异步分流（立回 `_async` 占位帧 + `onEvent` 终帧），其余 per-call 5s B1 超时兜底。同签名权限、零端口、零 `X-Api-Key`（`tokenProvider` 恒 `null`）。随宿主调起，不依赖 App 是否在前台。
  - 调试通道 = **HTTP 回环**：`127.0.0.1:8765` 仅绑本机，带 `X-Api-Key` 鉴权与 origin/DNS-rebinding 防护，桌面经 `adb forward` 接入；不广播 mDNS、不暴露局域网。

## 信任模型

| 通道 | 身份 | 鉴权 |
|---|---|---|
| Binder IPC | 同签名 goodhub 宿主进程 | 系统签名权限，零额外令牌 |
| HTTP 回环 | 本机桌面桥 / 直连客户端 | `X-Api-Key` 令牌（App「MCP 服务」页可查），仅 127.0.0.1 可达 |

敏感设置（用户身份画像、外观 `theme_mode`、天气城市等）仅用户本人在 App 设置页自设，Agent 经 `update_settings` 写入会被拒，只能推送「建议用户改设置」（宿主经 `McpController.pushSuggestion` → App 弹提示；内核不按工具名嗅探业务语义）。

## 实现基线（现状）

- MCP 内核纯 JVM（`:core`），无 UI 可全链路单测（`core/src/test`，含契约冻结机械对账 `ContractFreezeTest`）。
- 工具面经 `ToolFaceAssembly.kt` 装配收口（HTTP 调试通道与 Binder 生产通道共用同一份）；现役 action 全集唯一事实源 = `docs/project/contract-freeze.md`（`ContractFreezeTest` 机械对账）。日历域已接 ICS 订阅源 + 系统日历源（Android 平台通道，READ_CALENDAR 缺权 fail-closed），农历与时区引擎已内置。
- 未配置后端 Key 时能力**不静默降级**：高德动作回 `ERR_AMAP_KEY_MISSING`、和风动作回 `ERR_WEATHER_KEY_MISSING`、日历源缺位回 `ERR_CALENDAR_SOURCE_UNAVAILABLE`，均带 `suggestion` 指引（standards §1.2 fail-closed）。
- UI 层 = Compose（`app/src/main/kotlin`，三 Tab 壳 + 四域子页 + 用户侧写入口）；架构红线 R1–R5/R7 全量生效（规范 = `docs/project/coding-standards.md` §1）。

## 相关文档

- 功能 → 代码落点索引：[project/index.md](../project/index.md)
- UI 开发规范（参考 goodhub 工业控制台范式）：[project/ui-design.md](../project/ui-design.md)
- 架构红线口径：仓库根 `AGENTS.md`

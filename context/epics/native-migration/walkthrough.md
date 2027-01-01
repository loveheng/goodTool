# 真机走查台账（S2-1 / G0 · 需设备在线）

> 判据来源 = `docs/project/native-migration-plan.md` §5 走查清单（12 项）、`native-migration-review.md` §7 门判据、`ui-rewrite/todos.md` S2-1。
> 结果栏留空待实测回填；每项须附证据（命令输出 / logcat 片段 / 截图路径 / 页面×状态 hash），**不接受「AI 说完成了」**。
> 设备：PLQ110（Android 17）｜`3B161700Y0600000`｜开发者选项已开。
>
> **范围裁决（2026-11-11，用户）：不使用 MCP 服务。** 8765 HTTP 调试通道、Binder 宿主通道、出网四处抽样一律不走；G0 门因缺 Release 签名 + 缺宿主挂载无法判定，保持未过，不发布 Release。本轮只做纯 UI 走查 + 进程恢复双路径 + 标记收敛。
> AI 调试桥（43427，logcat 现取 token）≠ MCP 服务（8765），前者仅作 UI 自动化，不启动任何服务。

## 门 A · G0（发布链真机门）

| # | 判据 | 执行方式 | 结果 | 证据 |
|---|------|----------|------|------|
| A1 | Release 包冷启无 `NoSuchMethodError` / `ClassNotFound`（R8 + 四条 keep） | 需签名后侧载 | ☐ | |
| A2 | goodhub 经 Binder `tools/list` 返回 4 域 33 action | 需宿主挂载 | ☐ | |
| A3 | `_async` + `onEvent` 终帧行为不变 | 需宿主挂载 | ☐ | |
| A4 | 出网四处抽样（天气 / 高德 / ICS / 自更新） | 需凭证 | ☐ | |

> ⚠ 阻塞：现产物 `app-release-unsigned.apk` 未签名（`.env` 无 `RELEASE_STORE_*`），Android 拒装 unsigned APK。过门前禁止发布。
> **结论（本轮）：G0 未过，且因用户裁决不走 Binder/HTTP 通道 + 无签名，本轮不判定。保持未过状态。**

## 门 B · S2-1 / G2（12 项走查）

| # | 项 | 判据 | 执行方式 | 结果 | 证据 |
|---|----|------|----------|------|------|
| 1 | 安装 | `adb install -r`；applicationId `com.goodhub.goodtools`、version `0.1.4+53` | AI 可自动化 | ☐ | |
| 2 | 控制台 | 冷启进三 Tab（仪表盘 / 能力 / 设置），四域卡全可进入 | AI（ui-tree） | ☐ | |
| 3 | 凭证 | 设置页配高德 Web Key / 和风 Key+Host，掩码回显；杀进程重配不丢 | **需你持机** | ☐ | |
| 4 | HTTP 通道 | 启动服务出前台通知；`adb forward tcp:8765 tcp:8765` 后 `tools/list` = 4 域 33 action；`tools/call` 抽样 | **用户裁决：不走** | ⛔ 豁免 | 不使用 MCP 服务 |
| 5 | Binder 通道 | goodhub 宿主挂载后 `tools/list` 非空、`tools/call` 正常 | **用户裁决：不走** | ⛔ 豁免 | 不使用 MCP 服务 |
| 6 | 计算器 | 草稿行、ans 引用、全角 / 百分号 / 单位换算 `320 km/h to m/s` | AI（桥 action） | ☐ | |
| 7 | 日历 | 月格农历 / 节气 / 休班标；点日格事件与标记快照；未授权 READ_CALENDAR 出告警 + 跳设置，授权后重试 | **需你授权** | ☐ | |
| 8 | 天气 | 搜索 / 坐标添加城市，实时 / 逐日 / 预警；缺和风 Key 引导卡 | **需凭证** | ☐ | |
| 9 | 地图 | LBS 搜索选点、静态图加载、坐标纠偏三系；缺 Web Key 引导卡 | **需凭证 + 目视** | ☐ | |
| 10 | 定位 | 授权后 `geo_current` 与天气回退链可用；系统定位开关关闭时 fail-closed 不卡死 | **需你持机** | ☐ | |
| 11 | 保活 | 杀进程后 goodhub 经 Binder 随调随起 | **用户裁决：不走**（依赖 MCP 服务） | ⛔ 豁免 | 替代项见 R2 杀进程冷启 |
| 12 | 生产壳 | Flutter 壳 U15 旧走查项按 ui-console 基线独立有效 | 过渡期并存 | ☐ | |

## 门 B · 进程恢复双路径（G2 判据）

| # | 路径 | 操作 | 期望 | 结果 | 证据 |
|---|------|------|------|------|------|
| R1 | 不保留活动 | `adb shell settings put global always_finish_activities 1` → 切后台回前台 | VM 态（相机 lat/lng/zoom、tab、路线起终点、日历 year/month/mode、计算器草稿）经 SavedStateHandle 恢复 | ☐ | |
| R2 | 杀进程 | `adb shell am force-stop com.goodhub.goodtools` → 冷启 | 同上 + 凭证 Keystore / DataStore 不丢 | ☐ | |
| R0 | 复原 | 走查后 `settings put global always_finish_activities 0`（或 delete） | 设备设置还原 | ☐ | |

> R1/R2 取证建议：走查前用 `debug-bridge ui-tree` 记录状态 → 操作 → 回前台再取 ui-tree 对比；VM 态可经 `/debug/state` 或页面可见文本断言。

## 14 处标记三选一收敛（实证删标 / 升 ADR / 转风险待办）

| 文件 | 标记 | 收敛路径 | 结果 |
|------|------|----------|------|
| `AmapLbsPort.kt` | UNCERTAIN 原生搜索命中率/路线耗时 | 走查 #9 实证 | ✅ 12-30 双平台实证（搜索命中 5 POI，S2-1①），标已删 |
| `AmapMapCanvas.kt` | UNCERTAIN 渲染/相机/手势/折线手感 | 走查 #9 目视 | ✅ 12-30 真机全渲染+建标/平移/缩放/删除手势闭环（S2-1④），标已删 |
| `CalculatorViewModel.kt` | DEGRADE 草稿保存失败可见提示 | 走查 #6 / 单测 | ✅ 01-01 D7 定性低危有意（可见提示非静默），.degrade-whitelist |
| `AndroidSettingsKv.kt` | UNCERTAIN DataStore 迁移/读写/失败路径 | 走查 #3 + R2 | ✅ 12-30 迁移/读写真机实证（S2-1③），标已删 |
| `AmapLocationSensor.kt` | UNCERTAIN 定位成功率/耗时 | 走查 #10 | ✅ 12-30 真机 GPS 蓝点+相机自飞（S2-1②），标已删（文件注释留痕） |
| `CalendarScreen.kt` | UNCERTAIN 滚动接力链未实现 | 转风险待办（非真机可收敛） | ✅ 11-26~27 日历手势全链改造落地（nestedScroll 滚动接力），随实现删标 |
| `GoodToolsApp.kt` | UNCERTAIN 端口/token 抓取与锚点密度 | 走查 #2 + bridge 通道 | ✅ 12-30 桥锚点密度可数（S2-1⑤），标已删 |
| `AndroidLocationSensor.kt` | UNCERTAIN 旋转矢量方位角/精度档映射 | 走查 #9 指北针 | ✅ 12-31 PLQ110 实测方位角 196°（文件注释留痕），标已删 |
| `McpController.kt` | DEGRADE `[fg_unavailable]` 仅 HTTP 无保活 | 走查 #4 前台通知 | ✅ 12-30 调试页状态行透出实证 + 01-01 D7 白名单 |
| `QWeatherProvider.kt` ×3 | DEGRADE 429 冷却/回放缓存/预警弱依赖 | 走查 #8 + 单测留痕 | ✅ 01-01 D7 白名单（cooldown/回放缓存/alerts）+ 16 测留痕 |
| `IcsHolidayProvider.kt` ×2 | DEGRADE 节假日源不可用空表 fallback | 走查 #7 + 单测留痕 | ✅ 01-01 D7 白名单（空表/warm 失败）+ Composite 内置表回落核实 |

## 签字

- 走查人：＿＿＿＿　日期：＿＿＿＿
- G0 结论：☐ 过　☐ 未过（原因：＿＿＿＿）
- G2 结论：☐ 过　☐ 未过（原因：＿＿＿＿）
- 遗留项转风险待办：＿＿＿＿

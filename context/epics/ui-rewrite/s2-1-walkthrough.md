---
memo: s2-1-walkthrough
format: v1
epic: ui-rewrite
kind: checklist
---

# S2-1 真机走查清单（G2 判据）

> 设备：OPPO PLQ110（OP6113L1），usb 序列 `3B161700Y0600000`，已 `adb install -r` debug APK。
> applicationId = `com.goodhub.goodtools`，versionName = `0.1.4`，versionCode = `53`。
> 导航：抽屉三 Tab = 首页 / 能力 / 设置；MCP 服务为隐藏页（首页或能力页进入）；首页钉选 + 能力 hub 共用 Calculator/Calendar/Weather/Geo 四域。
> 判定：`PASS` / `FAIL` / `N/A`（依赖外部，如 Flutter 壳 / 宿主 Binder）。FAIL 须附 logcat 片段。

## 前置凭证（用户自备，走查 8/9/10 项依赖）
- [ ] 高德 Web Key（地图/坐标纠偏，项 9）
- [ ] 和风 Key + Host（天气，项 8）

## 走查项（12 项，源自 native-migration-plan.md §5）

| # | 项 | 设备操作 | 期望结果 | 判据 | 谁验证 |
|---|----|----------|----------|------|--------|
| 1 | 安装 | `adb install -r` 已完成 | Success，包名/版本正确 | ✅ 已自动验证 | AI(adb) |
| 2 | 控制台 | 冷启（force-stop 后 am start） | 进三 Tab；四域卡均可点进 | 无崩溃，顶层=MainActivity | AI(冷启已验) + 用户目检 |
| 3 | 凭证 | 设置页填 高德 Web Key / 和风 Key+Host | 掩码回显（如 `****1234`）；杀进程重配不丢 | Keystore+SP 持久 | 用户 + AI 读 KV |
| 4 | HTTP 通道 | MCP 服务页点「启动」→ 出前台通知 | `adb forward tcp:8765 tcp:8765` 后 curl tools/list = 4 域 33 action | 端口回环可达 | AI(adb+curl) |
| 5 | Binder 通道 | 宿主 goodhub 挂载后 tools/list / tools/call | 非空、零鉴权、随调随起 | 依赖外部宿主 | 用户 + AI |
| 6 | 计算器 | 草稿行；`ans` 引用；`320 km/h to m/s` | 单位换算正确；ans 链式 | 手感层 | 用户 |
| 7 | 日历 | 月格农历/节气/休班；点日格事件快照 | 未授权 READ_CALENDAR → 告警+跳设置；授权后重试正常 | 权限 fail-open | 用户 |
| 8 | 天气 | 搜索/坐标加城市；实时/逐日/预警 | 缺和风 Key → 引导卡；有 Key 正常出数据 | 依赖项 3 Key | 用户 |
| 9 | 地图 | LBS 搜索选点、静态图、坐标纠偏三系 | 缺 Web Key → 引导卡；有 Key 正常 | 依赖项 3 Key | 用户 |
| 10 | 定位 | 授权后 geo_current + 天气回退链 | 系统定位关 → fail-closed 不卡死 | 权限 fail-closed | 用户 |
| 11 | 保活 | 杀进程（或划掉）后宿主 Binder 随调随起 | 无 Flutter 引擎依赖，随调随起 | 进程查杀恢复 | AI(adb kill) + 用户 |
| 12 | 生产壳 | Flutter 壳 U15 旧走查项 | 过渡期并存，原生侧不回归即可 | N/A（Flutter 已退役） | N/A |

## 进程恢复双路径（G5/R5 验收，独立于 12 项）
- [ ] 路径 A「不保留活动」：开发者选项开「不保留活动」→ 各页切后台/旋转 → 返回状态不丢（VM + SavedStateHandle）
- [ ] 路径 B「杀进程」：各页填态 → 杀进程重进 → 导航态/year-month-mode/相机/路线/设置快照恢复

## UNCERTAIN/DEGRADE 收敛（27 处：7 UNCERTAIN + 20 DEGRADE，docs 旧记 14 为 stale）
逐项三选一：① 实证删标（走查通过即删 `// UNCERTAIN:`/`// DEGRADE:` 注释）② 升 ADR（设计决策留痕）③ 转风险待办（记入 review 风险登记）。
落点文件：AmapLbsPort / AmapLocationSensor / AmapMapCanvas / AndroidLocationSensor / AndroidSettingsKv / CalendarScreen / GoodToolsApp（UNCERTAIN）；CalculatorViewModel / McpBinderService / McpForegroundService / IcsHolidayProvider / McpController / QWeatherProvider / ToolFaceAssembly（DEGRADE）。

## 进度回填
- 每项 PASS 后在此勾选；FAIL 记 logcat + 现象。
- 全过 → 触发 G2 勾销：memory/devlog/todos 断点更新 + `::done` 结算前移。

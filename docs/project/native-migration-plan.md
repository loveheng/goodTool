---
status: active
updated: 2026-11-10
---

# goodTools · Flutter→原生 迁移执行计划（策略 A 全量 Kotlin 移植）

> **SSOT**：本文件是策略 A 分阶段执行的唯一事实源。评估与动机见 `native-migration-assessment.md`，过程态（断点/待办/日志）见 `context/epics/native-migration/`。
> **拍板（2026-11-09）**：策略 A（全量 Kotlin，彻底移除 Flutter 引擎）+ 地图 = 高德原生 SDK + 移除 Flutter 环境依赖。
> **拍板（2026-11-10）**：lunar 引擎 = `cn.6tail:lunar:1.7.8` Maven 依赖（6tail 官方 Java 移植，与仓内 Dart 包同作者同版本号，MIT、零传递依赖——免手翻 ~5000 行天文算法）；`timezone` 包 = java.time（JDK 内置 IANA tzdb，时区缩写走 `TimeZone.getDisplayName` DST 敏感显示名）。

## 0. 结构决策（承重，勿动）

- **移植落点 = 独立 `native/` Gradle 工程（零 Flutter 依赖）**，**非** Flutter `android/` 根内模块：
  - 生产壳（v0.1.4，Binder 通道供 goodhub）**过渡期保持完好**——拆引擎只能发生在移植完成后（阶段 3），否则在移植完成前就打断线上通道；
  - 塞进 Flutter `android/` 根会拖 `:app`+全部 Flutter 插件的配置级联（实测每次构建 ~2min）并因 AGP built-in-Kotlin 干扰纯 jvm 模块 stdlib；
  - `native/` 自带 wrapper + 纯 JVM `:core`，秒级构建/测试，**第一天起零 Flutter**（正是「移除 Flutter 环境」目标）。
- **`:core`**：纯 JVM 模块——MCP 服务端 + 领域网关 + 地理/日历/数学算法 + 外部包移植，fast JUnit 测试。
- **`:app`**（阶段 2 建）：原生 Compose 应用（Compose UI + 原生 channel + `McpBinderService` 改直连 `:core`）。
- **切换（阶段 3）**：`native/` 内容提升为仓根，退役 `android/` + `lib/` + `pubspec.yaml`；`com.goodhub.goodtools` 包名/签名/minSdk(34) 保号续命。

## 1. 工程脚手架（已落，阶段 0）

```
native/
  settings.gradle.kts   # pluginManagement(google/mavenCentral/gradlePluginPortal) + kotlin-jvm 2.4.0 apply false
  build.gradle.kts      # allprojects { repositories { google(); mavenCentral() } }（依赖解析，勿省）
  gradlew + gradle/wrapper/（拷自 android/，独立可跑）
  core/
    build.gradle.kts    # kotlin-jvm；JUnit5 = platform(org.junit:junit-bom:5.10.2) + junit-jupiter
    src/main/kotlin/com/goodhub/goodtools/core/...
    src/test/kotlin/...
```

> 脚手架 3 坑（已解，详见 `context/lessons.md` `[Kotlin原生构建]`）：① 独立工程根必写 `allprojects { repositories }`（`pluginManagement` 只管插件）；② JUnit 5 BOM 是 `org.junit:junit-bom`（`junit-jupiter` 是聚合库，误用 `platform()` 报 variant 不匹配）；③ Dart `x.abs()` → Kotlin `kotlin.math.abs(x)`。

## 2. 移植单元范式（PoC 已验证）

每模块一个验证单元，三步全绿才计完成：
1. **移植源码**：Dart 语义 → Kotlin（语言差异：成员方法 `abs()`/`pow`/`isEven` → `kotlin.math.*` 顶层 / `.toInt().isEven()`；`Map`/`List` 可变性差异；null 安全显式）。
2. **移植测试**：Dart `flutter_test` 断言 → JUnit 5（`expect(closeTo)` → `assertEquals(a,b,delta)`；`isA<T>()` → `assertThrows`；`startsWith/contains` → JUnit Assertions）。
3. **验证**：`native/gradlew :core:test` 全绿。

**已验证（阶段 0）**：`lib/geo/coord_convert.dart` → `native/core/.../geo/CoordConvert.kt` + `test/geo_test.dart` 坐标两组 11 例 → `CoordConvertTest.kt`，**11 例全绿，BUILD SUCCESSFUL**（往返闭环 / 境外短路边界 / 正向偏移 / Haversine 等价）。

## 3. 内核移植序（阶段 1，纯→复杂，每模块以移植测试为门禁）

> 排序原则：先纯算法无依赖（快、低风险、建信心）→ 依赖其它移植件 → 最后碰外部包与 I/O 边界。测试源 = 对应 `test/*_test.dart`（完整清单见 `docs/project/index.md` 测试行）。

| # | 模块 | Dart 源 | 测试源（节选） | 依赖 / 风险 |
|---|------|---------|----------------|-------------|
| 0 ✅ | geo 坐标 | `lib/geo/coord_convert.dart` | `geo_test`(坐标组) | 已落 |
| 1 ✅ | geo 静态图/RDP/签名 | `lib/geo/{static_map_url,rdp,amap_sign}.dart` | `geo_test`(其余组) | 已落；`amap_sign` MD5 → `MessageDigest` |
| 2 ✅ | 单位换算 | `lib/tools/math/{unit_definition,unit_registry,unit_converter,convert_result}.dart` | `unit_converter_test` | 已落；11 量纲 4 transform |
| 3 ✅ | 表达式内核 | `lib/tools/math/{math_error,expression_sanitizer,expression_lexer,expression_parser,expression_evaluator}.dart` | `expression_{lexer,parser,evaluator}_test` | 已落（Decimal→BigDecimal 精确；`EVAL_STEP_LIMIT` DoS 红线全过） |
| 4 ✅ | 日历时间推演 | `lib/tools/calendar/{date_math,tz_math,resolve_expression,marker_math,holiday_table}.dart` | `{tz_math,marker_math,holiday_table}_test`（纯函数组） | 已落；tz → java.time（JDK tzdb）；holiday 表 39 项逐字对账过；「经工具面」组随 #8 |
| 5 ✅ | 农历/节气 | 外部包 `lunar`（仓内无源码） | `lunar_math_test` | 已落（并入 #4 执行）：2026-11-10 拍板引入 `cn.6tail:lunar:1.7.8` 依赖（官方 Java 移植同版本），免翻包内算法；负月份/角标/节气 key 约定由测试钉死 |
| 6 ✅ | ICS 解析/PII | `lib/mcp/{ics_parser,pii_mask}.dart` | `ics_parser_test`（全）+ `ics_holiday_provider_test` | 已落；RFC5545 子集 + RRULE 四 FREQ + EXDATE/override，禁 toUtc 漂移（名义 UTC → LocalDateTime）；`composite_calendar_provider` 合并编排同落（端口 JVM 同步化）；`ics_feed_provider_test` 随 #9 |
| 7 ✅ | MCP 内核 | `lib/mcp/{jsonrpc,mcp_server,tool_face,category_tool_face,settings_kv,settings_keys,secret_store}.dart` | `{smoke,category_gateway}_test` + `keystore_secret_store_test`（可移植 2 例） | 已落；`isError` 唯一派生全链路钉死；`SecretAwareKv` 凭证分流 + KV/Secret I/O 抽接口+内存实现；gson 依赖引入（JSON-RPC 必需，已登记）；`lib/action/command_gateway` 因依赖闭包提前同落；`tool_face_assembly`+`tool_face_assembly_test` 随 #8；`McpController`/HTTP 传输随 #9 |
| 8 ✅ | 领域网关 + 命令层 | `lib/tools/{geo_tool,weather_tool,system_pim_tool,math_tool}.dart` + `lib/action/*` + `lib/service/*actors` + `lib/service/*store` | `{math_tool,geo_tool,weather_tool,system_pim_tool,calendar_actors,weather_city_store}_test` + `tool_face_assembly_test` | 已落（**:core 阶段 1 收官**）；4 域 33 action 矩阵闭环；W 档写门禁（buildCommand→CommandGateway）+ SSRF 护栏 + user_* 用户侧物理分离全过；`tool_face_assembly` 双通道收口（缺省源 fail-closed Null，真实 HTTP 随 #9）；ui_ports 3 投影+geo_favorite/weather_port/geo_lbs_port 3 测试推迟阶段 2；settings_actors/geo_last_location_actor（依赖 repository）推迟阶段 2 |
| 9 ✅ | 地理/天气 I/O 端口 | `lib/mcp/{geo_provider,weather_provider}.dart` + `lib/service/{amap_http_provider,weather,http_transport}.dart` | `{amap_http_provider,qweather_provider}_test` | 已落（**阶段 1 全 9 模块收官，:core 432 例全绿 0 警告**）：`http/SimpleHttp.kt`（java.net.http + gzip 强制解压 + 手动重定向）；`AmapHttpProvider`（Key 懒读 fail-closed）；`QWeatherProvider`（五级回退链 + 200 内业务码拦截 + TTL 缓存 + 429 冷却 + singleflight，护栏② 串行队列改全局锁+真实时间 pacing）；`IcsFeedProvider`（HTTP 拉取 + KV 缓存陈旧回退 + 重定向上限 + PII 脱敏）；`HttpTransport`（com.sun.net.httpserver 回环 + origin/x-api-key 门禁 + 202 通知）；`McpController`（token/开关持久化 + 调用事件稳定转发；前台保活/RemoteConfig 留宿主注入口，:app 接）；`McpServer` 增 `currentToken()` 传输鉴权口 |

> **完成判据**：`:core` 全绿 = 635 tests 中**内核相关**部分全部移植并复验。UI/widget 测试（`ui_console`/`block_canvas`/`calculator_page`/`calendar_strip_*` 等）不属 `:core`，随阶段 2 Compose 重写另建。

## 4. 外部包移植（阶段 1 关键风险）

| Dart 包 | Kotlin 对应 | 说明 |
|---|---|---|
| `decimal` ✅ | `java.math.BigDecimal` | 已落（模块 #3 `Decimal.kt` 包装：精确四则/非终止除限 30 位/整数幂） |
| `lunar` ✅ | `cn.6tail:lunar:1.7.8` 依赖 | 已落（模块 #4/#5）：6tail 官方 Java 移植，与 Dart 包同作者同版本号，MIT、零传递依赖；封装层 `LunarMath.kt` + 测试钉死负月份/角标/节气 key 约定 |
| `timezone` ✅ | java.time（JDK 内置 IANA tzdb） | 已落（模块 #4 `TzMath.kt`）：等价 bundled latest.tzf；缩写 = `TimeZone.getDisplayName(dst, SHORT, locale)`（DST 敏感；`ZoneId.displayName` 是静态通用名不随 DST 变） |
| `crypto` ✅ | `java.security.MessageDigest`(MD5) | 已落（模块 #1 `AmapSign.kt`） |

## 5. 阶段 2 · UI 重写 Compose（:app）

- `native/` 增 `:app`（`com.android.application` + Compose），`:app → :core`。
- UI 消费 `:core` 结果（`ui_ports` 投影口径的 Kotlin 视图模型），**不再直连 Dart 对象**。
- geo 页 = **高德原生 SDK**（GCJ-02 原生对齐，与 `:core` REST/静态图内核坐标系一致；Native Key = SHA1 + `com.goodhub.goodtools` 申请，审核周期前置）。
- 逐页对齐 `docs/project/ui-console.md` 规格 + `docs/project/ui-design.md` token：weather / calendar / calculator / dashboard / settings / capabilities。
- 原生 channel 替换 Flutter 插件：保活（`McpBinderService` 已是 Kotlin）/ 定位（FusedLocation）/ 凭证（`SecretStoreChannel` 已是 Kotlin）/ 日历（`SystemCalendarChannel` 已是 Kotlin）。

**落地状态**

| 子面 | 代码落点 | 状态 |
|------|----------|------|
| 工程与清单 | `native/app/build.gradle.kts`、`native/app/src/main/AndroidManifest.xml` | 已落：零 Flutter 的 `:app`（AGP 9.1 + Compose），Application / 前台服务 / Binder 服务均已注册 |
| 设置与凭证 | `AndroidSettingsKv.kt`、`KeystoreSecretStore.kt` | 已落：普通设置 SharedPreferences，凭证经 Keystore 密文专用文件物理隔离 |
| 单点装配 | `GoodToolsRuntime.kt`、`GoodToolsApp.kt` | 已落：`buildDefaultToolFace` 双通道共用；`McpController` 注入 `foregroundStarter` |
| 保活与生产通道 | `McpForegroundService.kt`、`McpBinderService.kt` | 已落：Binder 直连 `McpServer.handleJsonRpc`（无 FlutterEngine / DartExecutor），F1 终帧切片与 B1 超时保留 |
| 控制台骨架 | `MainActivity.kt`、`StatusScreen.kt`、`SettingsScreen.kt`、`SettingsCards.kt`、`CapabilitiesScreen.kt`、`CalculatorScreen.kt`、`CalendarScreen.kt`、`CalendarCards.kt`、`WeatherScreen.kt`、`WeatherCards.kt`、`GeoScreen.kt`、`GeoCards.kt` | 已落：三 Tab（仪表盘 / 能力 / 设置）；服务控制面 + 设置页 + 能力 hub 四域卡 + 计算器 / 日历（含当日快照）/ 天气 / 地图子页 |
| 计算器端口 | `native/core/src/main/kotlin/com/goodhub/goodtools/core/ports/CalculatorPort.kt` | 已落：移植 ui_ports 投影（表达式 / 单位换算 / 行内调度器），14 例 JVM 单测；UI 只吃类型化 `CalcView` |
| 日历端口 | `native/core/src/main/kotlin/com/goodhub/goodtools/core/ports/CalendarPort.kt` | 已落：离线信息层（农历 / 节气 / 法定休班 + 42 格月网格），9 例 JVM 单测；零权限依赖 |
| 日历快照端口 | `native/core/src/main/kotlin/com/goodhub/goodtools/core/ports/CalendarSnapshotPort.kt` | 已落：当日事件 / 标记 / warnings 类型化视图，6 例 JVM 单测；与工具面共用同一份 feeds / markers |
| 地图端口 | `GoodToolsRuntime.kt` | 已落：`amapHttp` 单点供 MCP geo 工具面与 `GeoLbsPort` 共用；`GeoMapPort` 的 Key / Secret 懒读，缺 Key fail-closed；`GeoPort` 纯内核纠偏 |
| 天气端口 | `GoodToolsRuntime.kt`、`WeatherCityPort.kt` | 已落：`weatherProvider` 单点同时注入工具面与 `WeatherPort`；城市增删经 `dispatchUser`，`:app` 单测 6 例 |
| 用户侧写路径 | `SettingsPort.kt`、`GoodToolsRuntime.kt` | 已落：SettingsActors / GeoFavoriteActors / WeatherCityActors / GeoLastLocationActor 统一登记 gateway，UI 写经 `dispatchUser`；`:app` JVM 单测 10 例 |
| 平台源 | `AndroidLocationSensor.kt`、`AndroidSystemCalendarPort.kt` | 已落：FusedLocation（GMS 21.2.0）与 CalendarContract.Instances 单点注入 `GoodToolsRuntime`；磁力计同步端口未接线（DEGRADE 标记，待办收敛） |
| geo 原生地图 | 高德 Native SDK 交互画布 | 待落（Native Key 申请前置；REST 静态图 / LBS 搜索已先行） |

> 门禁：`native/gradlew :app:assembleDebug :app:testDebugUnitTest :core:test`（`:core` 514 例 + `:app` 10 例全绿，主源码与单测源码新鲜编译 0 警告）；权限与地图类页面仍以真机侧载走查为唯一验收途径。

**真机走查清单（阶段 2 收口，需设备在线）**

| # | 项 | 判据 |
|---|----|------|
| 1 | 安装 | `adb install -r native/app/build/outputs/apk/debug/app-debug.apk`；applicationId `com.goodhub.goodtools`、version `0.1.4+38` |
| 2 | 控制台 | 冷启进三 Tab（仪表盘 / 能力 / 设置），四域卡全可进入 |
| 3 | 凭证 | 设置页配置高德 Web Key / 和风 Key+Host，掩码回显；杀进程重配不丢（Keystore + SharedPreferences） |
| 4 | HTTP 通道 | 启动服务出前台通知；`adb forward tcp:8765 tcp:8765` 后（主机 curl → 设备；reverse 方向相反且会占住设备端口，勿用）tools/list = 4 域 33 action（聚合工具经 action+params 路由，代理收敛设计），tools/call 抽样 |
| 5 | Binder 通道 | goodhub 宿主挂载后 tools/list 非空、tools/call 正常（零鉴权、随调随起） |
| 6 | 计算器 | 草稿行、ans 引用、全角 / 百分号 / 单位换算（`320 km/h to m/s`） |
| 7 | 日历 | 月格农历 / 节气 / 休班标；点日格事件与标记快照；未授权 READ_CALENDAR 出告警 + 跳设置，授权后重试 |
| 8 | 天气 | 搜索 / 坐标添加城市，实时 / 逐日 / 预警；缺和风 Key 引导卡 |
| 9 | 地图 | LBS 搜索选点、静态图加载、坐标纠偏三系；缺 Web Key 引导卡 |
| 10 | 定位 | 授权后 geo_current 与天气回退链可用；系统定位开关关闭时 fail-closed 不卡死 |
| 11 | 保活 | 杀进程后 goodhub 经 Binder 随调随起（无 Flutter 引擎依赖） |
| 12 | 生产壳 | Flutter 壳 U15 旧走查项仍按 ui-console 基线独立有效（过渡期并存） |

## 6. 阶段 3 · 切换 + 移除 Flutter 环境

1. `:app`(native) 功能对齐 Flutter 壳（以 635 tests 内核部分 + 真机走查为准）。
2. `McpBinderService` 改直连 `:core`（去 `FlutterEngine`/`DartExecutor`/`MethodChannel goodtools/mcp_binder`）。
3. `MainActivity` 换 Compose；Gradle 剥离 Flutter 插件 + `libflutter`/`libapp`。
4. 退役 `android/` + `lib/` + `pubspec.yaml`；`native/` 提升为仓根；`com.goodhub.goodtools` 包名/签名/minSdk(34) 保号。
5. 移除 `local.properties` 的 `flutter.*` 段；Flutter 环境依赖归零。
6. 发布链改读 native 版本源（`bump-version`/`release-r2`）。

## 7. 跨阶段待办（详见 `context/epics/native-migration/todos.md`）

- 高德 Native Key 申请（SHA1 + 包名）——阶段 2 geo 页前置。
- release 签名（现 debug 密钥）——正式发布前配自有签名。

## 决策日志

- [2026-11-11] [SSOT 修正]: 天气左滑删除交互 旧 <滑过阈值松手即删（纯手势）> ➔ 中间态 <停驻露出点删钮> ➔ 新 <快甩即删（手势主通道恢复）+ 慢拖露钮点删（兜底）>，回归 ui-design §4.8「手势为主、点按为可见冗余」。
- [2026-11-11] [拍板]: 日历页极简化（用户口径：悬浮控件挤占功能面积）——档位切换仅靠甩出/缩进手势，页头 Refresh 图标为唯一可见兜底（用户口径豁免 §4.8「每条手势保留等价可见控件」的一次性例外，留痕）；把手行点按=关闭、✕/全屏钮删除，滚动接力（nestedScroll）承担升降档。

- [2026-11-10] [拍板+执行]: 用户确认「现在全量切换」——阶段 3 当日执行：native/ 提升为仓根（Binder SDK 离线仓路径 `../goodhub-mcp-sdk/dist/maven-repo`、SDK 升 0.6.0）、退役 `android/`+`lib/`+`test/`+`pubspec*`、构建/发布链切 gradle（bump-version=version.properties 唯一版本源、release-r2=assembleRelease、build-apk/pre-commit-gate 去 Flutter 分派）、arch-guard 退役（红线机械守卫改 gradle 门禁 + Review）、AGENTS.md/workflow skill/goodTools-ui skill/coding-standards.md/index.md/ui-design.md 同轮勘误。真机走查与 Native Key 未到位（用户知情接受，git 历史可回退）。

- [2026-11-09] [准入]: S2 结构性引入（技术栈级重构；六条否决信号在语言层全相关——公共接口/全局状态/双路分支均命中），须先出结构性方案再进拆解
- [2026-11-10] [拍板]: lunar 引擎引入 `cn.6tail:lunar:1.7.8` Maven 依赖（6tail 官方 Java 移植，与仓内 Dart 包同作者同版本，MIT 零传递依赖），替代手翻 ~5000 行天文算法
- [2026-11-10] [拍板]: 日历月格信息层用内置 `CnHolidayProvider.cnHolidayBundled`（离线 2026 表），与 MCP 工具面 ICS 驱动源的口径差异登记待办收敛

---
dev-loop: memory
format: v1
epic: native-migration
total-merged: 0
last-merge: never
state: planning
---

# native-migration

- [挂载] docs/project/native-migration-plan.md（策略 A 执行计划 SSOT）
- [挂载] docs/project/native-migration-assessment.md（评估，修正版）

## 进度

- 2026-11-09 **epic 开启**（承接迁移评估）：整个工程从 Flutter 迁到 Kotlin 原生（Android 常驻壳 + 内嵌 MCP 服务端内核），动机 = 深度系统集成。
- 2026-11-09 **评估修正**：识别 load-bearing 真相——MCP 内核（~13k 行纯 Dart，产品本体）跑在 headless `FlutterEngine` 内，Dart 无法脱离引擎在 Android 运行 ⇒「拆引擎」与「留 Dart 内核」不可兼得。修正内核评级（草稿 🟢 低 → 策略 A 下 🔴 高），补 635 测试基线与外部包（lunar/timezone/decimal）移植成本。
- 2026-11-09 **用户拍板策略 A**（全量 Kotlin 移植 + 高德原生 SDK）+ 移除 Flutter 环境依赖。结构决策：移植落点 = 独立 `native/` 零 Flutter Gradle 工程（生产壳 `android/` 过渡期保持完好，阶段 3 切换），非 Flutter `android/` 根内模块。
- 2026-11-09 **阶段 0 PoC 通过**：建 `native/`（独立 Gradle + 纯 JVM `:core`），移植 `lib/geo/coord_convert.dart` → `CoordConvert.kt` + 坐标两组 11 测试 → `CoordConvertTest.kt`，`native/gradlew :core:test` **BUILD SUCCESSFUL（11 例全绿）**。范式验证通过（Dart→Kotlin + 测试移植 + 独立零 Flutter 秒级构建）。
- 2026-11-09 **阶段 1·模块 #1 通过**：移植 `lib/geo/{static_map_url,rdp,amap_sign}.dart` → `{StaticMapUrl,Rdp,AmapSign}.kt` + 13 测试，**24 例全绿**（RDP/MD5 签名/静态图 URL 构建+自适应视口+归一化全等价）。
- 2026-11-09 **阶段 1·模块 #2 通过**：移植 `lib/tools/math/{unit_definition,unit_registry,unit_converter,convert_result}.dart` → `{UnitDefinition,UnitRegistry,UnitConverter,ConvertResult}.kt` + 23 测试，**47 例全绿 0 警告**（11 量纲 70+ 单位 4 transform）。
- 2026-11-10 **阶段 1·模块 #3 通过**：移植 `decimal` 包 → `Decimal.kt`（`java.math.BigDecimal` 包装：精确四则/除法非终止限 30 位 scale/取整/整数幂/Comparable）+ `MathError`/`ExpressionSanitizer`（全角→半角/千分位/币种剔除 + originMap 位移回填）/`ExpressionLexer`（数字/科学计数/单位 `to` 前瞻确认/隐式乘法边界）/`ExpressionParser`（递归下降 + 优先级/结合性/隐式乘法 + `NESTING_TOO_DEEP`）/`ExpressionEvaluator`（Decimal 主链路 + 超越函数 double 回装 + 内联 `to` 换算 + `formatDecimal`）+ 83 测试（lexer 25/parser 25/evaluator 33），**130 例全绿 0 警告**（`0.1+0.2=0.3` Decimal 精确 + `EVAL_STEP_LIMIT` DoS 红线 + 全等价）。
- 2026-11-10 **阶段 1·模块 #4/#5 通过（日历/农历，合并执行）**：移植 `lib/tools/calendar/` 纯内核（`{date_math,tz_math,resolve_expression,marker_math,holiday_table,lunar_math}.dart` + `calendar_provider.dart` 纯数据子集）→ `:core/calendar/`（7 源文件）+ 45 例 JUnit，**175 例全绿 0 警告**。**用户拍板（最高险点裁决）**：lunar 引擎引入 `cn.6tail:lunar:1.7.8` Maven 依赖（6tail 官方 Java 移植，与仓内 Dart 包同作者同版本号，MIT、零传递依赖）替代手翻 ~5000 行天文算法；`timezone` 由 java.time 替代（JDK 内置 IANA tzdb，缩写走 DST 敏感显示名）。移交：工具面测试组随 #8、`IcsHolidayProvider` 随 #6（依赖 ICS feed 端口）。
- 2026-11-10 **阶段 1·模块 #6 通过（ICS 解析/PII）**：移植 `lib/mcp/{ics_parser,pii_mask}.dart` + `composite_calendar_provider.dart` 合并编排 + `IcsHolidayProvider`（#4 移交件）→ `:core`（`core/ics/` IcsParser/PiiMask；`core/calendar/` CalendarFeedTypes/IcsHolidayProvider/CompositeCalendarProvider）+ 28 例 JUnit，**203 例全绿 0 警告**。端口 JVM 同步化（Future→同步签名，HTTP 异步适配随 #9）；ICS「名义 UTC」→ LocalDateTime 墙钟模型；非法日期 fail-visible（Dart 是静默滚动）。移交：`IcsFeedProvider`（HTTP+KV I/O）+ URL 护栏随 #9。
- 2026-11-10 **阶段 1·模块 #7 通过（MCP 内核）**：移植 `lib/mcp/{jsonrpc,mcp_server,tool_face,category_tool_face,settings_kv,settings_keys,secret_store}.dart` → `:core/mcp/`（JsonRpc/Jsons/ToolFace/McpServer/CategoryToolFace G1–G5/Settings/SecretStore+SecretAwareKv 分流）+ `core/action/CommandGateway.kt`（#8 的 `lib/action/*` 部分因依赖闭包提前）+ 15 例 JUnit，**218 例全绿 0 警告**。**新依赖**：`com.google.code.gson:gson:2.11.0`（JSON-RPC 必需，Apache-2.0 零传递依赖，编解码对齐 Dart jsonEncode 语义）。端口 JVM 同步化延续。移交：`tool_face_assembly` 及其测试随 #8；`McpController`/HTTP 传输随 #9；Keystore 平台通道随 :app（阶段 2）。
- 2026-11-10 **阶段 1·模块 #8 通过（领域网关+命令层，:core 阶段 1 收官）**：移植 4 域领域网关（math 4 action/geo 9/weather 5/system_pim 15 含 5 W 档）+ service（WeatherCityStore/Actors、MarkerStore、CalendarActors 双注册）+ 命令族 + `ToolFaceAssembly.kt` 双通道装配收口 + CALENDAR_WRITE_ACTIONS；#6 移交件回捞（SSRF URL 护栏/B1 时区端口/标记读写端口/toJson）。**4 域 33 action 与 domain_gateway.md 矩阵闭环**。缺省源 fail-closed Null 实现（真实 HTTP 源随 #9 注入）。推迟阶段 2：ui_ports 3 投影 + 3 测试、settings_actors/geo_last_location_actor（依赖 repository）。移植测试 7 文件 146 例，**364 例全绿 0 警告**。

## 断点
- [断点] 下一步：等待用户指令：flutter test 3 例存量失败（calendar_strip_midstate 慢拖类，疑 pagespilt 拆分回归，非本窗口改动）；裁决后继续阶段 2 收口（真机走查清单已落 plan.md）

---
memo: todos
format: v3
epic: native-migration
---

# native-migration · 域内待办
- [ ] [2026-11-10] (风险) P2-6 平台源仅经构建与合并清单门禁，FusedLocation（GMS 21.2.0）与 READ_CALENDAR 运行时授权、缺权限 fail-closed 行为须真机侧载走查验证 (src: ai)
- [ ] [2026-11-10] (风险) AndroidLocationSensor.compass 仍带 DEGRADE 标记（磁力计连续事件流未接入同步端口）；收敛条件为接 SensorManager 缓存方位角并补真机验证后删标 (src: ai)
- [ ] [2026-11-10] (风险) 日历月格用内置 CnHolidayProvider.cnHolidayBundled（离线 2026 表），MCP 工具面节假日源仍为 IcsHolidayProvider（订阅驱动）；两套 holidays 实例口径差异待后续子任务收敛为单点注入 (src: ai)
- [ ] [2026-11-10] (风险) :core 测试源码新鲜编译仍有约 29 条 unchecked cast / 冗余 !! 警告，与阶段 1 记为 0 警告的口径不符（主源码已 0 警告）；后续子任务收敛，勿把测试警告混入门禁结论 (src: ai)
- [ ] [2026-11-10] (风险) 自动归并暂缓：context/epics/native-migration/ 整目录 untracked（devlog 22 条流水无 git 历史），§4 归并清空追加区会丢过程流水；先由用户提交该目录再执行 ::merge (src: ai, git ls-files)

- [x] [2026-11-09] (决策) (层:L0) (重:重) 【核心分叉】已选 **策略 A**（全量 Kotlin 移植，彻底移除 Flutter 引擎）；地图 = **高德原生 SDK** (src: 用户)
- [x] [2026-11-09] (阶段0) (层:L2) (重:重) 建独立 `native/` 零 Flutter Gradle 工程（自带 wrapper + 纯 JVM `:core` + 根 `allprojects{repositories}` + JUnit BOM）作为移植内核落点（`:app` 阶段 2 再加，届时依赖 `:app → :core`）(src: ai)
- [x] [2026-11-09] (阶段0·PoC) (层:L2) (重:中) 范式验证 ✅：`coord_convert` → `CoordConvert.kt` + 坐标两组 11 例 → `CoordConvertTest.kt`，`native/gradlew :core:test` **BUILD SUCCESSFUL 11 例全绿** (src: ai)
- [x] [2026-11-09] (阶段1·M1) (层:L2) (重:中) 内核移植·geo 静态图/RDP/签名 ✅：`{static_map_url,rdp,amap_sign}.dart` → `{StaticMapUrl,Rdp,AmapSign}.kt` + 对应 13 例，**24 例全绿**（累计）(src: ai)
- [x] [2026-11-09] (阶段1·M2) (层:L2) (重:重) 内核移植·单位换算 ✅：`lib/tools/math/{unit_definition,unit_registry,unit_converter,convert_result}.dart` → `{UnitDefinition,UnitRegistry,UnitConverter,ConvertResult}.kt` + 23 例，**47 例全绿（累计）0 警告** (src: ai)
- [x] [2026-11-10] (阶段1·M3) (层:L2) (重:重) 内核移植·表达式内核 ✅：`decimal`→`Decimal.kt`（BigDecimal 包装）+ `{math_error,expression_sanitizer,lexer,parser,evaluator}.dart` → `:core/math/` + 83 例（lexer 25/parser 25/evaluator 33），**130 例全绿（累计）0 警告**（src: ai）
- [ ] (阶段1) (层:L2) (重:重) 内核移植（按 plan 序，纯→复杂，每模块以移植测试为门禁）：geo 内核 → math（expression/unit，Decimal 精度）→ calendar（date/lunar/tz/holiday）→ ICS 解析/PII → mcp server/jsonrpc/tool_face → 各 domain tool → service（MethodChannel 拆原生） (src: ai)
- [ ] (阶段1·风险) (层:L2) (重:重) 外部包算法移植：lunar（1900–2100 农历/节气，无 Kotlin 等价物，翻包内算法 + 表驱动测试）+ timezone（DST）+ decimal（Kotlin 用 BigDecimal/自研保 `0.1+0.2=0.3`） (src: ai)
- [ ] (阶段1·风险) (层:L2) (重:重) 635 测试移植：内核相关部分逐条移植 Kotlin JUnit，作移植验收门禁（正确性护栏不破坏） (src: ai)
- [ ] (阶段2) (层:L3) (重:重) UI 重写 Compose（:app）：消费 `:core` 结果，ui_ports 投影口径；geo 页 = 高德原生 SDK（Native Key 申请）；weather/calendar/calculator/dashboard/settings 逐页 (src: ai)
- [ ] (阶段3) (层:L3) (重:重) 拆 Flutter 引擎：`McpBinderService` 改直连 `:core`（去 FlutterEngine/DartExecutor）+ `MainActivity` 换 Compose + Gradle 剥离 libflutter/libapp + 退役 Flutter 插件 channel (src: ai)
- [long] (风险) (层:L2) (重:中) 高德 Native Key 申请（SHA1 + 包名 com.goodhub.goodtools）审核周期——阶段 2 geo 页前须到位 (src: 用户)

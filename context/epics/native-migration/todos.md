---
memo: todos
format: v3
epic: native-migration
---

# native-migration · 域内待办
- [ ] [2026-11-10] (风险) app-debug-bridge 语义树对 Compose UI 锚点稀疏（collectDebugUiTree 走 View 树，仅到 ComposeView 层级）；细粒度锚点定位需后续在关键 Composable 加 semantics { contentDescription } 映射，或截图+坐标兜底 (src: ai)
- [ ] [2026-11-10] (文档) 阶段 3 切换影响清单待执行：AGENTS.md/coding-standards.md/index.md/plan.md 的架构表述已勘误（2026-11-10），build-apk.sh 与 release-r2.sh 已切 gradle；剩余核对 docs/product/*.md 的 Flutter 实现表述是否需勘误 (src: ai)
- [ ] [2026-11-10] (风险) McpControllerTest 单例偶发 ConnectException（flaky，enable 后接 accepter 竞态）；阶段 3 前若要根治需在测试侧加就绪等待，但核心测试写保护须经用户授权才可改 (src: ai)
- [ ] [2026-11-10] (风险) 自动化测试工具若常驻 adb forward tcp:8765，会与本机 :core:test 的 McpControllerTest 抢端口（本轮实证 5 例 BindException）；跑门禁前 adb forward --remove tcp:8765、跑完恢复；另原生壳无 androidTest/uiautomator 依赖，Flutter widget 自动化栈需改 Compose semantics 或补 instrumentation 依赖 (src: ai)
- [x] [2026-11-10] (文档) 仓内 adb 口径漂移：tool/mcp-bridge/README.md、stdio-bridge.mjs、docs/product/overview.md、ui-console.md 及 native/core 的 HttpTransport/McpController 注释仍写 adb reverse，而 P2-10 已勘误为 adb forward（reverse 占设备 8765 致 bind 失败）；自动化测试工具接入前须同步勘误 (src: ai)
  - [x] [2026-11-10] 完成：全仓 13 处 reverse→forward 已替换（devlog/todos 历史流水除外），grep 复扫 0 残留 (src: ai)
- [ ] [2026-11-10] [Fact] (风险) 真机视觉复验未完成：设备 USB 连续两次掉线；重连后需复验各页并重建 adb forward tcp:8765 tcp:8765（走查 #4 依赖该转发） (src: ai)
- [ ] [2026-11-10] [Fact] (风险) [long] 原生 UI 为视觉与信息架构对齐，非 1:1 功能复刻：~~计算器缺 IME Guard/粘贴裂变/弹性槽位~~（IME Guard 与粘贴裂变已补，弹性槽位仍缺）、~~日历缺无限滚动/密度点/三级缩放~~（三项已补）、~~地图缺瓦片交互画布~~（Lite3dMap 原生画布已接，待真机复验渲染手感）、~~地图缺收藏/定位平台源~~（收藏/定位平台源已接，定位切高德双轨）、~~天气缺真 DraggableScrollableSheet~~（仍缺，涉及手感调校留真机走查一起） (src: ai)
- [ ] [2026-11-10] (风险) P2-6 平台源仅经构建与合并清单门禁，FusedLocation（GMS 21.2.0）与 READ_CALENDAR 运行时授权、缺权限 fail-closed 行为须真机侧载走查验证 (src: ai)
- [ ] [2026-11-10] (风险) AndroidLocationSensor.compass 已接 SensorManager（TYPE_ROTATION_VECTOR 惰性监听 + 方位角缓存，DEGRADE 换 UNCERTAIN）；收敛条件为真机复验方位角/精度档映射后删 UNCERTAIN (src: ai)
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
- [x] [2026-11-09] (风险) (层:L2) (重:中) 高德 Native Key 申请——✅ 2026-11-10 申请完成并注入（.env `AMAP_NATIVE_KEY` → manifest meta-data，装机核验非空）；剩余：Lite3dMap 地图画布 / AMapSearch LBS / AMapLocation 定位切换接线 + 真机验证（新增待办） (src: 用户)

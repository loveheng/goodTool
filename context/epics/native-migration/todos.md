---
memo: todos
format: v3
epic: native-migration
---

# native-migration · 域内待办
- [ ] [2026-11-11] (环境) (block) (层:L1) (重:中) S0｜S0-2 资源阻塞：.env 缺 RELEASE_STORE_FILE/RELEASE_STORE_PASSWORD/RELEASE_KEY_ALIAS/RELEASE_KEY_PASSWORD 与自有 keystore，须用户提供后才能签名并加发布链校验 (src: ai)
- [ ] [2026-11-11] (测试) (层:L4) (重:重) G0 真机门：Release 包冷启 + Binder tools/list 四域 33 action + 出网四处（天气/高德/ICS/自更新）抽样；过门前 app-release-unsigned.apk 禁止发布 (src: ai)
- [ ] [2026-11-11] (环境) (层:L1) (重:中) S0｜S0-1 开 R8 + 分区 keep（AIDL/Gson/高德/序列化）+ SDK consumer rules 实证；验收 = Release 冷启无 NoSuchMethodError (src: ai)
- [ ] [2026-11-11] (环境) (层:L1) (重:轻) S0｜S0-2 签名接线已通（build.gradle 读 RELEASE_* + release-r2 未签名拒绝发布）；验收 = assembleRelease 产物已签名，仍待用户提供自有 keystore（资源阻塞未解） (src: ai)
- [ ] [2026-11-11] (风险) (层:L1) (重:中) S0｜S0-3 FGS dataSync 换 specialUse（Manifest 类型+subtype 属性+权限）+ POST_NOTIFICATIONS 运行时申请（MainActivity）已落代码；验收 = Android 15 夜间随调随起 tools/list 非空、通知可见（待 G0 真机门） (src: ai)
- [ ] [2026-11-11] (文档) (层:L3) (重:轻) S0｜S0-4 docs-lint 通过、职责三分已复核；ui-design.md §2/§3.2 已改 Kotlin 落点，§7/§8 整章仍含 Dart 路径（lib/ui/lib/mcp/ChangeNotifier 等），留待文档专项回写 (src: ai)
- [ ] [2026-11-11] (功能) (层:L2) (重:中) S1｜S1-1 契约冻结清单（33 action / 错误码 / Binder 帧 / 7 Port / 版本源）+ 机械对账断言 1:1 (src: ai)
- [ ] [2026-11-11] (功能) (层:L1) (重:中) S1｜S1-2 K1-K6 正则护栏 + --json/--self-test 违规探针 + pre-commit-gate 按 .kt 改动分派 (src: ai)
- [ ] [2026-11-11] (测试) (层:L3) (重:中) S1｜S1-3 类型级护栏四条（UI 依赖方向 / 只读状态 / 端口层零 Android）随 UI v2 生效 (src: ai)
- [ ] [2026-11-11] (测试) (层:L3) (重:重) S1｜S1-4 黄金向量集 + 语义评审闸门（期望值人工构造并签字、每命令配边界与拒绝码用例） (src: ai)
- [ ] [2026-11-11] (测试) (层:L4) (重:重) S1｜S1-5 基线采集器（导航驱动 / 状态注入 / 固定 DPR）+ 页面×状态×hash 清单 + 人工签字 (src: ai)
- [ ] [2026-11-11] (环境) (层:L1) (重:中) S1｜S1-6 从 Git 历史补迁移前基线 tag 或 legacy-reference 归档，保持可检出供向量对拍 (src: ai)
- [ ] [2026-11-11] (测试) (层:L4) (重:重) S2｜S2-1 12 项真机走查闭环 + 14 处 UNCERTAIN/DEGRADE 三选一收敛（实证删标 / 升 ADR / 转风险待办） (src: ai)
- [ ] [2026-11-11] (功能) (层:L4) (重:重) S2｜S2-2 ViewModel/StateFlow + 协程替 8 处 Handler/Executors + 进程查杀/预测性返回双路径验收 (src: ai)
- [x] [2026-11-11] (优化) (层:L4) (重:中) S2｜S2-3 Compose 稳定性报告 + 设计系统三层（原语组件）+ Day-2 四步流水线写入 coding-standards.md (src: ai)（完成：报告开关+conf 声明+G4 门禁；L1 令牌/L2 主题/L3 ui/primitives 三层贯通；§10 四步流水线+四道门禁；全量门禁绿）
- [ ] [2026-11-11] (文档) (层:L2) (重:轻) S3｜S3-1 成本实测账 + review/playbook 转 active + lessons 归并 + ::done 结算 (src: ai)
- [ ] [2026-10-20] (风险) app-debug-bridge 语义树对 Compose UI 锚点稀疏（collectDebugUiTree 走 View 树，仅到 ComposeView 层级）；细粒度锚点定位需后续在关键 Composable 加 semantics { contentDescription } 映射，或截图+坐标兜底 (src: ai)
- [ ] [2026-10-20] (文档) 阶段 3 切换影响清单待执行：AGENTS.md/coding-standards.md/index.md/plan.md 的架构表述已勘误（2026-11-10），build-apk.sh 与 release-r2.sh 已切 gradle；剩余核对 docs/product/*.md 的 Flutter 实现表述是否需勘误 (src: ai)
- [ ] [2026-10-20] (风险) McpControllerTest 单例偶发 ConnectException（flaky，enable 后接 accepter 竞态）；阶段 3 前若要根治需在测试侧加就绪等待，但核心测试写保护须经用户授权才可改 (src: ai)
- [ ] [2026-10-20] (风险) 自动化测试工具若常驻 adb forward tcp:8765，会与本机 :core:test 的 McpControllerTest 抢端口（本轮实证 5 例 BindException）；跑门禁前 adb forward --remove tcp:8765、跑完恢复；另原生壳无 androidTest/uiautomator 依赖，Flutter widget 自动化栈需改 Compose semantics 或补 instrumentation 依赖 (src: ai)
- [x] [2026-11-10] (文档) 仓内 adb 口径漂移：tool/mcp-bridge/README.md、stdio-bridge.mjs、docs/product/overview.md、ui-console.md 及 native/core 的 HttpTransport/McpController 注释仍写 adb reverse，而 P2-10 已勘误为 adb forward（reverse 占设备 8765 致 bind 失败）；自动化测试工具接入前须同步勘误 (src: ai)
  - [x] [2026-11-10] 完成：全仓 13 处 reverse→forward 已替换（devlog/todos 历史流水除外），grep 复扫 0 残留 (src: ai)
- [ ] [2026-11-10] (风险) 真机视觉复验未完成：设备 USB 连续两次掉线；重连后需复验各页并重建 adb forward tcp:8765 tcp:8765（走查 #4 依赖该转发） (src: ai)
- [ ] [2026-11-10] (文档) 阶段 3 切换影响清单待执行：AGENTS.md/coding-standards.md/index.md/plan.md 的架构表述已勘误（2026-11-10），build-apk.sh 与 release-r2.sh 已切 gradle；剩余核对 docs/product/*.md 的 Flutter 实现表述是否需勘误 (src: ai)
- [ ] [2026-11-10] (风险) P2-6 平台源仅经构建与合并清单门禁，FusedLocation（GMS 21.2.0）与 READ_CALENDAR 运行时授权、缺权限 fail-closed 行为须真机侧载走查验证 (src: ai)
- [ ] [2026-11-10] (风险) AndroidLocationSensor.compass 已接 SensorManager（TYPE_ROTATION_VECTOR 惰性监听 + 方位角缓存，DEGRADE 换 UNCERTAIN）；收敛条件为真机复验方位角/精度档映射后删 UNCERTAIN (src: ai)
- [ ] [2026-11-10] (风险) 日历月格用内置 CnHolidayProvider.cnHolidayBundled（离线 2026 表），MCP 工具面节假日源仍为 IcsHolidayProvider（订阅驱动）；两套 holidays 实例口径差异待后续子任务收敛为单点注入 (src: ai)
- [ ] [2026-11-10] (风险) :core 测试源码新鲜编译仍有约 29 条 unchecked cast / 冗余 !! 警告，与阶段 1 记为 0 警告的口径不符（主源码已 0 警告）；后续子任务收敛，勿把测试警告混入门禁结论 (src: ai)
- [ ] [2026-11-10] (风险) 自动归并暂缓：context/epics/native-migration/ 整目录 untracked（devlog 22 条流水无 git 历史），§4 归并清空追加区会丢过程流水；先由用户提交该目录再执行 ::merge (src: ai, git ls-files)
- [x] [2026-11-09] (决策) (层:L0) (重:重) 【核心分叉】已选 策略 A（全量 Kotlin 移植，彻底移除 Flutter 引擎）；地图 = 高德原生 SDK (src: 用户)
- [x] [2026-11-09] (阶段0) (层:L2) (重:重) 建独立 native/ 零 Flutter Gradle 工程（自带 wrapper + 纯 JVM :core + 根 allprojects{repositories} + JUnit BOM）作为移植内核落点（:app 阶段 2 再加，届时依赖 :app → :core）(src: ai)
- [x] [2026-11-09] (阶段0·PoC) (层:L2) (重:中) 范式验证 ✅：coord_convert → CoordConvert.kt + 坐标两组 11 例 → CoordConvertTest.kt，native/gradlew :core:test BUILD SUCCESSFUL 11 例全绿 (src: ai)
- [x] [2026-11-09] (阶段1·M1) (层:L2) (重:中) 内核移植·geo 静态图/RDP/签名 ✅：{static_map_url,rdp,amap_sign}.dart → {StaticMapUrl,Rdp,AmapSign}.kt + 对应 13 例，24 例全绿（累计）(src: ai)
- [x] [2026-11-09] (阶段1·M2) (层:L2) (重:重) 内核移植·单位换算 ✅：lib/tools/math/{unit_definition,unit_registry,unit_converter,convert_result}.dart → {UnitDefinition,UnitRegistry,UnitConverter,ConvertResult}.kt + 23 例，47 例全绿（累计）0 警告 (src: ai)
- [x] [2026-11-10] (阶段1·M3) (层:L2) (重:重) 内核移植·表达式内核 ✅：decimal→Decimal.kt（BigDecimal 包装）+ {math_error,expression_sanitizer,lexer,parser,evaluator}.dart → :core/math/ + 83 例（lexer 25/parser 25/evaluator 33），130 例全绿（累计）0 警告（src: ai）
- [ ] (功能) (层:L2) (重:重) 阶段1｜内核移植（按 plan 序，纯→复杂，每模块以移植测试为门禁）：geo 内核 → math（expression/unit，Decimal 精度）→ calendar（date/lunar/tz/holiday）→ ICS 解析/PII → mcp server/jsonrpc/tool_face → 各 domain tool → service（MethodChannel 拆原生） (src: ai)
- [ ] (风险) (层:L2) (重:重) 阶段1｜外部包算法移植：lunar（1900–2100 农历/节气，无 Kotlin 等价物，翻包内算法 + 表驱动测试）+ timezone（DST）+ decimal（Kotlin 用 BigDecimal/自研保 0.1+0.2=0.3） (src: ai)
- [ ] (风险) (层:L2) (重:重) 阶段1｜635 测试移植：内核相关部分逐条移植 Kotlin JUnit，作移植验收门禁（正确性护栏不破坏） (src: ai)
- [ ] (功能) (层:L3) (重:重) 阶段2｜UI 重写 Compose（:app）：消费 :core 结果，ui_ports 投影口径；geo 页 = 高德原生 SDK（Native Key 申请）；weather/calendar/calculator/dashboard/settings 逐页 (src: ai)
- [ ] (功能) (层:L3) (重:重) 阶段3｜拆 Flutter 引擎：McpBinderService 改直连 :core（去 FlutterEngine/DartExecutor）+ MainActivity 换 Compose + Gradle 剥离 libflutter/libapp + 退役 Flutter 插件 channel (src: ai)
- [x] [2026-11-09] (风险) (层:L2) (重:中) 高德 Native Key 申请——✅ 2026-11-10 申请完成并注入（.env AMAP_NATIVE_KEY → manifest meta-data，装机核验非空）；剩余：Lite3dMap 地图画布 / AMapSearch LBS / AMapLocation 定位切换接线 + 真机验证（新增待办） (src: 用户)

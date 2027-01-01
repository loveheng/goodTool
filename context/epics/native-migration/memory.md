---
dev-loop: memory
format: v1
epic: native-migration
total-merged: 3
last-merge: 2026-11-11
state: planning
---

# native-migration

- [挂载] docs/project/native-migration-plan.md （策略 A 执行计划 SSOT）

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

- 2026-11-10 **阶段 2 运行时骨架（P2-0~P2-1）**：`:app` 脚手架（AGP 9.1 + Compose，零 Flutter）+ AndroidSettingsKv / KeystoreSecretStore 凭证分流 + `GoodToolsRuntime` 单点装配（HTTP 调试与 Binder 生产双通道共用 `buildDefaultToolFace`）+ `McpForegroundService` 前台保活 + `McpBinderService` 直连 :core（去 FlutterEngine，保留 F1 终帧切片与 B1 超时）+ Binder SDK 0.2.0 离线仓 + native/.gitignore。
- 2026-11-10 **设置页写路径（P2-2）**：四组用户侧 Actor 统一登记 gateway；`SettingsPort` 类型化写面（dispatchUser、凭证掩码回显）+ Compose 设置页四卡片；:app JVM 单测起步。
- 2026-11-10 **计算器子页（P2-3）**：移植 `CalculatorPort`（CalcView 双轨 / evalLine 行内调度：ans、百分号、全角、单位换算分流）+ 14 例单测；三 Tab 控制台 + 能力 hub + 计算器草稿纸子页。
- 2026-11-10 **天气子页（P2-4）**：`weatherProvider` 单点同时注入工具面与 `WeatherPort`；`WeatherCityPort`（城市增删经 dispatchUser）+ 天气子页四卡片。
- 2026-11-10 **日历子页（P2-5~P2-7）**：`CalendarPort`（42 格月格信息层）+ `CalendarSnapshotPort`（当日事件/标记/warnings）；`calendarFeeds` / `calendarMarkerStore` 提升为同源单点；快照卡含 READ_CALENDAR 未授权跳设置引导。
- 2026-11-10 **平台源与地图页（P2-6/P2-8）**：`AndroidLocationSensor`（FusedLocation 21.2.0 分档回退）与 `AndroidSystemCalendarPort`（Instances 查询）注入运行时；`amapHttp` 单点人机同源；地图子页（静态图 + LBS 搜索 + 纠偏，零 Native Key 零新依赖）；compass 留 DEGRADE 标记待收敛。
- 2026-11-10 **阶段 2 收口（P2-9）**：native 门禁全绿（:core 514 + :app 10）；debug APK 33M（0.1.4+38）；Flutter 侧 arch-guard 8 条全过 + analyze 0 issue，flutter test 发现 3 例存量失败（calendar_strip_midstate 慢拖类，疑 pagespilt 拆分回归，已按越界暂停移交处置）；真机走查清单 12 项落 plan.md。
- 2026-11-10 **阶段 2 结算与走查 #4 全链**：pagespilt 3 例存量失败修复回 635 全绿；HTTP 传输层三连败（com.sun.* Android 无类 / NanoHTTPD 绑全接口 / smart-http AIO 挂起）定版自研 mini HTTP（ServerSocket BIO 仅绑回环，lessons 已记）；P2-10 令牌掩码补点按全文；真机走查 #4 全链过（tools/list 4 域 33 action、401/202/错误模型化、unit_convert 中文别名）；工具面 4 域聚合为代理设计（用户确认）。
- 2026-11-10 **UI 一次性对齐改写（S2）**：新增 AppTheme/AppComponents/AppShell（暗色 token、7 件共用组件、抽屉三 Tab）+ 12 页面重写对齐 ui-design.md/ui-console.md；修复 badge 机器码直出；:core 契约零改动，524 例全绿。
- 2026-11-10 **默认配置合规注入与迁移**：高德/和风四默认值经 .env → buildConfigField → GoodToolsRuntime.defaultedKv 回落链（设置显式优先，仓库零明文）；后迁仓库根 .env；GeoFavoritePort + 地图六分段（搜索/路线/收藏/测距/天气/纠偏）。
- 2026-11-10 **解耦准备与阶段 3 切换（用户拍板全量切换）**：native/version.properties 立 native 唯一版本源 + pre-commit-gate 双布局分派；native/ 提升为仓根，Flutter 面（android/ lib/ pubspec 等）退役，脚本链切 gradle，AGENTS.md 重写为 Kotlin 红线（R1-R5/R7），coding-standards/index/ui-design 文档全量 Kotlin 化；门禁全绿（:core 514 + :app 30）。
- 2026-11-10 **高德原生 SDK 三件接线**：Lite3dMap 三合一 AAR 离线集成 + Native Key（SHA1+包名，.env AMAP_NATIVE_KEY → manifestPlaceholders）注入生效；AmapMapCanvas 原生地图画布替代静态图、AmapLocationSensor+FallbackLocationSensor 双轨定位、AmapLbsPort 原生优先异常回落 REST；真机复验前 UNCERTAIN。
- 2026-11-10 **app-debug-bridge 0.2.0 接入 + 走查反馈两轮修复**：debug-only 调试桥（uiTree/screenshot/action，token 经 logcat）；第一轮：汉堡/返回互换、快照卡重试+描述展开、去地点敏感字段；第二轮：bridge 日志行补 `[debug-bridge]` 前缀修桥发现失败、calculator 头部副标题缩短+辅键条右缘渐隐、日历落定月分隔签去重+月条带 396dp 六行完整+根页可滚动；复验截图通过（0.1.4+42）。
- 2026-11-10 **走查反馈三/四轮**：月档档位控件改「月条带」（消重复月份）；月份块边界跨月周重复修复（周归属多数裁定，全表每天恰一次）。
- 2026-11-10~11 **UI 还原五批**（对齐旧版 Flutter UI，差异清单 = ui-restore-checklist.md，P0 约 35 条）：①计算器 C1-C8（DraftPort R1/R5、两段式删块、括号配对、错误跳根因行、两行迟滞沉降）②日历 L 批（CalendarSheetPanel 四档吸附、DatePicker 跳转、年档迷你日阵、授权 ON_RESUME 自愈重拉）③地图 G 批（选点状态机四模态 chip、测距打点集、收藏表单还原、纠偏独立化）④天气 W 批（逐城摘要预热、乐观删除+回滚）⑤设置+框架 F 批（☰ 范围收敛、能力页文案对齐、图钉防连点）。遗留逐条登记 checklist（L6 月视图三态需 :core 端口、双指捏合、滚动接力链等）。
- 2026-11-11 **耗电修复**：`releaseCompass()` 成对释放，罗盘监听离场注销（传感器实测连接清零）；日历条带大屏适配两轮落定 = band 包裹 onGloballyPositioned 实测顶偏移动态填满（弃 236dp 估算），日程面板浮层化（BottomCenter 覆盖语义 + 条带 weight(1f)）。
- 2026-11-11 **UX 批量走查四类**：不顺手六项（pickMode 激活钮可达、凭证成功才清空、令牌确认弹窗、收藏两段确认、权限 Denied/Missing 分色）、反馈缺失九项 F1-F9（天气搜索 loading、服务启停在途禁用、草稿保存失败提示等）、误解六项 M1-M6（撤销倒计时独立、Host 卡读实际生效值、token 30s 回掩码等）、发现性五项 D1-D5 + 低优先级五项 L1-L5（双通道兜底、snackbar 人话化）。
- 2026-11-11 **日历极简化两轮**（用户口径：悬浮控件挤占功能面积）：删副标题/档位钮行/常驻提示行；弹出层手势化 + nestedScroll 滚动接力（升降档/关闭）、把手行点按=关闭；后回补 Refresh 图标、near 档吸附 minOf 修正、月分隔签与月块小标互斥。手势兜底豁免留痕见 plan 决策日志。
- 2026-11-11 **人类视角文案清理**：架构黑话/开发术语→人话（抽屉副标、药丸重复小字、能力页术语等）；遗留观察项：抽屉动画期快速点击丢失（框架 ModalNavigationDrawer 行为，低成本无解）。
- 2026-12-30 **批次二发布链预检（S0-1/S0-3 实证闭环）**：S0-1 R8 已开 + proguard-rules.pro 18 条 keep 齐备；S0-3 FGS specialUse 实证 isForeground=true/types=0x40000000/channel=mcp_service；Release 签名 apksigner 验证通过（指纹 12c067fd…）；G0 门 Binder 侧通，HTTP 8765 被 shiguang 占用属环境事实非代码缺陷。
- 2026-12-30 **S1 门禁 6 条账实对账全部事实收敛清除**：契约冻结断言（ContractFreezeTest 47 action/错误码全集）/K1-K6 护栏 + pre-commit-gate 按 .kt 分派/类型级护栏/黄金向量对拍/基线采集 Runner（debug-regression.sh 编排）/legacy-reference tag——逐条实证在位；域内原待办系 Flutter 时代计划口径未回收。
- 2027-01-01 **测试地基 flaky 根治**（用户授权改核心测试）：McpControllerTest 增 enableReady 就绪等待（enable 返回值断言 + HTTP ping 轮询 2s 超时），6 处 enable 调用点全量切换，端口占用/时序问题确定性失败带真实原因；删除无引用 assertNull0；todos #12 端口占用半边随之吸收。

## 断点
- [断点] 下一步：G0 真机门（唯一剩余，A-D 批次收官完成 01-01）——S0-3 FGS 夜间四项核对 + P2-6 平台源授权走查，待真机到场；过门后 ::done 结算评估

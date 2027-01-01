---
status: active
updated: 2027-01-01
---

# goodTools · 功能 → 代码落点索引

> 域级锚点表，禁止一次性铺满：随实现长出来。落点精确到仓库相对路径；改前先查本表，跨域改动先登记再动手。机制与登记纪律见项目索引 skill（`.agents/skills/goodTools-index/SKILL.md`）。阶段 3 切换后本表只登记 Kotlin 工程（`core/` + `app/`）；Dart 侧落点已随 Flutter 环境退役（迁移史见 `native-migration-plan.md` 与各 epic devlog）。

## 1. 代码落点

| 域 | 功能 | 代码落点 | 备注（定位必读） |
|----|------|----------|------------------|
| 构建根 | Gradle 工程根（`:core` + `:app`） | `build.gradle.kts`、`settings.gradle.kts`、`gradle/`、`version.properties` | 版本源 = 仓库根 `version.properties`（唯一出处）；Binder SDK 离线仓解析在根 `build.gradle.kts` repositories（mavenLocal + 姊妹仓 `../goodhub-mcp-sdk/dist/maven-repo`，现 0.6.0） |
| MCP 内核 | JSON-RPC、MCP server、工具面接口、KV/SecretStore、传输 | `core/src/main/kotlin/com/goodhub/goodtools/core/mcp/{JsonRpc,Jsons,McpServer,ToolFace,McpController,HttpTransport,Settings,SecretStore,QWeatherProvider}.kt` | `:core` 纯 JVM（红线 R4 禁 android）；`McpController` 做稳定事件代理（server 重建不断流）；mini HTTP 自研传输（仅绑回环，三连败定版见 lessons [Jdk专有API]） |
| 命令层（唯一写入口） | CommandGateway 分发（AI 侧 + 用户侧物理分离） | `core/src/main/kotlin/com/goodhub/goodtools/core/action/CommandGateway.kt` | R1：UI 写路径经 `dispatchUser`（用户侧注册表 AI 不可触达）；写操作返回变更后最新状态 |
| 领域网关 | 四域 44 action（math 4 / geo 26 含 12 W 档 / weather 5 / system_pim 15；S1 marker/group CRUD、S3 导入导出、geo S1 marker_search/near；trip_* 7 action 已随行程功能退役删除，2026-12-24） | `core/src/main/kotlin/com/goodhub/goodtools/core/tools/{MathTool,GeoTool,GeoMarkerTool,WeatherTool,SystemPimTool}.kt` | 契约 SSOT = `docs/project/domain_gateway.md`（G1–G6）；action 名 1:1 沿用 `docs/product/*.md`；W 档只 buildCommand，校验下沉 Actor |
| 装配件 | 工具面装配收口（HTTP 调试通道 + Binder 生产通道共用同一份） | `core/src/main/kotlin/com/goodhub/goodtools/core/ToolFaceAssembly.kt` | `buildDefaultToolFace` 单点；新增能力只改本文件，两通道同步生效；高德 Key/和风默认值经 `webKeyFallback`/BuildConfig 注入 |
| 日历内核 | 日期/农历/时区/节假日/标记推演 + ICS 解析 + PII | `core/src/main/kotlin/com/goodhub/goodtools/core/calendar/*.kt`、`core/src/main/kotlin/com/goodhub/goodtools/core/ics/{IcsParser,PiiMask}.kt` | `DateMath`（禁 LocalDateTime.now() 于纯计算层）/`LunarMath`（cn.6tail:lunar 引擎）/`CnHolidayProvider`（内置 2026 表，OTA 种子）/`IcsHolidayProvider`（ICS 驱动）/`CompositeHolidayProvider`（单点组合：ICS 优先内置表回落）/`MarkerMath`（42 格月网格 + badge）；ICS 时间解析禁 UTC 语义（名义 UTC = 墙钟） |
| 计算器内核 | 表达式（Sanitizer/Lexer/Parser/Evaluator）+ 单位换算 + Decimal | `core/src/main/kotlin/com/goodhub/goodtools/core/math/*.kt`、`core/src/main/kotlin/com/goodhub/goodtools/core/tools/UnitTool 件`（unit/convert 相关） | Decimal 主链路（`0.1+0.2=0.3` 精确）+ `EVAL_STEP_LIMIT` DoS 红线；11 量纲 × 4 transform；契约见 `product/calculator.md` 附录 A |
| geo 内核 | 坐标纠偏 / RDP 抽稀 / 静态图 URL / 高德签名 / REST 端口 | `core/src/main/kotlin/com/goodhub/goodtools/core/geo/*.kt`、`core/src/main/kotlin/com/goodhub/goodtools/core/mcp/GeoProvider.kt` | WGS-84→GCJ-02 归一收口 `CoordConvert.normalize`；未注入源 fail-closed `ERR_AMAP_KEY_MISSING` |
| UI 适配层 | 类型化视图模型 + 内核调用收口（零 Android，可 headless 单测） | `core/src/main/kotlin/com/goodhub/goodtools/core/ports/*.kt` | `CalculatorPort`/`CalendarPort`/`CalendarSnapshotPort`（含 `density` 区间逐日密度）/`WeatherPort`/`WeatherCityPort`/`SettingsPort`/`GeoMapPort`/`GeoLbsPort`/`GeoFavoritePort`/`BinderStatusPort`（Binder 通道连接状态）；UI 禁消费 MCP 文本信封（R2） |
| 运行时/装配 | 单点装配、前台保活、Binder 生产通道、HTTP 调试通道 | `app/src/main/kotlin/com/goodhub/goodtools/{GoodToolsRuntime,McpForegroundService,McpBinderService,MainActivity}.kt` | `GoodToolsRuntime` 单点装配全部端口（HTTP 与 Binder 共用 `buildDefaultToolFace`）；Binder 直连 `:core`（`McpServer.handleJsonRpc`），零鉴权随调随起 |
| UI 层 | 三 Tab 壳 + 四域子页 + 设置/状态/能力页 + 共用组件/主题 | `app/src/main/kotlin/com/goodhub/goodtools/{AppShell,AppTheme,AppComponents,StatusScreen,CapabilitiesScreen,SettingsScreen,SettingsCards,CalculatorScreen,CalendarScreen,CalendarCards,WeatherScreen,WeatherCards,GeoScreen,GeoCards,GeoMarkerPort}.kt` | token 唯一出处 = `AppTheme.kt`（`AppPalette`/`AppType`/`AppDimens`，零魔法值）；计算器 = 区块草稿台（IME Guard / 粘贴裂变 `CalcFission`，>30 行确认 + 单次撤销）；日历 = 三档同构无限滚动（`CalIndexMath`：月/年/年份块，甩出放大 + 点按缩进）+ 密度点；地图 = 标记面板（`GeoMarkerPort` 读 store 写 dispatchUser）+ 点选标记删除手势（画布 marker 点选 → 确认弹框删除，自由标注⑥）+ 徒手画线（`GeoSketchPort` 用户侧 Actor 写 + 画布指迹采集，落库前 RDP 抽稀下沉 `core/geo`，自由标注③）+ 图层面板 P1（`MapLayersState` 收敛标记/测距/画线/照片四层整层显隐，浮钮 Layers → `MapLayersDialog` 弹窗为图层开关唯一入口；测距 tab 承载 `GeoOfflineMapCard` 离线地图管理（省→市两级分组，adcode 前 2 位匹配省归属，省级包/城市包可下载，2s 轮询进度）；地图点线即删，2026-12-25；高德三件套 11.3.300 合并 AAR（mavenLocal 离线件，arm64 so 16KB 页对齐已适配，search 并入合并包））+ 类别色相 marker（行程面板已随行程功能退役删除，2026-12-24）；视觉规范 SSOT = `project/ui-design.md` |
| 设计系统 L3 原语 | 跨页最小可复用件（只吃令牌、不持业务状态） | `app/src/main/kotlin/com/goodhub/goodtools/ui/`、`ui/primitives/AppPrimitives.kt` | `SheetHandle` / `PanelSurface` / `RoundIconButton`；三层纪律 = 令牌 `AppTheme` → 主题 `GoodToolsTheme` → 原语 → 页面，见 `coding-standards.md` §10.3 |
| Compose 稳定性基建 | 报告开关 + 稳定性声明 + 门禁脚本 | `app/build.gradle.kts`、`app/compose-stability.conf`、`scripts/agent-tools/compose-stability.sh` | `-PcomposeReports=true` 显式开启；产物 `app/build/compose-metrics/`；四道机械门禁之 G4，见 `coding-standards.md` §10.2 |
| 平台源 | 定位（FusedLocation + 罗盘）/ 系统日历 / 凭证 / KV | `app/src/main/kotlin/com/goodhub/goodtools/{AndroidLocationSensor,AndroidSystemCalendarPort,AndroidSettingsKv,KeystoreSecretStore}.kt`、`app/src/main/AndroidManifest.xml` | 定位缺权限 fail-closed 返 null 打 [LOC] 日志；compass = TYPE_ROTATION_VECTOR 惰性监听 + 方位角缓存；系统日历缺权限抛 `CalendarFeedException` 由合并层转 warnings |
| 测试 | 内核 + 壳单测（无设备可跑） | `core/src/test/kotlin/**`（544 例）、`app/src/test/kotlin/**`（30 例：SettingsPort/WeatherCityPort/CalcFission/CalIndexMath/更新域） | 门禁 `./gradlew :app:testDebugUnitTest :core:test` 全绿；计数口径 = `@Test` 注解实扫 |
| 启动性能 | Baseline Profile 生成与启动回归测试面 | `baselineprofile/`（build.gradle.kts + src/main/kotlin/.../StartupBaselineProfile.kt、StartupBenchmark.kt）、`app/src/release/generated/baselineProfiles/`、`app/build.gradle.kts`（androidx.baselineprofile 插件 + profileinstaller） | 生成 = `./gradlew :app:generateBaselineProfile`（当前走手动模拟器 connected 路径，GMD 任务未注册——AGP 9 缺口见 lessons [baseline-profile]）；AGP 9 GMD DSL = `testOptions.managedDevices.localDevices`；模拟器 benchmark = 接线冒烟 + 同环境趋势，代表性度量归真机验收位（ADR-20270101-1） |

## 2. 文档落点

| 主题 | 文档路径 | 状态 |
|------|----------|------|
| 工程规范 SSOT（架构红线 / 分层 / 工具面契约 / Day-2 四步流水线与四道机械门禁） | `docs/project/coding-standards.md` | active |
| Compose Compiler 稳定性报告（生成 / 基线 / 声明口径 / 门禁契约） | `docs/project/compose-stability.md` | active |
| 领域网关工具设计（分类嵌入模式） | `docs/project/domain_gateway.md` | active（33 action 全可用，能力矩阵 1:1 对账闭环） |
| 产品概述（能力/架构/信任模型） | `docs/product/overview.md` | active |
| 日历能力 | `docs/product/calendar.md` | active |
| 计算器能力 | `docs/product/calculator.md` | active |
| 地理能力 | `docs/product/geo.md` | active |
| 天气能力 | `docs/product/weather.md` | active |
| UI 开发规范（用户层） | `docs/project/ui-design.md` | active |
| 控制台 UI 落地设计（人前端页面规格与接缝） | `docs/project/ui-console.md` | active |
| 原生迁移计划（策略 A 执行与阶段 3 切换记录） | `docs/project/native-migration-plan.md` | active（阶段 3 已执行，Flutter 环境退役） |

> 三处同步纪律：本表 + `docs/README.md` + goodTools-docs 域表（goodTools-docs 维护协议）。

## 3. 架构债与依赖违例登记

> 活跃表只留未结项；清零时结项归档（压缩为「#N 摘要 → 落点 → 结项日期」，细节归 Git log / epic devlog）。散修须先登记再动手（goodTools-index §3）。

| # | 债 | 落点 | 状态 |
|---|----|------|------|
| （空——Flutter 时代清单随环境退役归档，见 Git log） | | | |

## 4. 工程基线数据

> standards 各条款引用的项目基线数据；变化时同轮更新。

### 4.1 红线豁免基线

无（Kotlin 侧红线 R1–R5/R7 无白名单；Flutter 时代 arch-guard 白名单随扫描器退役作废）。

### 4.2 超标清单（只减不增）

> 2027-01-01 首次如实登记（standards §8.2 软红线 800 行）：此前清单空置而实际超标，本轮架构评估补登。

| 文件 | 行数 | 超标内容 | 拆分切缝 |
|---|---|---|---|
| `app/src/main/kotlin/com/goodhub/goodtools/GeoScreen.kt` | 1585 | 地图页聚合标记/测距/画线/照片/离线地图/图层六类功能 | 按底部面板域拆分（面板为现成组件切缝） |
| `app/src/main/kotlin/com/goodhub/goodtools/CalendarScreen.kt` | 944 | 三档无限滚动 + 密度点 | 滚动档位组件独立 |
| `core/src/main/kotlin/com/goodhub/goodtools/core/tools/GeoTool.kt` | 851 | geo 26 action 单文件（2027-01-01 G5 收敛后自 858 减至 851） | W 档子操作（Marker*/Group*/Track* 共 10 个）独立成文件 |

### 4.3 环境基线（SDK 与契约）

| 项 | 值 | 依据 |
|---|---|---|
| `minSdk` | **34**（Android 14） | 插件接入 SDK（goodhub-mcp-plugin-core / goodhub-mcp-contract）基线 |
| 契约来源 | `com.zzh.goodhub.mcp:goodhub-mcp-contract`（SDK 仓 `:contract` 模块提供） | 契约唯一物理副本在独立仓 `goodhub-mcp-sdk` |
| 插件 SDK | `com.zzh.goodhub.mcp:goodhub-mcp-plugin-core:0.6.0` | 版本与 `contract_version` 绑定，见 SDK 仓 `VERSION` |
| 仓内解析通路 | `mavenLocal()` + 姊妹仓离线分发件目录（`-PmcpSdkDist=<dir>` 覆盖，默认 `../goodhub-mcp-sdk/dist/maven-repo`） | 公网坐标需 token；**SDK 升版后本机消费前须先在 SDK 仓 `publishToMavenLocal` 或跑 `scripts/dist.sh`** |
| 工具链 | Gradle 9.3.1 + AGP 9.1 + Kotlin 2.4.0 + Compose；JDK 内置 | 仓库根 gradle wrapper |

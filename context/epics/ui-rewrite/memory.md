---
dev-loop: memory
format: v1
epic: ui-rewrite
kind: temp
total-merged: 1
last-merge: 2026-11-11
---

# ui-rewrite（临时）

- [挂载] docs/project/ui-rewrite.md（UI v2 评估 SSOT：四根因/分页体检/四步方案/决策日志）

## 设计与评估
- UI v2 设计稿落盘（ui-rewrite.md §4）：旧版盘点 × 原生四根因交叉重设计——全局六不变式 + 七页逐页；设计裁决点三项（L3 裁剪/删块统一两拍/调试入口只留长按）随开工轮确认。
- 迁移标准外评收敛：Flutter→原生通用转换标准对本仓适配度低，可捞两条（SavedStateHandle→ui-rewrite.md G1；排印基线对齐→ui-console.md §6）。
- 迁移后验收评估与试点 playbook 落盘：docs/project/native-migration-review.md（实测/R1-R8/C1-C4/B0-B3/G0-G2/D1-D8）+ native-migration-playbook.md（本仓规则正文）；范围收敛为 S0-S3 WBS 14 任务。[SSOT修正] 旧 <评估含跨仓试点对比与就绪度> ➔ 新 <只评估本仓 + 阶段化 WBS>（Ref: ui-rewrite.md §5 决策日志）。

## 技术裁决
- Ref: ui-rewrite.md §5 决策日志（MAD 四裁决、B2 档位通过）。

## 代码增量（2026-11-11）
- R2 自更新通道移植：:core/core/update 三件（UpdateManifest+RemoteConfig / UpdateService 身份校验+流式下载 sha256 / RemoteConfigStore）+ :app UpdateInstaller（PackageInstaller）+ REQUEST_INSTALL_PACKAGES 权限 + BuildConfig.UPDATE_SOURCE_URL 注入链 + Runtime 装配；测试 14 例（更新域共 19 例）。
- :core 增量端口：CalendarSnapshotPort.feedlist()（类型化 FeedView 过滤伪源，补注册此前未注册的订阅/退订/刷新写链路）+ monthOverview()（warnings 聚合去重，errorCode 三态派生留 UI）+8 例测试；SettingsActors/GeoLastLocationActor 已注册核实。
- DataStore 接管 AndroidSettingsKv（MAD 裁决③）：SettingsKv 端口签名不动，runBlocking(IO) 适配 Preferences DataStore；首读一次性迁移（migrated_from_prefs 防重放，旧文件保留）；fail-visible 不静默吞；// UNCERTAIN: 真机首跑复验迁移/读写后删标。
- 同步端口 IO 调用纪律落 coding-standards §3.1：同步签名端口含 I/O 禁主线程直调，UI 经 VM/Dispatchers.IO；runBlocking 仅限适配器内部与 JVM 单测。
- 测试加固：RemoteConfigStore 5 例（roundtrip/缺失目录/损坏缓存/空字段/空配置）。

## S0 代码层（完成）
- S0-1：app/proguard-rules.pro 四条 keep（实证 SDK/高德 AAR 无 consumer rules）、开 R8、gradle.properties 放大堆。
- 修复两个 Release 真实缺陷：debug 桥按 debug/release sourceSet 拆分（release 空实现）；java.net.http 出网客户端换 HttpURLConnection。
- S0-3：FGS dataSync→specialUse（Manifest 类型+subtype+权限）+ POST_NOTIFICATIONS 运行时权限；S0-2：release-r2.sh 按签名状态解析产物、未签名拒发布；关闭 Compose 工程 InvalidFragmentVersionForActivityResult lint 误报；S0-4 勘误 ui-design.md §2/§3.2。
- 验证：./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease → BUILD SUCCESSFUL（R8+lintVital，574 例全绿）；docs-lint ✓；release-r2.sh --json 预检 OK；产物 app-release-unsigned.apk（无 keystore 未签名，符合预期，G0 未过不发布）。

## 断点
- [断点] S2-3 完成（2026-11-11，用户指令跳过 S2-1 真机门）：① Compose 稳定性报告（`app/build.gradle.kts` 的 `-PcomposeReports=true` 开关 + `app/compose-stability.conf` 声明 `:core` 不可变投影/JDK 值类型，knownUnstableArguments 24→14，McpController 有状态保持 unstable）+ G4 门禁 `scripts/agent-tools/compose-stability.sh`（基线 skippable=217 / unstable≤14 / restartable=335）；② 设计系统三层贯通（L1 `AppTheme` 令牌 / L2 `GoodToolsTheme` / L3 `ui/primitives/AppPrimitives.kt`：SheetHandle、PanelSurface、RoundIconButton；AppComponents/CalendarScreen/GeoScreen 消费），58 处裸 dp/sp 收编、全仓 K2 清零、AppComponents 撤销豁免；③ `coding-standards.md` §10 四步流水线 + 四道机械门禁（G1 正则 / G2 类型 / G3 编译单测 / G4 稳定性）+ 新文档 `compose-stability.md`。**修了 arch-guard 假绿真 Bug**：`grep|while` 子 shell 吞 VIOLATIONS 计数 → 全改进程替换，注释行豁免、K3 排除 BackHandler、`--root` 跨目录基线路径提前解析；规则正文 §10.2 明写检测循环禁走管道且金丝雀须验证退出码。四道门禁 + assembleDebug + docs-lint + pre-commit-gate 全绿。**下一步**：S3-1 结算（成本实测账 + playbook/review `draft`→`active` + lessons 归并 + `::done`），但其前置 G2 真机验收随 S2-1 跳过——需用户裁决「补等效留痕」还是「暂缓 S3-1」；S2-1 真机走查与 14 处 UNCERTAIN/DEGRADE 收敛仍待用户持机。
- S2-2 页级 VM 化完成（2026-11-11）：Settings/Calendar/Geo 三屏复用 CalculatorViewModel 样板（AbstractSavedStateViewModelFactory + SavedStateHandle + collectAsStateWithLifecycle）——SettingsViewModel（写流程 runWrite/快照/反馈横幅/toast，io 调度器可注入）；CalendarViewModel（导航态 year/month/mode/selectedDate/面板/选期器 + 密度缓存 + 当日快照，CalZoomMode 提为包级可见）；GeoViewModel（相机 lat/lng/zoom + 分段 tab + 路线起终点/模式/城市 + fitToPoints；PlaceView 补 Serializable 才能进 SavedStateHandle）。Weather/Status/Capabilities 评估无需 VM：cities 等 from-port 状态重读天然恢复，其余纯临时 UI 态。VM 单测新增 16 例（Settings 5 / Calendar 6 / Geo 5），kotlinx-coroutines-test 1.8.1 引入。全量门禁 :app:testDebugUnitTest + :core:test + arch-guard 全绿。下一步：S2-1 真机走查 + 进程恢复双路径验收（G2 判据，需用户持机）；S2-3 稳定性报告/设计系统三层；S2-2 遗留 = Weather/Geo K2 裸 dp/sp 随 v2 四步清零。
- S1 六项完成（S1-1 契约冻结/S1-2 正则护栏/S1-3 类型护栏/S1-4 黄金向量签字/S1-6 legacy 基线 tag）；S1-5 基线采集器需真机跳过待补验，G0 真机门同。G0/G1 未过前不发布 Release。

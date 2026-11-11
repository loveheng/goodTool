---
dev-loop: devlog
format: v1
epic: ui-rewrite
total-merged: 1
last-merge: 2026-11-11
---

（开发过程日志按行追加：[变更]/[验证]/[note]/[SSOT 修正]；≥5 条自动归并进 memory.md——dev-loop §2）
- [2026-11-11] 归并：20 条已提炼进 memory.md（total-merged=1）；决策条目留档 docs/project/ui-rewrite.md §5 决策日志；lessons 2 条入 context/lessons.md「ui-rewrite」节。 (Ref: memory.md)
- [2026-11-11] [变更]: S1-1 落地：契约冻结清单 docs/project/contract-freeze.md（33 action / 错误码两族 / Binder 帧 F1+B1 / 7 Port / version.properties）+ 机械对账断言 ContractFreezeTest 7 例（docs/README.md 同轮登记，纯新增不改契约）
- [2026-11-11] [验证]: :core:test 全绿（含新增 7 例）；docs-lint ✓
- [2026-11-11] [变更]: S1-2 落地：K1-K6 正则护栏——规则正文立法 coding-standards.md §3.4（脚本只镜像）；scripts/agent-tools/arch-guard.sh（K1 UI不触KV/传输 K2 禁裸dp/sp K3 禁裸Thread/GlobalScope K4 Composable不持Context K5 只读状态外露 K6 端口签名基线对账，--json 单行结论 + --self-test 金丝雀 + 行内 allow 抑制）+ pre-commit-gate 按 .kt 改动分派；playbook/review 状态同步 ✅
- [2026-11-11] [验证]: --self-test 六规则坏样本全被拦；真实仓库注入 K1-K5 探针逐条报 文件:行号 ✓ 删探针复跑 OK；pre-commit-gate --self-test PASS（净样本放行）；K6 基线再生为纯签名行（port-signatures.txt）
- [2026-11-11] [变更]: S1-3 落地：类型级护栏四条 T1-T4——规则正文立法 coding-standards.md §3.5；app/src/test/.../TypeGuardTest.kt 源码扫描型断言（T1 UI 禁 import core.mcp 传输/编解码/Provider、T2 ViewModel 禁非 private MutableStateFlow、T3 UI 禁 import Repository/Store/Actor 后缀服务存储、T4 core/ports 禁 android），随 :app:testDebugUnitTest 门禁跑；playbook/review 状态同步 ✅
- [2026-11-11] [验证]: :app:testDebugUnitTest TypeGuardTest 全绿（现行架构零违例，豁免清单为空）；真实仓库探针 T1/T2/T3 逐条精确命中探针行后删探针复跑绿；T4 探针先撞 R4 编译期锁死（:core:compileKotlin FAILED）即机械证明
- [2026-11-11] [变更]: S1-4 落地：黄金向量集 + 语义评审闸门——core/src/test/golden/（README 格式与闸门协议 / REVIEW.md 评审台账 / vectors/math_utility.json 15 条）；GoldenVectorTest harness（仅对拍 signed 向量、子集匹配 + 相对容差 1e-4、codeContains/dimensionsCount 特殊键）；试点批次 #1（math_utility 全 4 action 含边界与拒绝码）用户整批签字 2026-11-11，15 条强制对拍全绿
- [2026-11-11] [验证]: :core:test 全量绿；签字后 15 条 signed 向量逐条对拍 PASSED
- [2026-11-11] [变更]: S1-6 落地：迁移前基线 tag legacy-reference → 2d93c04（阶段 2 结算，最后一个含 lib/ Flutter 实现体的 commit，注释 tag 带 S1-6 用途说明）；可检出性验证：临时 worktree 检出 lib/pubspec.yaml/native/ 三项齐全后清理，未触当前工作区；review.md S1-6 状态同步 ✅
- [2026-11-11] [验证]: git tag -l legacy-reference 指向 2d93c04 ✓；worktree 检出三资产齐全 ✓（Flutter 构建环境已退役，编译性为历史时点状态，检出后仅作向量对拍参考不重构建）
- [2026-11-11] [变更]: S2-2 地基开工——G1 根因（全 app 零持久 remember / 裸 Handler(Looper) 跨 6 屏 / 进程恢复缺失）。添加 lifecycle-viewmodel-compose 2.8.7 + viewmodel-savedstate 2.8.7 + runtime-compose 2.8.7 依赖（MAD 裁决① ViewModel 承载层 + SavedStateHandle 进程恢复 + collectAsStateWithLifecycle 生命周期安全订阅）。
- [2026-11-11] [变更]: 地基组件 app/.../ui/UiFeedback.kt（ErrorBanner 常驻可关失败反馈 + 轻量 toast 槽）与 ui/UiPermission.kt（rememberRuntimePermission 统一权限通道：LaunchedEffect 一次性申请 + 持续本地状态 + 受限态提示），统一覆盖 G1「失败不静默」与权限杂化。
- [2026-11-11] [变更]: 计算器参考改造（S2-2 承载层样板）——CalculatorViewModel.kt：纯状态容器 + SavedStateHandle（KEY_LINES/KEY_FV/KEY_USER_EDITED）进程恢复 + viewModelScope 后台草稿 I/O（Debounce 300ms scheduleSave）→ 确认阈值 30 行裂变事务 + 撤销快照 + 幽灵块追加；纯逻辑与 UI 解耦，UDF 入口；T2 守纪（MutableStateFlow 全 private）。CalculatorScreen.kt 重写消费 VM（collectAsStateWithLifecycle 只读订阅 + UDF 调用），移除 935 行 remember 状态。
- [2026-11-11] [变更]: 协程替 Handler——6 屏（Calendar/Weather/Status/Capabilities/Geo/Settings）裸 Handler(Looper.getMainLooper()) + main.post 全部改为 rememberCoroutineScope() + scope.launch（主线程切回改协程）；Thread 后台 worker 保留，K3 护栏扩容禁 Handler( 锁定回归（coding-standards §3.4 + arch-guard.sh 自测新增 Handler 坏样本）。
- [2026-11-11] [验证]: :app:compileDebugKotlin + :app:assembleDebug + :core:test :app:testDebugUnitTest 全绿（新增 CalculatorViewModelTest 8 例：种子求值/行编辑/删块撤销/裂变阈值/插入/草稿恢复/编辑后恢复）；arch-guard K3 零 Handler/Thread 违例，--self-test 六规则全拦；KeyValue 仍走 DraftPort 端口（R2 红线未碰）。
- [2026-11-11] [note]: S2-2 地基已交付（承载层样板 + 协程替 Handler + 进程恢复机制 + 反馈/权限组件 + K3 锁 Handler）。后续 UI v2 四步（地图/日历+设置 等页级 VM 化）可复用本样板；进程恢复真机双路径（不保留活动 + 杀进程）验收属 S2-1/G2 待你持机。
- [2026-11-11] [变更]: S2-2 页级 VM 化·Settings——SettingsViewModel（快照/反馈横幅/toast/runWrite 收敛，io 调度器可注入供单测）+ SettingsScreen 改 VM 订阅；卡片写回调原签名不动（onWriteThen 传 vm.runWrite），SettingsCards 零改动。
- [2026-11-11] [变更]: S2-2 页级 VM 化·Calendar——CalendarViewModel（year/month/mode/selectedDate/面板/选期器 SavedStateHandle 持久 + densityCache 密度缓存 + 当日快照日期守卫）；Handler 加载与 Thread worker 全收敛 VM（viewModelScope+Dispatchers）；CalZoomMode 提为包级可见。
- [2026-11-11] [变更]: S2-2 页级 VM 化·Geo——GeoViewModel（相机 lat/lng/zoom + 分段 tab + 路线 routeMode/routeCity/origin/destination + fitToPoints，全 SavedStateHandle 持久）；搜索/测距/纠偏/指南针/收藏留 Compose（端口存储天然恢复）；PlaceView 补 java.io.Serializable（SavedStateHandle 只收可序列化值，纯 JVM 不触 R4）。
- [2026-11-11] [验证]: VM 单测 16 例新增（SettingsViewModelTest 5 / CalendarViewModelTest 6 / GeoViewModelTest 5，kotlinx-coroutines-test 1.8.1 注入 UnconfinedTestDispatcher）；:app:testDebugUnitTest + :core:test 全量绿；arch-guard K1-K6 通过。
- [2026-11-11] [note]: Weather/Status/Capabilities 评估无需 VM 化：cities 等端口态重读天然恢复，其余为纯临时 UI 态（展开/搜索/横幅/撤销倒计时）。S2-2 代码侧收尾；遗留 = S2-1 真机走查 + 进程恢复双路径（G2）待用户持机。
- [2026-11-11] [变更]: S2-3 开工（用户指令跳过 S2-1 真机门）——① Compose 稳定性基建：`app/build.gradle.kts` 加 `composeCompiler` 报告开关（`-PcomposeReports=true` 才生成，默认关闭）+ `stabilityConfigurationFiles` 注入 `app/compose-stability.conf`；Kotlin 2.4 复数 API 取代弃用的单文件/StrongSkipping 开关。conf 声明 `:core` 端口投影 / UserSettingsSnapshot / WeatherCity / java.time.LocalDate，knownUnstableArguments 24→14，McpController 保持 unstable（有状态控制器不掩）。新增项目池工具 `compose-stability.sh`（裸跑=生成+阈值断言，--json=快速预检，--self-test=金丝雀）。
- [2026-11-11] [变更]: S2-3 设计系统三层贯通——L1 令牌 `AppTheme.kt` 补尺寸阶梯/组件语义令牌/年视图微字号；L2 主题 `GoodToolsTheme`；L3 新建 `ui/primitives/AppPrimitives.kt`（SheetHandle / PanelSurface / RoundIconButton），AppComponents.BottomSheetPanel、CalendarScreen 当日面板、GeoScreen 四个悬浮圆按钮改为消费原语，删三处重复手搓实现。6 屏 58 处裸 dp/sp 收编进令牌，全仓 K2 清零，AppComponents.kt 撤销豁免（只减不增）。
- [2026-11-11] [变更]: S2-3 修复机械门禁假绿——arch-guard.sh 的 `grep|while` 子 shell 吞掉 VIOLATIONS 计数（K1–K5 只打印不 FAIL）；全改进程替换，注释行豁免 + K3 词边界排除 BackHandler，基线路径提前解析为绝对路径修 --root 跨目录 exit 2。金丝雀新增隔离坏样本退出码验证口径。
- [2026-11-11] [变更]: S2-3 Day-2 规范落地——coding-standards.md §10（四步流水线 / 四道机械门禁 G1 正则-G2 类型-G3 编译单测-G4 Compose 稳定性 / 设计系统三层 / 发布·日志·编译速度纪律）；新文档 compose-stability.md（生成命令/基线 217-14-335/声明口径/门禁契约）；README、index.md、workflow skill、playbook §2.2、review WBS 同轮同步。
- [2026-11-11] [验证]: 四道门禁全在线——G1 `arch-guard --self-test` 六条全拦 + `--all` 零违例；G2/G3 `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :core:test :app:assembleDebug` EXIT=0；G4 `toolbox run compose-stability` 完整重生成达标（skippable=217 / unstable=14 / restartable=335，含 L3 原语后基线上调）；`toolbox run docs-lint` ✓；`toolbox run pre-commit-gate --json` OK。隔离坏样本目录验证 arch-guard exit 1 / 好样本 exit 0。
- [2026-11-11] [note]: S2-3 代码侧收尾（用户跳过 S2-1）。S3-1 结算的前置是 G2 真机验收，跳过 S2-1 意味着 S3-1 需补等效留痕或暂缓；待用户裁决。
- [2026-11-11] [验证]: S2-3 收口复查——确认 AppComponents.kt 两处遗留 `DefaultSheetHandle` 重复实现与 CalendarScreen 本地把手已删除（L3 原语 SheetHandle/PanelSurface 唯一出处）；`arch-guard --all` 实证 K2=0（修复后子 shell bug 不再假绿）；`toolbox run arch-guard --json`/`compose-stability --json` G1/G4 双 OK，`:app:testDebugUnitTest :core:test` G2/G3 EXIT=0，两 guard `--self-test` 金丝雀全过。S2-3 代码侧彻底闭环。

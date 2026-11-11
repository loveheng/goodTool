# goodTools · 会话初始化与架构红线

Kotlin 原生 Android 常驻壳（`:app` Compose UI + `:core` 纯 JVM MCP 服务端内核），自带 R2 自更新通道。Android `applicationId = com.goodhub.goodtools`；版本源 = 仓库根 `version.properties`（唯一版本源）。Flutter 环境已于阶段 3 切换退役（`android/`、`lib/`、`pubspec.yaml` 均已删除，构建链 = gradle 唯一出处）。

## 会话初始化（新窗口开场执行一次）
- 开场含「继续/开工/初始化」或首次指令时：先跑 `toolbox run-hooks bootstrap --quiet`（非 0 仅附一行 ⚠，不阻塞；无 toolbox 跳过）→ 跑 `toolbox run panel`（无 toolbox 则读 context/CURRENT → 绑定 epic 的 memory.md 断点）→ 输出会话绑定卡（域/类型/挂载/任务全景/状态）→ 按断点开工或等指令；多任务切换 `::board`（绑定纪律与恢复规约：~/.agents/skills/dev-loop/SKILL.md §3，存在时以其为准）。
- CURRENT 缺失/none → 列 context/epics/ 候选请用户选，严禁自选开工；无 context/ → 提示走 dev-init 接入；命令速查 ~/.agents/COMMANDS.md。
- 工作流命令（构建/测试/环境）唯一出处见 `.agents/skills/goodTools-workflow/SKILL.md`；功能落点见 `docs/project/index.md`；文档规范见全局 `docs-spec` skill。

## 架构红线（Kotlin 侧口径，改 app/、core/ 后门禁 = gradle 编译 + 单测）
> 无头系统：删掉整个 Compose UI，MCP 命令面应能完整运行——`:core` 纯 JVM 可 headless 单测。红线是机械约束的 Kotlin 延续，违反即架构回归。

1. **R1 UI 禁直连 repo 写**：`:app` Compose 写路径必须组装命令交 `CommandGateway.dispatchUser`（唯一写入口）。
2. **R2 UI 禁内联 JSON 编解码**：委托 `:core` 数据/命令层；UI 只消费类型化投影（CalcView/DayFacts/WeatherView 等）。
3. **R3 UI 禁平台分支**：平台能力一律经 `:core` 端口接口注入（LocationSensorProvider/SettingsKv/SecretStore 等），UI 不碰 Context 判断分支外的平台 API。
4. **R4 core 禁依赖 Android**：`:core` 纯 JVM，禁 import android.*（I/O 适配层在 `:app`），保证 headless 单测。
5. **R5 UI 禁直连 KV/SecretStore**：数据访问一律走 `SettingsRepository`/typed Port；凭证回显走掩码。
6. **R7 tools 层禁绕过网关写门禁**：`core/tools/**` 禁绕过 `CategoryToolFace` 网关写；子操作只 `buildCommand`；`Command` 类型依赖合法。
7. **装配纪律**：工具面由 `core/ToolFaceAssembly.kt` 单点收口，HTTP 调试通道与 Binder 生产通道**共用同一份装配**——新增能力只改装配工厂，禁两通道各自装配。

> 迁移史：评估与阶段 0-2 见 `docs/project/native-migration-plan.md`（策略 A 全量 Kotlin 移植，2026-11-10 阶段 3 切换完成，Flutter 环境退役）。

## 编码前必读
- 改前先查 `docs/project/index.md`（功能落点）与 `context/` 记忆；高风险模块改前检索 `context/lessons.md`。
- 提交前：`./gradlew :app:testDebugUnitTest :core:test`（或统一走 `toolbox run build-apk`，含版本守卫 + 测试门槛 + 产物校验）；docs 改动跑 `toolbox run docs-lint`。
- 严禁在 AI 写码时静默降级（空 catch / 吞异常 / 兜底默认值）——存疑实现标 `// UNCERTAIN:`，有意降级标 `// DEGRADE:` 并打 `[DEGRADE]` 日志，首跑基线后逐条登记白名单。

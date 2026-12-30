---
status: active
updated: 2026-11-11
---

# goodTools · Compose Compiler 稳定性报告

> 指标口径与当前基线。规则正文见 [`coding-standards.md`](coding-standards.md) §10；报告产物为构建产物，不入库。

## 报告生成

```bash
toolbox run compose-stability                  # 裸跑：编译生成报告 + 阈值断言
toolbox run compose-stability --json            # 快速预检：只读已有报告，输出一行 JSON 结论
./gradlew :app:compileDebugKotlin -PcomposeReports=true --rerun-tasks   # 等价的底层命令
```

产物目录 = `app/build/compose-metrics/`：

| 文件 | 内容 |
|------|------|
| `metrics/debug/app-module.json` | 模块级聚合指标（门禁断言消费此文件） |
| `reports/app-composables.txt` | 逐 Composable 的 restartable / skippable 标注与参数稳定性 |
| `reports/app-composables.csv` | 同上，表格形式 |
| `reports/app-classes.txt` | 类级稳定性推断（stable / unstable / runtime） |

`-PcomposeReports=true` 显式开启 `metricsDestination` / `reportsDestination`，默认关闭以免拖慢日常编译。`app/compose-stability.conf` 经 `stabilityConfigurationFiles` 注入；Kotlin 2.4 起 Strong Skipping 默认开启，无需 `enableStrongSkippingMode`。

## 当前基线（Kotlin 2.4.0 + StrongSkipping + 稳定性声明）

| 指标 | 值 | 门禁阈值 |
|------|----|----------|
| `totalComposables` | 428 | — |
| `restartableComposables` | 426 | — |
| `skippableComposables` | 278 | ≥ 278（不得低于） |
| `knownUnstableArguments` | 20 | ≤ 20（不得高于） |
| `markedStableClasses` | 0 | 由 conf 声明的项目外类不计入本模块类统计 |

阈值写在 `scripts/agent-tools/compose-stability.sh` 头部；UI 增长导致指标自然上升时，按实测上调基线并把理由留进该文件注释，禁止直接放宽阈值掩盖退化。

复核（2026-12-31 用户拍板）：走查期 UI 增长按实测上调基线——skippable 217→278、unstable 14→20、restartable 335→426；unstable 增量为新增 Port/ViewModel 装配注入对象（预期 unstable，不纳入声明）。

## 稳定性声明口径

`app/compose-stability.conf` 声明的是 `:core` 与 JDK 中逻辑不可变、但编译器无法自行推断的类型：

- `:core` 端口层投影（`com.goodhub.goodtools.core.ports.*`）、`UserSettingsSnapshot`、`WeatherCity`——纯 JVM 禁依赖 Compose（R4），无法就地加 `@Immutable`；集合字段按只读消费。
- `java.time.LocalDate`——JDK 值类型不在 Compose 已知稳定类表内。

声明前 `knownUnstableArguments = 24`，其中 `LocalDate`（3 处日历条带）、`UserSettingsSnapshot`（5 处设置卡片）、`WeatherCity`（天气城市卡）为可消除项；声明后降到 14，`app-composables.txt` 中仅余 `unstable controller: McpController`。

`McpController` 是有状态服务代理，保持 unstable 为预期结果，禁止声明为 stable。其余 `unstable class` 多为持有 `Context` 的平台适配类与 ViewModel/Port（装配注入对象，非高频变化数据），不纳入声明。

## 门禁契约

`compose-stability.sh` 的 `--json` 输出遵循 toolbox 单行 JSON 契约（`{"status":"OK|FAIL","severity":...,"message":...,"remedy":...}`）。报告缺失或字段异常判 exit 2 自身故障并给出 remedy；指标越界判 exit 1。`--self-test` 内嵌坏指标样本证明能抓到退化。

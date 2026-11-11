---
name: goodTools-workflow
description: goodTools 工作流事实源：构建/测试/运行/发布命令唯一出处、环境硬约束（gradle + Android SDK）、规范数据维护触发器。构建报错、跑测试、换机器前先读，命令勿凭记忆写；工具链踩坑查 context/lessons.md，接缝速查与落点索引查 docs/project/index.md（goodTools-index skill）。
---

# goodTools · 工作流事实源

> 项目一句话：**goodTools**——Kotlin 原生 Android 常驻壳（`:app` Compose UI + `:core` 纯 JVM MCP 服务端内核）：**前台服务保活 + 内嵌 MCP 服务端**，对外暴露 MCP 工具面，并自带 R2 自更新通道。无头系统：`:core` 纯 JVM 可 headless 单测，删掉整个 Compose UI，MCP 命令面应能完整运行。

## 定位边界（三件套分工，防双源）

| 需要什么 | 查哪里 |
|---|---|
| **写码规则**：分层依赖方向 / 架构红线（Kotlin 侧 R1~R7）/ 新功能落点决策 / 质量门禁 | `docs/project/coding-standards.md`（工程规范 SSOT） |
| **改前定位**：某功能的代码落点 / 文档落点 / 架构债与违例登记 | `docs/project/index.md`（数据；登记规约 = goodTools-index skill） |
| **命令与环境**：本 skill | 构建/测试/运行/发布命令、环境硬约束（工具链踩坑规则正文查 `context/lessons.md`） |

`:app`/`:core` 的分层结构与域清单**不在本表登记**——见 `docs/project/coding-standards.md` §1（分层矩阵与红线）与 `docs/project/index.md`（域内文件与功能落点）。现行 epic 与过程态查 `context/CURRENT` / `context/epics/`，本 skill 不登记。

## 读码纪律（省 token 与正确性兼得）

文档比代码省 token，但文档**有损且可能失真**——三段式读法：

| 阶段 | 动作 | 成本量级 |
|---|---|---|
| ① 文档建图 | 先读 index.md 落点 + memory.md 决策 + devlog 变更记录，拿「为什么 / 边界 / 落点」 | 几十~几百 token |
| ② 定向读码 | LSP / semantic search 只读相关符号与区域（readSymbol / 行号范围），**禁整文件通读** | 几百 token/次 |
| ③ 关键断言实证 | 文档每个「已实现」结论动手前抽查一处代码确认；行号引用须实测（会漂移） | 一次性 |

- 「文档 + 定向读码」比「通读代码」省 token；「只读文档」省的是阅读成本、付的是正确性风险（返工远超省下的 token）。

## 规范数据维护触发器（发现即维护，不当旁观者）

**判据三问**（决定要不要写）：① 是架构分流/准入规则？② 变更频率是月/季度或重大架构变更级？③ 缺了它 CI 扫描或 Review 是否失去判定依据？——三问命中即按下表维护；日常需求流水账禁写。

**本触发器只管 `coding-standards.md`**：index.md 数据与代码枚举各有专属归属（见表内路由列），本 skill 不越界维护。

| 工作中发现的信号 | standards 维护（本 skill 触发） | 同轮路由（非本 skill 维护） |
|---|---|---|
| **新功能落点域 / 新顶层域** | §1.0 分层矩阵登记（角色 + 允许出向）；§1.3 决策表追加一行 | `docs/project/index.md` 代码落点（**goodTools-index skill**） |
| **core 命中红线（R4 import android）** | 按 §1.1/§1.2 处置：先改结构（端口注入 / I/O 下沉 `:app`）再写 import | 债表登记与清零记账（**goodTools-index skill** → index.md） |
| **新对外暴露 MCP 工具** | §3.1 工具描述引导 + §3.2 错误码口径核对 | 工具面实现代码中执行 |
| **端口 / 依赖反转新增** | §1.2 端口纪律登记范式 | index.md 落点（**goodTools-index skill**） |

**维护收尾两件**（standards 侧，同轮完成）：① 刷新 `updated` 字段；② 检查机械镜像是否需同步——规则正文在文档，代码只镜像不立法。

## 环境硬约束（实测取证）

- **gradle 在仓库根**：`./gradlew`（Gradle 9.3.1 + AGP 9.1 + Kotlin 2.4.0），构建/测试/打包全部走它；Flutter 环境已于阶段 3 退役，`~/flutter` 不再被任何脚本引用。
- **ANDROID_HOME**：默认 `~/android-sdk`；打包/安装/adb 需 Android SDK + `platform-tools`，或 `local.properties` 写 `sdk.dir`。`scripts/agent-tools` 内 `ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"`。
- **Binder SDK 离线仓**：`com.zzh.goodhub.mcp:goodhub-mcp-plugin-core`（现 0.6.0）经 mavenLocal 或姊妹仓 `../goodhub-mcp-sdk/dist/maven-repo` 解析（`build.gradle.kts` rootProject repositories）；升 SDK 版本先在 SDK 仓 `publishToMavenLocal` 或跑 `scripts/dist.sh`。
- **release 签名**：`app/build.gradle.kts` 的 `release` 段当前用 debug 密钥，正式发布前须配自有签名。
- **无头约束**：`:core` 纯 JVM 禁 import android.*（I/O 适配在 `:app`），保证 headless 单测（红线 R4）。

## 经验教训维护协议（context/lessons.md）

**数据住 `context/lessons.md`，协议住本 skill**（防双源）：本文件只定义什么时候记、按什么格式记、什么时候清零，不承载任何经验正文。

### 使用时机（三种，缺一即退化为重复排查）

| 时机 | 场景 | 动作 |
|---|---|---|
| **写前检索** | 动高风险模块前（前台服务保活 / 自更新通道 / 传感器接线…） | 先查对应模块节，提取已知反模式，在写代码第一分钟避开暗坑 |
| **排障检索** | 构建 / 测试 / 真机联调报错时 | 取报错关键字在 lessons.md 全字匹配，先读解法再动手，禁从零排查 |
| **升维销项** | 坑解决后 | 把解法挂上回归钉子进「回归」段——只写文档不挂钉，换人照踩 |

### 录入准则（三不记 + 录入门槛）

- **不记**临时网络/环境偶发抖动（连接超时、换个镜像站即好）——无复现价值。
- **不记**情绪与破案流水账——人名、时间、排查历程一律抹除，只留技术因果。
- **不记**无法落地的泛泛建议（"注意并发安全"、"多写单测"类）。
- **录入门槛**：排查耗时 >15min 的确定性故障（机理清楚、可复现、有复现价值），**同轮沉淀**，不当旁观者。

### 录入格式（四段式 · 单行落盘 · 显式标签）

新条目在 `context/lessons.md` 底部 `## 待归并（<模块>）` 区追加：

```
- [<模块>] 现象: <报错关键字/堆栈特征，确保 grep 精准命中> | 根因: <语言/运行时/平台机制本质> | 处置: <解法/命令/代码修改点> | 回归: <回归钉路径或机械规则编号> (Ref: <epic>)
```

- 归并后移入对应 `## <模块>` 节并去掉 `[<模块>]` 前缀，补上回归段。
- 正文区行禁 `- [` 开头（该前缀专属底部追加区）。

### 闭环清零纪律（Inbox → 正文）

- 新坑先落 Inbox（`## 待归并` 区），**禁直接插正文**——正文只收已审条目。
- **Epic 收官 / 版本发版前必须清零 Inbox**：归入模块节、消除完全重复项。
- **归并门禁**：缺「回归」段的条目，要么补回归钉子路径，要么写明机械规则编号或明确代码约束，否则不得进正文。
- 归并后刷新文件 frontmatter 的 `total-merged` 与 `last-merge` 字段。
- lessons.md 是**全局账**（frontmatter `epic: global`）：跨 epic 复用，只归并不清空。

## 研发闭环命令（唯一出处）

> 命令双入口：项目工具池 `toolbox run <工具>`（canonical）与裸脚本 `scripts/agent-tools/<工具>.sh` 等价；无 toolbox 环境用裸脚本。

### 1. 提交前质检流水线（PR 交付红线）

任一步失败**禁止提交**；禁止 `--no-verify` 绕过门禁：

```bash
./gradlew :app:testDebugUnitTest :core:test   # ① 单测 → 全绿（:app + :core，无设备可跑）
./gradlew :app:assembleDebug                  # ② debug 包可构建（编译门槛）
```

- `docs/` 与原生工程混改时用聚合门禁按改动范围分派：`toolbox run pre-commit-gate`（pcg，原生改动自动跑 `:app:compileDebugKotlin :core:test`）；提交信息过 Conventional Commits 校验：`toolbox run commit-msg-gate`。
- UI 层改动交付前补第四道门禁：`toolbox run compose-stability`（生成 Compose Compiler 报告 + skippable/unstable 阈值断言；`--json` 为已有报告快速预检，`--self-test` 金丝雀）。规则正文 = `docs/project/coding-standards.md` §10。
- 一步失败即修结构，**不得申请加白名单**（只减不增）。

### 2. 本地运行与真机联调（无模拟器）

```bash
adb devices                               # 查看在线真机 ID
adb install -r app/build/outputs/apk/debug/app-debug.apk   # 安装 debug 包
adb logcat -s goodtools:* AndroidLocationSensor:*          # 过滤运行时日志
toolbox run build-apk --install           # apk  # 构建 debug 包并 adb 安装（内置设备已装版本防降级守卫）
# HTTP 调试通道联调（先在设置页开启 MCP 服务）：
adb forward tcp:8765 tcp:8765             # 主机端口转发到设备（方向：桌面→设备回环）
```

### 3. 打包与发布（Release Workflow）

发布链 = **升版本 → 预检 → dry-run → 发布**（版本源 = 仓库根 `version.properties` 唯一出处；必须先 bump）：

```bash
toolbox run bump-version --patch   # bump # ① 升版本：--patch/--minor/--major/--build 或 --set x.y.z+w
                                    #     自动探测设备已装 versionCode 防降级
toolbox run release-r2 --json      # r2   # ② 环境预检（node/gradle/凭证/版本源就绪性）
toolbox run release-r2 -n          #      # ③ dry-run 预览全链步骤，不构建不上传
toolbox run release-r2 --commit    #      # ④ 正式发布：./gradlew :app:assembleRelease → sha256 → 清单 → 上传 R2
```

- 本地调试包：`toolbox run build-apk`（或裸跑 `./gradlew :app:assembleDebug`）。
- 真身 = `scripts/agent-tools/release-r2.sh`；R2 凭证配置见仓库根 `.env`（参考 `.env.example`）。

### 4. 构建异常自救（缓存重置急救包）

```bash
./gradlew clean                            # 基础构建缓存重置
toolbox run build-apk --fresh              # gradle 锁被占（Timeout waiting to lock）：先停 daemon 再构建
rm -rf .gradle .kotlin && ./gradlew --refresh-dependencies   # 深度缓存清理（依赖解析异常时）
```

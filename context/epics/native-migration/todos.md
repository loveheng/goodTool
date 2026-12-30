---
memo: todos
format: v3
epic: native-migration
---

# native-migration · 域内待办
- [ ] [2026-11-11] (测试) (层:L4) (重:重) G0 真机门：Release 包冷启 + Binder tools/list 四域 33 action + 出网四处（天气/高德/ICS/自更新）抽样；过门前 app-release-unsigned.apk 禁止发布 (src: ai)
- [ ] [2026-11-11] (环境) (层:L1) (重:中) S0｜S0-1 开 R8 + 分区 keep（AIDL/Gson/高德/序列化）+ SDK consumer rules 实证；验收 = Release 冷启无 NoSuchMethodError (src: ai)
- [ ] [2026-11-11] (风险) (层:L1) (重:中) S0｜S0-3 FGS dataSync 换 specialUse（Manifest 类型+subtype 属性+权限）+ POST_NOTIFICATIONS 运行时申请（MainActivity）已落代码；验收 = Android 15 夜间随调随起 tools/list 非空、通知可见（待 G0 真机门） (src: ai)
- [ ] [2026-11-11] (文档) (层:L3) (重:轻) S0｜S0-4 docs-lint 通过、职责三分已复核；ui-design.md §2/§3.2 已改 Kotlin 落点，§7/§8 整章仍含 Dart 路径（lib/ui/lib/mcp/ChangeNotifier 等），留待文档专项回写 (src: ai)
- [ ] [2026-11-11] (文档) (层:L2) (重:轻) S3｜S3-1 成本实测账 + review/playbook 转 active + lessons 归并 + ::done 结算 (src: ai)
- [ ] [2026-10-20] (风险) app-debug-bridge 语义树对 Compose UI 锚点稀疏（collectDebugUiTree 走 View 树，仅到 ComposeView 层级）；细粒度锚点定位需后续在关键 Composable 加 semantics { contentDescription } 映射，或截图+坐标兜底 (src: ai)
- [ ] [2026-10-20] (文档) 阶段 3 切换影响清单待执行：AGENTS.md/coding-standards.md/index.md/plan.md 的架构表述已勘误（2026-11-10），build-apk.sh 与 release-r2.sh 已切 gradle；剩余核对 docs/product/*.md 的 Flutter 实现表述是否需勘误 (src: ai)
- [ ] [2026-10-20] (风险) McpControllerTest 单例偶发 ConnectException（flaky，enable 后接 accepter 竞态）；阶段 3 前若要根治需在测试侧加就绪等待，但核心测试写保护须经用户授权才可改 (src: ai)
- [ ] [2026-10-20] (风险) 自动化测试工具若常驻 adb forward tcp:8765，会与本机 :core:test 的 McpControllerTest 抢端口（本轮实证 5 例 BindException）；跑门禁前 adb forward --remove tcp:8765、跑完恢复；另原生壳无 androidTest/uiautomator 依赖，Flutter widget 自动化栈需改 Compose semantics 或补 instrumentation 依赖 (src: ai)
- [ ] [2026-11-10] (风险) 真机视觉复验未完成：设备 USB 连续两次掉线；重连后需复验各页并重建 adb forward tcp:8765 tcp:8765（走查 #4 依赖该转发） (src: ai)
- [ ] [2026-11-10] (风险) P2-6 平台源仅经构建与合并清单门禁，FusedLocation（GMS 21.2.0）与 READ_CALENDAR 运行时授权、缺权限 fail-closed 行为须真机侧载走查验证 (src: ai)
- [ ] [2026-11-10] (风险) 日历月格用内置 CnHolidayProvider.cnHolidayBundled（离线 2026 表），MCP 工具面节假日源仍为 IcsHolidayProvider（订阅驱动）；两套 holidays 实例口径差异待后续子任务收敛为单点注入 (src: ai)
- [ ] [2026-11-10] (风险) :core 测试源码新鲜编译仍有约 29 条 unchecked cast / 冗余 !! 警告，与阶段 1 记为 0 警告的口径不符（主源码已 0 警告）；后续子任务收敛，勿把测试警告混入门禁结论 (src: ai)

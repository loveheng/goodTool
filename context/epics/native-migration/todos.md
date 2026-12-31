---
memo: todos
format: v3
epic: native-migration
---

# native-migration · 域内待办
- [ ] [2026-11-11] (风险) (层:L1) (重:中) S0｜S0-3 FGS dataSync 换 specialUse（Manifest 类型+subtype 属性+权限）+ POST_NOTIFICATIONS 运行时申请（MainActivity）已落代码；验收 = Android 15 夜间随调随起 tools/list 非空、通知可见（待 G0 真机门） (src: ai)
- [ ] [2026-10-20] (风险) McpControllerTest 单例偶发 ConnectException（flaky，enable 后接 accepter 竞态）；阶段 3 前若要根治需在测试侧加就绪等待，但核心测试写保护须经用户授权才可改 (src: ai)
- [ ] [2026-10-20] (风险) 自动化测试工具若常驻 adb forward tcp:8765，会与本机 :core:test 的 McpControllerTest 抢端口（本轮实证 5 例 BindException）；跑门禁前 adb forward --remove tcp:8765、跑完恢复；另原生壳无 androidTest/uiautomator 依赖，Flutter widget 自动化栈需改 Compose semantics 或补 instrumentation 依赖 (src: ai)
- [ ] [2026-11-10] (风险) P2-6 平台源仅经构建与合并清单门禁，FusedLocation（GMS 21.2.0）与 READ_CALENDAR 运行时授权、缺权限 fail-closed 行为须真机侧载走查验证 (src: ai)

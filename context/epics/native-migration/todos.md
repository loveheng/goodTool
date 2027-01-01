---
memo: todos
format: v3
epic: native-migration
---

# native-migration · 域内待办
- [ ] [2026-11-11] (风险) (层:L1) (重:中) S0｜S0-3 FGS dataSync specialUse + POST_NOTIFICATIONS 已落代码（12-30 实证 isForeground=true/types=0x40000000/channel=mcp_service）；并入全局 FGS 夜间观察核对条（2026-12-31 09:04 锚点、release v59 过夜）：验收 = Android 15 夜间随调随起 tools/list 非空、通知在册、pid 存活、进程死拉回四项，结果回写 geo memory（待 G0 真机门） (src: ai)
- [ ] [2026-10-20] (风险) (候) 原生壳无 androidTest/uiautomator 依赖，Flutter widget 自动化栈需改 Compose semantics 或补 instrumentation 依赖（端口占用半边已随 2027-01-01 McpControllerTest enableReady 加固吸收：enable 失败确定性报错含端口占用提示；操作纪律保留——跑门禁前 adb forward --remove tcp:8765、跑完恢复） (src: ai)
- [ ] [2026-11-10] (风险) P2-6 平台源仅经构建与合并清单门禁，FusedLocation（GMS 21.2.0）与 READ_CALENDAR 运行时授权、缺权限 fail-closed 行为须真机侧载走查验证 (src: ai)

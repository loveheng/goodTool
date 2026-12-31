---
dev-loop: devlog
format: v1
epic: misc
total-merged: 3
last-merge: 2026-12-21
---
- [2026-12-25] [基线]: 真机冷启 TTFM 画像（PLQ110，Android 15，debug 包三连）：`am start -W` TotalTime 910/909/875ms。分段（单次取证）：Zygote fork→调试桥监听（=runtime 装配尾部）174ms；装配→首帧 Displayed ~690ms（Compose 首帧为大头）。代码未接 `reportFullyDrawn`，后续优化轮建议先补该标记再动装配链。结论：启动瓶颈在 Activity/Compose 首帧而非 MCP 装配，凭感觉拆装配链无收益。
- [2026-12-25] [基线]: release 包 TTFM 复测（PLQ110，签名包 + reportFullyDrawn 已接线）：`am start -W` TotalTime 394/259ms（首装首跑 394 含 dex 优化，稳态 ~259ms）；`Fully drawn +260ms` 与 `Displayed +259ms` 几乎重合 = 首帧即内容就绪、无二次延迟波。对比 debug 包 ~890ms：差距全是 JIT/非收缩，架构无冷启动债。结论：TTFM 已达优秀档（<500ms），无需针对性优化；后续若回此题，候选只剩 Baseline Profiles（启动 profile 已有产物目录）。
- [2026-12-31] [验证]: compose-stability 门禁实测绿：skippable=278/unstable=20/restartable=426（=12-31 发布轮用户拍板基线，旧断点『unstable 16>14 待裁决』确认已被覆盖）；同轮 :app:testDebugUnitTest + :core:test BUILD SUCCESSFUL

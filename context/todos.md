---
memo: todos
format: v3
---

# 待办列表

## misc
- [ ] [2026-12-31] (测试) [once] FGS 夜间观察核对（2026-12-31 09:04 锚点，真机 release v59 MCP 服务过夜运行）：pid 存活/isForeground/通知在册/进程死拉回四项，结果回写 geo memory (src: ai, geo memory FGS 锚点)
- [ ] [2026-10-23] (风险) (层:L3) (重:轻) 和风 SDK 不接（已评估否决）：pub.dev 无官方 Flutter SDK 包（仅社区插件 flutter_qweather 0.0.11，老且原生插件，破坏无头架构/arch-guard 分层）；官方 SDK（Android/iOS/小程序）初始化同为 Key+Host，不消除「必须账号专属 Host」根因。若未来和风出官方 Flutter SDK 且支持 Host 自动解析，可再评估 (src: ai)
- [ ] [2026-11-10] (风险) 开场钩子 env-doctor 非 0：JAVA_HOME 指向 JDK21、GraalVM 无 native-image、docker 守护不可达；Kotlin/Gradle 构建前确认 JAVA_HOME，docker 仅在需要时启动 (src: ai, toolbox run-hooks bootstrap)

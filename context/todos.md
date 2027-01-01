---
memo: todos
format: v3
---

# 待办列表

## misc
- [ ] [2026-10-23] (风险) (层:L3) (重:轻) 和风 SDK 不接（已评估否决）：pub.dev 无官方 Flutter SDK 包（仅社区插件 flutter_qweather 0.0.11，老且原生插件，破坏无头架构/arch-guard 分层）；官方 SDK（Android/iOS/小程序）初始化同为 Key+Host，不消除「必须账号专属 Host」根因。若未来和风出官方 Flutter SDK 且支持 Host 自动解析，可再评估 (src: ai)
- [ ] [2026-11-10] (风险) 开场钩子 env-doctor 非 0：JAVA_HOME 指向 JDK21、GraalVM 无 native-image、docker 守护不可达；Kotlin/Gradle 构建前确认 JAVA_HOME，docker 仅在需要时启动 (src: ai, toolbox run-hooks bootstrap)
- [ ] [2027-01-01] (风险) [long] ui-console::done 转办 U15 真机侧载核对（ui-console.md §6 视觉验收 + Binder e2e）：装包走查四域子页面/权限引导/天气引导/Keystore 凭证持久化重启不丢 + 宿主 Binder 联调（GLM 系待 goodhub 注入 tool_stream 后复验）——待真机环境 (src: ai, ui-console::done 转办)
- [ ] [2027-01-01] (风险) (重:轻) 「拾光排程师」文案残留待产品定位拍板（原记 domain_gateway 域待办，收官核实未见条目——转全局收留防蒸发） (src: ai, ui-console::done 转办)
- [ ] [2027-01-01] (风险) [long] thirdconnect.md 契约文档仓内缺失（仅被引用）：待补回或在引用处登记指向，防信息丢失 (src: ai, ui-console::done 转办)

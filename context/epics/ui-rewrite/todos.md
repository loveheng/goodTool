---
memo: todos
format: v3
epic: ui-rewrite
---

# ui-rewrite · 域内待办
- [ ] [2026-11-11] (修复) (层:L4) (重:轻) DEGRADE 透出：binder 断连/前台保活受限在调试页显示状态行（v2 §4.6，依附调试页动工） (src: 用户)
- [ ] [2026-11-11] (测试) (block) (层:L3) (重:中) :app 测试加固：VM 状态机/端口适配器覆盖（现 30 例，随 v2 四步各带） (src: 用户)
- [ ] [2026-11-11] (环境) (block) (层:L1) (重:轻) release 签名配置（现 debug 密钥，正式发布前置） (src: 用户)
- [ ] [2026-11-11] (风险) (层:L2) (重:低) K2 存量裸 dp/sp 8 文件（WeatherCards/CalculatorScreen 等，arch-guard --all 可盘点）：随 UI v2 各步重写清零，改这些文件时 K2 即触发 (src: ai)

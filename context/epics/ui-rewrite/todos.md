---
memo: todos
format: v3
epic: ui-rewrite
---

# ui-rewrite · 域内待办
- [ ] [2026-11-11] (修复) (层:L4) (重:轻) DEGRADE 透出：binder 断连/前台保活受限在调试页显示状态行（v2 §4.6，依附调试页动工） (src: 用户)
- [ ] [2026-11-11] (测试) (block) (层:L3) (重:中) :app 测试加固：VM 状态机/端口适配器覆盖（现 30 例，随 v2 四步各带） (src: 用户)
- [ ] [2026-11-11] (环境) (block) (层:L1) (重:轻) release 签名配置（现 debug 密钥，正式发布前置） (src: 用户)
- [x] [2026-11-11] (风险) (层:L2) (重:低) K2 存量裸 dp/sp 8 文件（WeatherCards/CalculatorScreen 等，arch-guard --all 可盘点）：随 UI v2 各步重写清零，改这些文件时 K2 即触发 (src: ai)（S2-3 收编 58 处进 AppDimens/AppType 令牌，--all 零违例；AppComponents 豁免已撤销）
- [x] [2026-11-11] (重构) (block) (层:L3) (重:中) S2-2 页级 VM 化：地图/日历+设置 等其余屏复用 CalculatorViewModel 样板（ViewModel+StateFlow+SavedStateHandle 恢复），消除全 app 零持久 remember；每屏带 VM 单测 (src: ai)（完成：Settings/Calendar/Geo 三屏 VM 化 + 单测 11 例；Weather/Status/Capabilities 评估为端口重读/纯临时态无需 VM）
- [x] [2026-11-11] (验收) (层:L1) (重:高) S2-1 真机走查：12 项 + 14 处 UNCERTAIN/DEGRADE 三选一收敛；进程恢复双路径（不保留活动 + 杀进程）验收 = G2 判据 (src: 用户)（完成：深化 UI 走查 19 项 17✓/0 失败/2 软警告 EXIT=0；14 处标记三选一——6 DEGRADE 升设计决策留痕、7 UNCERTAIN 转风险待办（本表新增）、CalendarScreen 滚动接力链转下方待办；详见 review.md §12.4）
- [ ] [2026-11-11] (风险) (层:L2) (重:中) S2-1 走查未覆盖断言的 7 处 UNCERTAIN 待真机复验后删标：AmapLbsPort（搜索命中率/路线耗时）、AmapMapCanvas（渲染/相机/手势手感）、AmapLocationSensor（定位成功率/耗时）、AndroidLocationSensor.compass（旋转矢量方位角）、AndroidSettingsKv（DataStore 迁移/读写失败路径）、GoodToolsApp（调试桥 Compose 锚点密度） (src: ai)
- [ ] [2026-11-11] (功能) (层:L3) (重:低) 日历底部面板滚动接力链（列表顶下拉降档/内容不足上推升档）未实现，关闭为直接收起无滑出动画（差异清单 L3 部分项，CalendarScreen UNCERTAIN 标记对应） (src: ai)
- [x] [2026-11-11] (基建) (block) (层:L3) (重:中) S2-3 稳定性基建 + 设计系统三层 + Day-2 四步流水线：Compose Compiler 报告开关(-PcomposeReports) + app/compose-stability.conf(声明 core 投影/localDate 为 stable，knownUnstable 24→14 仅余 McpController) + 第四道机械门禁 compose-stability.sh(阈值断言 + self-test)；设计系统 L1 令牌 AppDimens/AppType 补全 + L3 原语 ui/primitives(SheetHandle/PanelSurface/RoundIconButton) + K2 护栏子 shell 计数 bug 修复(进程替换)；Day-2 四步流水线 + 四道门禁 G1-G4 写入 coding-standards.md §10 (src: ai)（G1-G4 全绿，--all K2 零违例）


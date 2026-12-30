---
memo: todos
format: v3
epic: calculator
---

# calculator · 域内待办

> 迁移前 Flutter 时代遗留待办（计算器子页面区块化演进，设计 SSOT = docs/project/calculator-blocks.md）。原生阶段 3 切换后该设计已被 Compose 重写吸收：T1-T8 中 T1/T2/T3/T5/T6主体/T7-token 已由 Kotlin 现状覆盖（2026-12-30 走查收口），缺口项与 P2/v2 增强项在下方续登。

## Phase 1 · BlockCanvas 区块化（历史）


## Phase 2 · 健壮性 + 体验补全（P2，历史）

- [ ] (功能) P2｜光标中段回车拆块 / 非空行头退格合块
- [ ] (功能) P2｜ans 引用高亮强化 / 注释·分节块（全宽纯文本不触发求值）
- [ ] (功能) P2｜纯文本查看/导出（补跨块选择缺失）

## v2 · 高级工作流（登记不拆，历史）

- [ ] (功能) v2｜长按拖拽排序；块级禁用 What-if；依赖关系可视化；统计汇总块（sum/total——需扩 evalLine 内核端口，落地前过方案准入，见 decisions.md 2026-10-21 ADR）

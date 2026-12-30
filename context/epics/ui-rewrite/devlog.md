---
dev-loop: devlog
format: v1
epic: ui-rewrite
total-merged: 2
last-merge: 2026-11-14
---
- [2026-12-30] [变更]: ui-rewrite 尾巴收口：①DEGRADE 透出落地——McpController.enable 的 fg_unavailable 分支补 lastError+notifyListeners，调试页状态行可见（v2 §4.6）；binder 断连无状态源改写为剩余半条（需 Binder 状态端口）；②滚动接力链经对账已实现（CalendarScreen:785 UNCERTAIN 留痕）清除；③测试加固经对账事实收敛（VM/端口测试 6 文件 36 例 > 30 例）清除
- [2026-12-30] [验证]: ：core:test 全绿（新增 fg unavailable 降级为 lastError 透出且服务 fail-open 续跑 一例；期间修复测试自身缺括号与 transport 未 disable 抢 8765 两处）

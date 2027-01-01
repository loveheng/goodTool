---
dev-loop: devlog
format: v1
epic: native-migration
total-merged: 4
last-merge: 2027-01-01
---
- [2027-01-01] [账实对账]: holidays 双实例收敛核实：CompositeHolidayProvider（ICS 优先/内置表回落）+ GoodToolsRuntime.holidaysComposite() 单点已同时注入 CalendarPort 与 buildDefaultToolFace——done.md 12-30『待后续子任务收敛』实际已落地，仅台账未回收，无需写码
- [2027-01-01] [账实对账]: docs/product Flutter 表述勘误核实：calculator/calendar/geo/overview/weather 五文件头部均已有统一『现状落点（阶段 3 切换后）』勘误横幅——正文 Dart/Flutter 表述按口径读作历史设计基线，能力契约面经 ContractFreezeTest 冻结对账，现状落点唯一事实源=index.md；无需逐处改写正文（保历史决策可追溯），done.md 12-30『剩余核对』实际已裁决落地
- [2027-01-01] [变更]: calculator P2 三条落地（用户授权按序完成）：①注释·分节行——evalLine 对 #/// 开头返 null 不求值（isCommentLine 单一口径），列表页文本弱化+色条 muted；②ans 引用高亮——usesAnsRef 判定纯函数，列表页 ans 块色条 l1Info；③回车拆块/退格合块——VM onEnter（中段拆块/行尾跳块/末块新建，imeAction 与物理键盘统一）+ onBackspaceAtStart（行头合块，物理键盘路径；软键盘行头不派发删除事件为已知不可达面留痕）；纯文本查看/导出经核实已实现（paperText+只读视图+复制整张草稿）直接流转；附带 McpControllerTest enableReady 补 BindException 短退避重试根治偶发窗口（本轮全量复现 1 次定位）；新增用例 core 2 + app 4
- [2027-01-01] [验证]: ./gradlew :core:test :app:testDebugUnitTest --rerun-tasks → BUILD SUCCESSFUL（32s）；CalculatorPortTest 16 例 / CalculatorViewModelTest 14 例全绿；全量连跑 3 轮稳定
- [2027-01-01] [变更]: A-D 批次收官结算（四子项逐项对账）：A. ui-rewrite 已物理归档（archive/ 在位，board 无残留）✓；B. 标记结算 = walkthrough 14 处标记表账面补勾（UNCERTAIN 7 处已实证删标：12-30 双平台 5 项 + CalendarScreen 滚动接力随 11-26 手势链落地 + AndroidLocationSensor 12-31 实测；DEGRADE 7 处 = D7 白名单定性）✓；C. holidays 双实例/docs 勘误两笔账实对账核实落地（done.md 就地补核实注记，实际已落地无需写码）✓；D. calculator P2 三条已落地（01-01 变更 + core 2/app 4 新测全绿）✓
- [2027-01-01] [验证]: 纯账面收尾零代码改动（walkthrough 11 行补勾/done.md 2 条核实注记/断点刷新）；账实依据 = 01-01 三笔 devlog 记录 + done.md S2-1 全清条 + D7 白名单 d7

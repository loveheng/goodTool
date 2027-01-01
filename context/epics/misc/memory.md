---
dev-loop: memory
format: v1
epic: misc
total-merged: 3
last-merge: 2027-01-01
---

# misc

- [契约] 领域网关（分类嵌入模式）按 S2 结构性引入放行；机械约束 = coding-standards §3.3 G1–G5：① 能力矩阵与 product 文档原子动作 1:1（action 名沿用文档原子名、禁改名禁自造）；② 6 项通用能力已删除；③ 写门禁由 `CategoryTool.call` 入口 `admits` 拦截 + 统一 `dispatch`，子操作只 `buildCommand`、禁自行鉴权/派发；④ `isError = !success` 唯一派生。设计正文 = `docs/project/domain_gateway.md`；裁定档案 = `context/decisions.md` misc（2026-10-20）。旧 Dart 落点表述（lib/、mcp_server.dart）随原生迁移退役，现状落点 = core CategoryToolFace。
- [UI 终态] 安静纸面设计语言（2026-11-14 用户拍板「全面采用新设计，不再使用以前的设计」）：SSOT = `docs/project/ui-paper-spec.md`（三原则：无框/字号分层/交互契约继承；§3 计算器、§5 地图条款——扩展必须回写 spec 防漂移）。AppType 主角轨 = workInput 22sp / resultHero 28sp；账本页无任何线（逐行 AppDivider 退役、合计封底删除——块间无关系合计无语义）；地图=全屏画布为底、一切 UI 悬浮。
- [计算器] 终态：列表页=纯账本（行公式只读 Text 穿透点击——只读 TextField 会拦截壳行点击，真机实证；点行/ghost 进全屏 CalcBlockEditor 工作页）；删除=满滑即删（越 0.75 行宽触发 + 双 haptic + spring 回弹）+ UndoNoticeBar 5s 撤销（onDelete 延迟 200ms 退场动画后 tap 才命中）；折叠壳 CollapsibleBlockShell（AppPrimitives）+ 跨页规约 BackCollapseExpandedBlocks——凡用折叠壳必须接线 BACK 收展开态（天气页已接；计算器列表无展开态未接）；行高 space56 起步（Material 48dp 触控达标）。
- [地图] 面板=PanelScaffold 四档原语（隐藏/超折叠 56dp 细栏/展开/全屏；ADR-20261115-1；nestedScroll 桥接必须档位分数域、禁像素混算；把手退役留 28dp 透明热区）。默认态=进场细栏、点图隐藏 100% 纯地图、非选点双向切换。功能收敛终态=搜索/收藏/测距三项（天气反查/纠偏/路线 UI 退役，core geoLbsPort 端口与 MCP 工具面原样保留——无头红线）。搜索=门面真 OutlinedTextField（500ms 防抖自动搜索、IME 键加速；周边 10km POI 优先+距离升序；GCJ-02）；AMap Search 首用前必须 ensureSearchPrivacy 幂等合规（未合规全接口拒绝）。收藏=快照模型（选点是对象、收藏是动作；草稿成立不被后续点选覆盖）。人类面零坐标（天气反查/纠偏 UI 均已退役）。
- [验证坑] BACK 三层模型=IME 收键盘→BackHandler→页面（键盘开着时 BACK 到不了应用层）；装机后必须验证落地（「41 tasks」≠ install 成功，adb 掉线可静默未装）；条件表达式里的 composable lambda 会被解析成语句块（Unit?）须先绑显式类型 val；edit_file 锚定函数签名须连 @Composable 注解行一起取。
- [日历] 滑动卡顿修复终态（gfxinfo janky 80.8%→13.4%）：月网格计算移出组合期热路径——CalendarViewModel._gridCache + loadGrids 后台预热（月档±12/年档±30）；MonthBand/YearBand 禁 remember(y,m){port.monthGrid} 直读端口，改读缓存。
- [计算器] 死焦点机制禁复辟：只注册未 attach 的 FocusRequester + 屏级代 requestFocus 必抛 IllegalStateException（真机五连崩实证）；焦点语义归工作页（CalcBlockEditor 进入即自聚焦），屏级仅消费落点不代请求。
- [启动性能] TTFM 画像终态（12-25）：debug ~910ms / release 稳态 ~259ms（Fully drawn ≈ Displayed，无二次延迟波），瓶颈在 Compose 首帧非 MCP 装配；Baseline Profiles 已接入（ADR-20270101-1，Ref: misc/decisions.md）——产物 16589 规则行入库随 release 打包（R8 重写）；AGP 9.1 × 插件 1.5.0 四坑见 lessons [baseline-profile] 节；模拟器 benchmark = 接线冒烟 + 同环境趋势（噪声 ~500ms 不具代表性），真机验收位 = PLQ110 复测对比 259ms 基线。
## 断点
- [断点] 下一步：Baseline Profiles 真机验收位——PLQ110 到场后 am start -W 复测 TTFM 对比 259ms 基线（或真机跑 StartupBenchmark）；其余等待新子任务

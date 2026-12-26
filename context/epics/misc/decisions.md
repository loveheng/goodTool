# decisions · misc epic 决策台账

## ADR-20261115-1 展示层抽公共壳组件（PanelScaffold）

- **背景**：地图页四档面板（隐藏/超折叠/展开/全屏）经 14 组改动打磨成型（spring/退场/双 haptic/Back 分级/清焦点/召唤），但接入胶水（三态状态、BackHandler、clearFocus、召唤聚焦）散在 GeoScreen；日历日程面板另有一套自制三档机制（dragBasePx + 吸附 + dismissAnimated）。
- **判定**：**S2 能力补丁 → 结构性引入（方案 A）**。
- **否决信号核对**（逐条）：#2 命中——日历面板已把「档位吸附/拖拽/收起/Back」重写了一遍（第 2 份同类能力）；#3 命中——面板机制双路并存（BottomSheetPanel 四档 vs 日历自制三档）。其余四条不适用。
- **评估三问**：
  1. 正确落点：AppPrimitives（L3 原语层）——在 BottomSheetPanel 之上提取「四档面板接入层」（壳持全部行为，接入方只注入内容与档位语义），而非再造新组件；
  2. 影响面：GeoScreen（迁入统一壳）、CalendarScreen 日程面板（收敛条件触发的第二个使用方）、BottomSheetPanel（签名演进）、天气页（不动）；
  3. 成本对比——以后再改两次：A（统一壳）= 改一处，新页面接线十几行；B（维持三套）= 每个面板页重写一遍档位/手势/Back（日历已付过一次），改档位行为须改 2-3 处。
- **形态**：`PanelScaffold` 壳 = 四档状态机 + 拖拽/把手/Back 分级 + 召唤/清焦点 + spring 动效；注入 = collapsedBar 内容、expandedContent、档位回调（onLevelChange）。日历面板**暂不迁**（语义不同：内容滚动联动/日期轴），留收敛条件。
- **收敛条件**：第 2 个页面需要四档面板、或日历面板需要 spring/双 haptic/退场动效时，必须迁入 PanelScaffold；三套面板机制并存期间禁止再新增第四套。
- **状态（2026-11-15）**：✅ 已实施——`PanelScaffold` 落 AppPrimitives，地图页迁入完成（行为零变化，四档全链路真机回归通过：进场细栏/点字段展开/BACK 分级降档/点图隐藏召唤/全屏档内容组合）。

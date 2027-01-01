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

## ADR-20270101-1 启动优化收官候选落地：Baseline Profiles 标准链路接入

- **背景**：启动 TTFM 体检收官（release 稳态 ~259ms，12-25 画像），唯一剩余候选 = Baseline Profiles；分发走 R2 自更新 sideload，无 Play Cloud Profiles 兜底，每次自更新安装后首跑 = 冷 dexopt，profile 对首跑收益最大。
- **判定**：结构性引入（标准路径放行）——六条否决信号零命中；评估三问：① 正确落点 = androidx 官方标准工具链（baselineprofile 插件 + com.android.test 模块）；② 影响面 = settings/app gradle 配置 + 新测试模块，零运行时业务代码、零 R1-R7 接触面；③ 成本对比 A（标准链路，一次接入后生成/回归命令化）vs B（手写规则，无测试面、UI 改版人工重写）——A 占优。
- **方案**：`:baselineprofile` 测试模块 + androidx 三件套（baselineprofile 1.5.0 / profileinstaller 1.4.1 / benchmark-macro-junit4 1.5.0）+ StartupBaselineProfile（startup 型，吃 DEX 布局优化）+ StartupBenchmark 测试面（None vs Partial 对比 + Require 机械断言）+ 产物入库随 release 打包。
- **降级预案**：插件 AGP 9.1 实证不兼容 → 手写 baseline-prof.txt 标 PATCH（实际触发的是部分降级：GMD 任务未注册 → 生成走手动模拟器 connected 路径，C2 预案）。
- **收敛条件**：插件对 AGP 9 内置测试平台的 GMD 任务注册修复后，GMD 路径应迁回（生成命令化、可 CI）；若 StartupBenchmark 在真机复测中判读为高噪声，回归面改以 am start -W 三连采样为准。
- **状态（2027-01-01）**：✅ 已实施——全链绿（生成/打包/APK 断言/测试面 4/4/单测门禁），真机验收位待 PLQ110。

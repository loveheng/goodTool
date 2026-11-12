---
status: active
updated: 2026-11-12
---

# goodTools · 页面 UI 规格说明书（原生重写回归基线）

> 本文是**各页面 UI 的组件级规格说明书**，基线 = **main 分支 Flutter 期原先页面**（`lib/ui/**`），用途：原生（Kotlin Compose）重写后的**对账基准**——原生侧改动任何一处交互/组件/动效，先对本文核对原先行为，防止「改 A 坏 B」。
>
> 分工：视觉/交互总则 SSOT = [`ui-design.md`](ui-design.md)；页面级功能与接缝设计 = [`ui-console.md`](ui-console.md)；本文管**每个组件长什么样、初始化在哪、能做什么、动效参数是多少**，只陈述原先代码事实（行号 = main 分支源文件），不做实现建议。
>
> 通用行为约定（各章不再重复）：写路径一律经 Port 组装 `user_*` 命令交 `CommandGateway.dispatchUser`（R1）；UI 只消费 `ui_ports` 类型化对象，禁文本信封（R2）；触控热区 ≥44dp；错误呈现统一 `ErrorLine(code：message+suggestion)`。

## 1. 共用层

### 1.1 app_components.dart（共享组件库）

| 组件 | 规格 |
|---|---|
| `SectionCard`（:12-50） | 1dp hairline 细边框卡；title + trailing + child 三段 |
| `TelemetryText`（:56-86） | 等宽字体 + codeBg 微底圆角容器；数值/遥测内容必走 |
| `EmptyState`（:89-122） | 居中提示，限宽与页面同轴 |
| `ErrorLine`（:127-155） | `code：message` danger 色 + suggestion muted 双行 |
| `GuidanceCard`（:158-205） | l2Warn 12% 底 + 边框 + `FilledButton(onAction)`；引导卡通用形状 |

### 1.2 home_shell.dart（三 Tab 外壳）

- `ShellNav`（InheritedWidget，:11-33）：向下暴露 `onOpenSettings` / `openDrawer`，`maybeOf` 可空取用（子页面可独立于外壳使用）。
- `HomeShell`（:44-58）：接收三页**同一份实例**（与仪表盘内嵌共享，防状态双源）；body = `SafeArea → Center → ConstrainedBox(contentMaxWidth)`。
- 交互：抽屉三 destination（首页/能力/设置）；不用底部 NavigationBar——底部横条压住纵向滑动热区（:41-43 注释）；域页「去设置」引导经 `ShellNav.onOpenSettings` 直切设置 Tab。
- 动画：无显式动画；MaterialPageRoute / NavigationDrawer 框架默认。

## 2. 仪表盘 Dashboard（dashboard_page.dart）

**组件**：仅 `DashboardPage` + `_pinned/_loading` 两状态（:14-55）。initState `_load()` 读 `port.read()` 取 `homePinnedDomain`。

**本体**：零自身交互控件——直接渲染 `pages[resolvePinnedDomain(_pinned)]`（首页 = 钉住域二级页整页内嵌，无快捷卡中间层；calendar/geo 自带 Scaffold，calculator/weather 裸件挂外壳 Scaffold）。`_pinned` 非法/为空回落默认日历域。

**状态**：loading = 居中「加载中…」；无 empty/error/权限分支（解析回落兜底）。

**动画**：无。

## 3. 能力 hub（capabilities_page.dart）

**组件**：

- 静态元数据 `kDomainEntries`（四域：标题/摘要/依赖说明/图标；:16-63）；`resolvePinnedDomain`（:75-82）非法值回落日历。
- `CapabilitiesPage`（:109-124）：注入 `pages`（域→已装配子页面实例）+ `SettingsPort`；initState `_load()` 读钉选快照（:137-141）；`_pinning` 防重入。
- `DomainCard`（:213-286）：hub 与首页快捷共用——`Material(transparency) → InkWell`（Material 祖先必须，release 剥 assert 后点击失效）；trailing = 图钉 IconButton（实心+l1Ok / 轮廓+muted）+ chevron；padding 补足 ≥44dp 热区；pinned 时摘要右侧「首页快捷」绿字（双通道：形状+文字）。

**交互**：

- 点卡 → `openDomainPage`（:90-101）`MaterialPageRoute` push，外层包裸 Scaffold（AppBar:null + SafeArea，作 SnackBar 祖先），子页面**不叠标题栏**。
- 点图钉 → `_pin(domain)`（:143-161）→ `port.setHomePinnedDomain` → `UserSetHomePinnedDomainCommand`；结果 SnackBar（成功/失败），成功后 `_pinned` 直接赋值（依赖 `_pinning=false` 的 setState 重绘）。
- ☰ → 抽屉。

**动画**：无显式动画（InkWell 水纹、PageRoute 为框架默认）。

**状态**：无 loading/empty 态（四卡静态常量）；不做就绪探测（探测归设置页矩阵与各子页面自身，防双源）。

## 4. 计算器页（calculator_page.dart + block_canvas.dart）

### 4.1 组件与初始化

| 组件 | 位置与职责 |
|---|---|
| `CalculatorPage` | 属性仅 `DraftPort?`（null = 纯内存会话，headless 用）；被 hub 以 `Scaffold(body:)` 直包 |
| `_LineRecord`（:29-43） | 每区块一个 TextEditingController + `view(CalcView?)` + `invalid` + `pending`；页面级 `List` 单源记账 |
| initState（:76-85） | 内置示例草稿 4 行拆块 → `_recalculate()` → `_restoreDraft()`（异步，`_userEdited` 防竞态：未保存过保持示例，保存过空串恢复单空行） |
| Timer ×2 | 求值防抖 150ms / 草稿保存防抖 600ms |
| build（:632-719） | `SafeArea > Column`：标题行（全纸复制/清空/Reader 切换 3 钮）→ 提示文案 → `Expanded`（Reader 态 = `SelectableText(_paperText())` 滚动；常态 = `BlockCanvas`）→ 汇总条 |
| `_buildOutput`（:466-520） | ok = 等宽 `tabularFigures`（sunk 加 `= ` 前缀，单行省略）；pending = 淡灰「输入中…」；失败 = 错误码 danger + message muted |
| `_buildGutter`（:526-546） | 两位行号 `'NN'`，错误行 danger，点击跳焦该块 |
| `_buildSummaryBar`（:577-630） | 三个可点读数：有效行 / 最终 ans / 全表合计（含换算），点击复制 |
| `BlockCanvas`（block_canvas.dart） | 受控区块列表 + ghost 行底座，无领域状态；焦点节点池按 index 绑定，`didUpdateWidget` 删块后焦点落上一块 |
| `BracketPairFormatter` | 括号配对输入格式化（纯函数可单测，:18-74） |

### 4.2 交互行为

- **输入**：`onInputChanged` → 双防抖（重算 150ms / `port.save` 600ms，保存失败仅 `[DEGRADE]` 日志不打断）。
- **求值**：`_recalculate`（:375-437）同步遍历 `CalculatorPort.evalLine(text, ans:)`；`ans` DAG 指向上一**成功**块 numeric；上游失败 → 下游 `ANS_UNAVAILABLE` 改写为 `UPSTREAM_ERROR (Line N)` 并继承 pending；只写结果字段、**不回写聚焦块文本**（光标保护）；非法字符软校验 → `INVALID_CHARS` 不吞键。
- **ghost 行**：键入非空 → 追加新块；行尾回车跳下一块；空块退格**两段式**（首拍提示「再按一次删除」，第二拍删，:327-356）。
- **删除**：非 ghost 块侧滑 endToStart 直接删。
- **粘贴裂变**：剪贴板多行 → 首行留目标块、其余插后，焦点落最后新块；>30 行先 AlertDialog 确认；成功 SnackBar 带**撤销**（整事务快照回滚，:200-204）。
- **结果槽单击**（:289-314）：复制无损 numeric；`UPSTREAM_ERROR (Line N)` → `focusBlock(N-1)` 直达根因行。
- **结果槽长按**（:317-358）：bottomSheet 两项——复制格式化串 / 在下一行插入该值。
- **纸面**：全纸复制（`[公式] = [结果]` 拼接）；清空二次确认（旧控制器延后一帧 dispose 防 use-after-dispose）；IME Guard：组合期不 emit。
- **括号配对**：折叠光标 `(` → 补 `)` 光标居中；右邻 `)` 再输 `)` → 跳过；退格 `(` 右邻 `)` → 配对连删；仅半角。
- **BlockCanvas 手势**：空白点击聚焦 ghost；`Scrollable.ensureVisible(200ms, easeOut)` 平滑滚入聚焦块。

### 4.3 动画

页面本体**无显式动画**；动效仅 BlockCanvas 的 `AnimatedContainer` ×2（聚焦底色 + 左缘强调条，`durationSlow + curveEaseOut`）与 `ensureVisible` 滚入（200ms easeOut）。

### 4.4 状态分支

无 loading（同步求值）；空行不渲染输出槽；`UNEXPECTED_TOKEN`/`UNDEFINED_VARIABLE` 视为击键中间态 → 淡灰「输入中…」而非红色；错误圈定在出错块内 + Gutter 行号标红；非法字符 = 结果位错误 + 输入框红下划线；无缺 Key 分支（纯内核恒可用）。

## 5. 日历页（calendar_page.dart + calendar_grid.dart）

原先页面中行为最重的一页（2073 行 + 网格组件 780 行）。

### 5.1 组件与初始化

| 组件 | 位置与职责 |
|---|---|
| `CalendarPage` | 持 `CalendarPort`；State 混入 `SingleTickerProviderStateMixin, WidgetsBindingObserver` |
| `_GlidePhysics`（:52-106） | 滑行 ScrollPhysics：惯性目标 = 位置 + 末速 × 0.3（任意落点），临界阻尼弹簧（stiffness 220, ratio 1），公差 0.5px/50px·s⁻¹；被三条带 ListView 共用 |
| 三条带 | 月视图 / 年视图 / 年份块三级缩放（`_mode`），各有 ScrollController + 页实例缓存（月 64 / 年·块 16，超限定向摘除） |
| `_EventPanel`（:1533-2013） | 底部当日事件面板：把手 + 拖拽 + 滚动接力 + 全屏；包 `AnimatedSize` 内 |
| `_RangeNav`（:2017-2073） | AppBar 标题：年月文案 + AnimatedSwitcher 换字 + 点按切缩放级 |
| `calendar_grid.dart` | `WeekdayHeader`（周一起始 7 列表头）、`MonthGrid`+`_DayCell`（日号圆 / 1 号月标注 / 农历·节假日角标 / ≤3 密度点）、`YearGrid`+`_MiniMonth`、`YearNumberGrid`；组件层不 import ui_ports |
| 初始化（initState :282-306） | `_mode/选中日期` 置今天；三条带 controller **懒创建**（首次量得页高时带 initialScrollOffset，非 initState）；`_zoomAnim` 字段初始化器创建、initState 置 1.0；注册 WidgetsBindingObserver |
| 数据源 | 全经 Port：`rangeOverview` / `snapshot` / `monthFacts`（同步）/ `requestPermission`；resumed 回前台且有权限提示时 `_loadOverview(force:true)` + 清年密度缓存 |

### 5.2 交互行为

- **点日格**：更新选中态（选中态即页缓存键，变化时清月页缓存）→ `_loadEvents(date)` 调 `port.snapshot`（竞态守卫 `date != _eventsDate` 丢弃晚到响应）→ 面板出现。
- **滚动翻月**：`_GlidePhysics` 惯性 + `NotificationListener`（:496-509）——跨半页实时更新标题 ValueNotifier（只重建 AppBar）；ScrollEnd 落定 → `HapticFeedback.selectionClick()` + `_loadOverview()`（落定月 ±2 槽位预载，增量旁路 + 竞态守卫）。
- **三级缩放切换（月⇄年⇄块）双通道**：① 手势——双指捏合间距变化 ≥25% 逐级切换（原始指针 Listener，`_pinchFired` 防重）；月内动量甩出投影 ≥2.5 页自动升级视图（`_GlidePhysics` 判定，:270）。② 可见控件——点标题逐级切换 / 「今天」按钮（切回月视图 + 滑行归位）/ 跳转日期按钮（`showDatePicker`）。进新视图同步锚点并预载该级密度。
- **面板**：点把手 = 直接关闭；把手拖拽跟手改高度，松手下甩 >300px/s 或拉过 peek−80px → 关闭（弹簧滑出 320px），否则吸附最近档；**滚动接力**（:1694-1718）——列表顶部下拉降档、内容滚不动上推升档，ScrollEnd 走同一吸附/关闭判定。
- **全屏**：FAB（仅月视图 + 面板开时显示）→ `_toggleFullscreen` 半屏⇄全屏吸附；面板回报状态驱动 FAB 图标。
- **键盘**：↓/PageDown 下一页（各视图各自 `_glideTo` 系），Esc 关面板；↑/PageUp 不绑定。
- **权限引导**：GuidanceCard「去授权」→ `port.requestPermission`，按结果更新提示；授予则 force 重读 + 清缓存。

### 5.3 动画

| 动画 | 规格 |
|---|---|
| `_zoomAnim` 模式切换 | AnimationController 200ms；scale 0.97→1.0（easeOutCubic）+ fade 0→1（easeOut），作用于整条带；`disableAnimationsOf` 命中直接置完成态 |
| 惯性滑行 | 临界阻尼弹簧（上述 `_GlidePhysics`），手势与程序化 `_glideTo` 共用；reduced motion 一律 `jumpTo` |
| 面板吸附加减 | `AnimationController.unbounded` + `SpringSimulation`（**必须 unbounded**，否则值被钳 1 塌缩），松手末速喂入仿真保速度连续；关闭目标 = peek−320px |
| 标题换字 | `AnimatedSwitcher` 200ms，新标题从 `Offset(0, 0.4×direction)` 滑入+淡入；reduced motion 时长归零 |
| 面板出现/收起 | `AnimatedSize` 220ms easeOutCubic 底对齐 |
| 面板 chevron | `AnimatedRotation` 200ms，全屏 turns 0.5 翻转 |

日格/密度点无显式动画。

### 5.4 状态分支

- 月总览 loading：「读取中…」；失败 DEGRADE 解除 loading 留空态不编造数据；首次无数据 → `EmptyState('读取当月日程密度')`。
- `errorCode` → `ErrorLine`；warnings 恒占位 `Visibility(maintainSize:true)`（防翻月高度抖动）。
- **未授权**：顶部 GuidanceCard + 「去授权」+ 提示行；**农历/节假日走 `monthFacts` 纯本地，未授权仍渲染**（不空页）。
- 面板：loading「读取中…」；空/失败统一「无日程」+「重新读取」重试按钮（空态与失败不可辨，靠重试兜底）。
- 极端挤压：maxHeight < 120 时告警行/表头让位消失；日格 `FittedBox(scaleDown)` 防 overflow。

## 6. 地图页（geo_page.dart）

### 6.1 组件与初始化

层级（build :494-513，Stack 自下而上）：全屏地图画布 → 顶部胶囊 → 右侧浮动按钮列 → 指北针 → 比例尺 → 底部上滑面板。

| 组件 | 位置与职责 |
|---|---|
| `GeoPage` | 注入 6 依赖：`lbsPort / locationSensor / lastLocation / favorites / gateway / weatherPort` |
| `FlutterMap` 画布（:523-577） | 图层序：TileLayer（高德公开 XYZ 瓦片，零 Key）→ 暗色遮罩 `ColoredBox(0x59000000)`（仅暗色模式）→ 精度圈 CircleLayer → MarkerLayer → PolylineLayer；`initialCenter` 北京占位 zoom 12 |
| `MapController`（:65） | 面板数据 → 相机映射（fit bounds / move / rotate）；**首帧前不调用**，post-frame 后才用 |
| 顶部胶囊（:616-681） | 毛玻璃 `BackdropFilter(blur 8)`；显示定位中/失败/选点模式文案 |
| 浮动按钮列（:689-742） | 我的位置（primary）/放大/缩小，40×40 圆钮毛玻璃 |
| 指北针（:746-786） | `|rotation| < 0.5` 隐藏；`Transform.rotate(-rotation)` 红北向箭头；点击复位北向 |
| 比例尺（:789-834） | 左下 `IgnorePointer`；墨卡托公式换算取整到 1/2/5×10ⁿ |
| 底部面板（:887-943） | `DraggableScrollableSheet`（snap:true；min 竖 0.22/横 0.35，max 竖 0.95/横 0.75）；把手 + 搜索框常驻 + 分段条（搜索[仅搜索中]/路线/收藏/测距/天气/纠偏） |
| Marker 集（:1289-1409） | 收藏星钉、起（绿）/终（红）点、测距点、天气橙温度计、蓝点 `_MyLocationDot`（白边实心+呼吸光圈）、路线前 12 步转向小标；统一白底圆彩边 30×30 触摸区 46 |
| Polyline 集（:1411-1442） | 路线折线（宽 5 白描边 2.5）、测距连线（宽 3.5） |
| initState（:152-172） | `_locating=true` → `_reloadFavorites()` → postFrame：先 `lastLocation.read()` 恢复相机（zoom 16，不置蓝点）再 `_locateMe()`；dispose 释放 10 个 TextField 控制器 + 2 controller |

### 6.2 交互行为

- **地图手势**（:534-543）：drag/fling/pinchMove/pinchZoom/doubleTapZoom/rotate 全开，滚轮关。`onTap` 按 `_pickMode` 分派：origin/destination → 落选点 Marker + fit 后退出选点态；measure → 第 1/2 点入列、第 2 点算距离 + fit、满 2 后静默忽略；weather → 反查城市；none → 无操作。`onPositionChanged` 回写 rotation/zoom/center 驱动指北针与比例尺。
- **搜索**（:349-364）：`lbsPort.searchPlaces` → 结果写 `_searchView` + 切 search 分段 + 面板抬 0.6；每条「设起点/设终点」。
- **路线**（:408-451）：起点缺省用当前位置兜底（WGS-84→GCJ-02 归一）；终点缺失面板内报错；四模态（驾车/步行/骑行/公交，公交城市仅 transit 显示）；成功拼步骤 polyline + fit bounds（padding 下 320 给面板让位）。
- **收藏**：读 `favorites.list()`（写后重拉，删除后按 favId 失配清空起/终点引用）；添加/删除 = `gateway.dispatchUser(UserGeoFavoriteAdd/DeleteCommand)`（用户侧命令族，AI 不可触达）；已有夹 ActionChip 快捷填夹名。
- **测距**：分段 chip 进选点态（清旧点）→ 地图打点；清除按钮清空。
- **天气选点**：chip → 地图点 → `weatherPort.lookupCityByCoords` → 候选「添加」→ `UserWeatherCityAddCommand`。
- **纠偏**：两输入框 + 换算 → `_port.convertPoint` 三系同屏（零依赖零 Key）。
- **浮动按钮**：我的位置 → `_locateMe`（失败 fail-closed 给重试指引；成功置蓝点 + fit zoom 16 + `lastLocation.save`）；缩放 clamp 3.0–18.0；指北针 → `rotate(0)`。
- **面板手势**：搜索框区 Listener 位移 ±60px 阈值 → 面板开合；选点激活自动收面板；选点态胶囊点击退出。

### 6.3 动画

- 主体动画仅 `DraggableScrollableController.animateTo`：选点收面板 220ms easeOut；搜索/天气后抬面板 240ms easeOut；搜索框滑动手势 240ms easeOut。
- `_MyLocationDot`（:1862-1915）：唯一显式循环动画——AnimationController 1600ms `repeat(reverse:true)` + easeOut，呼吸光圈 `Opacity(0.35×(1−v))` + `Transform.scale(0.6+0.8v)`，挂载即播。
- 指北针旋转为静态角度映射非动画；瓦片 fling 惯性为 flutter_map 内置。

### 6.4 状态分支

- 搜索/路线/天气反查 loading = `LinearProgressIndicator`；天气添加中 = ListTile 内 16×16 spinner 且禁点；定位中 = 胶囊「定位中…」+「当前位置」chip spinner 禁点。
- 错误统一 `ErrorLine`（明确不用 SnackBar，路线表单错误 :76 注释）；多源部分失败 warnings 行；搜索 >10 条截断提示；路线步骤 >12 截断提示。
- 天气反查空候选 → 「海域或无人区」换点指引；收藏空 → 「暂无收藏」指引；`_favBusy` 禁用按钮。
- **无缺 Key 分支**（瓦片零 Key、纠偏零依赖）；定位失败 fail-closed 给重试指引；暗色遮罩待真机验证（注释留档）；瓦片源失效降级静态图**未实现**（仅注释留待）。

## 6b. 计算器区块画布底座（block_canvas.dart，独立组件规格）

计算器页承载块交互的底座（833 行），与地图页无关（geo_page 未 import）。

- **结构**：`BlockCanvas` 受控一维区块列表 + 末尾 ghost 块；全部数据由上层注入（`controllerAt(i)` / `outputBuilder` / 删块 / 裂变回调），底座无领域状态。三态枚举 `BlockStatus {idle, busy, done}` 存在但底座不消费，语义渲染归上层 outputBuilder。
- **块行 `_BlockRow`**：非 ghost 包 `Dismissible(endToStart)` 红底删除；块体 `AnimatedContainer`（聚焦高亮 surfaceRaised）+ 左缘 2dp 强调条；`Focus(_onKeyEvent)` 包 TextField（maxLines:null 自适应折行，IME Guard：组合期不 emit）。
- **焦点链**：节点池按 index 绑定（ghost = blockCount）；空白点击聚焦 ghost；行尾回车跳下一块；删块后焦点落上一块；`ensureVisible(200ms, easeOut)` 滚入。
- **两段式删块**：空块退格首拍出「再按一次删除」提示（Gutter 槽覆盖红色删除图标），第二拍才删。
- **粘贴裂变**：上下文菜单粘贴项替换为裂变版 + 监听层兜底；>30 行走确认回调。
- **沉降机制**：`TextPainter` 测量，95%/75% 迟滞沉降（sunk 由上层渲染 `= ` 前缀）。
- **结果槽**：独立 GestureDetector（opaque 阻断穿透，防误聚焦），单/长按回调上抛。
- 动画：AnimatedContainer ×2 + ensureVisible（见 §4.3）；无其他。

## 7. 天气页（weather_page.dart）

### 7.1 组件与初始化

- `WeatherPage`（:24-38）：注入 `WeatherPort port` + `WeatherCityRepository cities` + `gateway`（与 MCP 工具面共享同一 WeatherProvider 实例）。
- 状态：`_cities / _expandedId`（单开手风琴）/ `_view`（展开详情）/ `_loading / _searching / _searchResult / _summaries`（Map<cityId, WeatherView>）/ `_summarizing`（防并发集合）。
- initState（:72-76）：`_refreshCities()` → `_aggregateSummaries()`（:97-114）——剪枝过期摘要；未命中城市**逐城串行** `port.forecast` 补数护频控；中途删除丢弃过期摘要。
- build（:223-236）：`Stack`——城市区 `Positioned.fill(bottom: 高度×sheetMin)` + 底部 `DraggableScrollableSheet`（snap:true，min/max 同地图页口径）。
- 城市卡（:274-346）：`Dismissible(endToStart)` > SectionCard（title=城市名，trailing=箭头）> 摘要行（温度 TelemetryText + 天况 + `isCached` 时「缓存回放」标记）+ 展开详情区（实时/体感/湿度风力/逐日预报行/预警红字/更新时间脚注）。
- 底部面板：把手 + 搜索框（Listener 包 TextField，suffix=搜索中 16×16 spinner）+ 搜索体（引导/错误/空态/候选 ListTile）。

### 7.2 交互行为

- **点卡展开**（:187-209）：置 `_expandedId` + `_loading` → `port.forecast(lat,lng)` → 回流 `_view`，最新结果同步回摘要缓存（共用 provider 30min TTL）。
- **左滑删除**（:139-183）：**乐观移除**（先 setState 离场，Dismissible 要求同步）→ `UserWeatherCityDeleteCommand`；失败 SnackBar + 回滚；成功 SnackBar 带「撤销」（重新 Add 命令，新 id）。
- **搜索/添加**（:211-221, :116-134）：`port.searchCity` → 候选「添加」→ `UserWeatherCityAddCommand`；成功清搜索框与结果并重拉；配额校验在 Actor 侧。
- **面板手势**（:529-547）：dy < −60 展开 max / dy > 60 收齐 min，各 240ms easeOut；搜索框有焦点时禁用防误触。无手动刷新按钮（新鲜度靠缓存与重新展开）。

### 7.3 动画

1. `AnimatedRotation`：手风琴箭头 turns 0→0.5，200ms（:294-299）。
2. 面板 `animateTo` 240ms easeOut（快甩开合）。
3. 搜索 spinner（框架内置）。Dismissible 离场/InkWell 水纹为框架默认。

### 7.4 状态分支

- 城市空态：「还没有城市，从下方搜索添加」；摘要 loading「读取中…」；详情 loading 同。
- **缺 Key/Host**：`keyMissing/hostMissing/hostInvalid` → GuidanceCard「和风天气未正确配置」，hostMissing 给专属 Host 格式说明，action「去设置」→ `ShellNav.onOpenSettings`（首页内嵌态即活）。
- 一般错误 ErrorLine；搜索空「查无此城…（支持行政区）」；「缓存回放」标记摘要行与脚注双处呈现。

## 8. 设置页（settings_page.dart）

### 8.1 组件与初始化

- `SettingsPage`（:23-39）：注入 `SettingsPort / McpController / StatusPort / CalendarFeedPort`；注释明确写路径纪律（写全走 `user_*` 命令）。
- 五个 TextEditingController（amapKey/qweatherKey/qweatherHost/feedUrl/feedName）；initState（:67-73）三路并行：`_load()`（快照 + host 明文回显）、`_loadFeeds()`、`_readiness = statusPort.readiness()`。
- 卡序列：反馈条 → 权限与配置（FutureBuilder 就绪矩阵）→ 地图 Key → 天气 Key → 天气数据主机（明文段）→ 日历订阅源 ICS → 隐私与脱敏 → 关于卡。
- 凭证段 `_ApiKeySection`（:528-593）：**不回显明文**，只显「已配置+掩码尾号 / 未配置」+ obscureText 输入 + 保存/清除。
- `_FeedRow`（:713-777）：StatusDot（feed.status=='ok'→ready）+ busy 时 14×14 spinner 替换按钮 + 刷新/退订 + 第二行 host·周期·上次同步。
- `_AboutCard`：`onLongPress` → push McpServicePage（隐藏入口）。

### 8.2 交互行为

- 保存 Key → `UserSetApiKeyCommand`；`_savingKey` 按项隔离禁用；成功清空 amap/qweather 输入框 + 回显 host；失败错误反馈条（errorCode：message+suggestion）。
- 隐私开关 → `UserSetPrivacySwitchCommand`；**开关不本地翻转**，回流快照后重绘。
- ICS：订阅（本地先校验空/非 http(s) 即时错误）→ `calendarFeedPort.subscribe` + 重拉；退订/刷新按 feedId 隔离 busy。
- 清除 Key = value 传空串（后端空串视为未配置）；就绪矩阵「重新检测」重设 Future。

### 8.3 动画

无显式动画（仅 `_FeedRow` busy spinner 框架内置）。

### 8.4 状态分支

- 全页 loading = 列表末尾「读取设置中…」；快照未到各卡「未配置」兜底。
- 就绪矩阵三态（StatusDot **色相+形状双通道**：圆=ready、方=missing、三角=denied + ReadinessPill 文字）；检测中「检测中…」；`hasError` danger 文案；探测异常在 StatusPort 侧降级 missing（DEGRADE）。
- ICS：loading「读取订阅中…」/ 空「尚未订阅任何 ICS 源」。

## 9. MCP 服务隐藏页（mcp_service_page.dart）

- 入口仅设置页「关于」卡长按；注入 `McpController`（服务启停是运行时控制，**不经 CommandGateway**）。
- 无 initState 订阅、无状态字段——build 直接读 controller 字段，操作后 `setState((){})` 整体重读。
- 交互：启动（running 时禁用）/停止（!running 时禁用）/重生成令牌（恒可点）；操作期间无 spinner、按钮不禁用（await 完成才刷新）。
- 「桌面直连步骤」卡：adb reverse 命令 + endpoint（TelemetryText）。
- 状态：running 双态文字（运行中 l1Ok / 已停止 terminalMuted）；`lastError` danger 文案；无 loading/empty 分支。
- 动画：无。

## 10. 原生重写对账口径与已知缺口

### 10.1 对账口径

- 本文基线 = main 分支原先实现（含其 DEGRADE/未实现项，如地图瓦片失效降级静态图、日历空态与失败态不可辨——这些是**原先的真实行为**，对账时不得当作原生侧回归，反之原生侧若未保留属「行为变更」须显式决策而非静默漂移）。
- 对账粒度：每页按 §组件清单 → §交互 → §动画 → §状态分支 四节逐条核；动画参数（时长/曲线/弹簧）属于手感契约，须逐参数对（ui-design §4 总则：禁 Spring、150~200ms、Ease-Out——原先实现中临界阻尼弹簧属于滚动物理与面板仿真，是该总则语境外的既有口径）。
- 行号引用为 main 分支源码坐标，随基线冻结，不随后续提交漂移。

### 10.2 基线本身已知的缺口（对账时勿误判为原生缺陷）

| 项 | 基线现状 |
|---|---|
| 日历空态/失败态 | 面板「无日程」与读取失败不可辨，仅重试按钮兜底 |
| 地图瓦片失效降级 | 仅注释留待，无实现 |
| 地图暗色 | 无暗色瓦片，靠 35% 黑遮罩压暗，注释注明待真机验证 |
| MCP 服务页操作反馈 | 操作期间无 spinner、无禁用（await 完成才刷新），慢网络下可重复点击 |
| 无障碍语义 | 各页 Semantics/Tooltip 覆盖零散（如日历跳转钮有文案、多数 icon `contentDescription = null`），基线未系统化 |
| 触觉反馈 | 仅日历两处 `HapticFeedback.selectionClick()`（落定/翻页），其余页面无 |
| Reader Mode | 计算器只读纸面态（SelectableText），无打印/导出 |

### 10.3 规格未覆盖、需要另行取证的层

- `ui_ports/**` 各 Port 的字段口径与错误码全集（本文只记调用点与方法签名）。
- 主题 token 具体数值（基线 `tokens/app_tokens.dart`，SSOT 已迁 `AppTheme.kt`，以 ui-design.md §1/§2 为准）。
- HomeShell 之外的 push 返回栈行为（页面间返回手势/状态保留属 Navigator 层，未逐页取证）。

## 相关文档

- 页面级功能与接缝设计：[ui-console.md](ui-console.md)
- 视觉/交互规范 SSOT：[ui-design.md](ui-design.md)
- 功能 → 代码落点：[index.md](index.md)
- 原生重写过程与门禁：[ui-rewrite.md](ui-rewrite.md) · [compose-stability.md](compose-stability.md)

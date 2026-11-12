---
status: active
updated: 2026-11-12
---

# goodTools · UI 基线 vs 原生现态对账表

> 基线 = [`ui-spec.md`](ui-spec.md)（main 分支 Flutter 期原先页面规格）；「现态」= native 分支 Kotlin Compose 代码（行号 = `app/src/main/kotlin/com/goodhub/goodtools/` 现文件）。本文是改 UI 前的**对账清单**：动任何一处先查对应行，确认是「一致延续 / 有意偏离 / 待裁决偏离 / 原生新增」，防止改 A 坏 B。
>
> 判定口径：**一致** = 行为逐点对齐基线；**偏离·有意** = 重写期拍板的替换（原文档/决策有据）；**偏离·待裁** = 对账时新发现的差异，未见拍板记录，动工前需用户裁决；**新增** = 基线不存在、原生侧新引入。

## 1. 外壳与导航（AppShell.kt / AppComponents.kt / home_shell.dart）

| 项 | 基线（main） | 原生现态 | 判定 |
|---|---|---|---|
| 三 Tab 骨架 | 抽屉 NavigationDrawer（首页/能力/设置），底部条会压滑动热区故不用 NavigationBar | 同（ModalNavigationDrawer + 3 Item，AppShell:120-140） | 一致 |
| 首页 = 钉住域整页内嵌 | dashboard 直渲 `pages[resolvePinnedDomain()]`，非法回落日历 | tab==0 直接渲染 `DomainContent(pinned)`，初始 `?: "calendar"`（AppShell:55-57,162-170） | 一致 |
| 两入口共用同一份子页实例 | 同一实例注入，防状态双源 | `DomainContent` 按 when 分发，同一调用点复用（AppShell:216-259） | 一致 |
| 「去设置」ShellNav | InheritedWidget `maybeOf` 可空 | `LocalShellNav` CompositionLocal，未提供时抛错（AppComponents:76-78） | 偏离·有意（原生 fail-fast，配合白名单页面自持导航） |
| 返回层级 | 系统 push/pop | `BackHandler` 三级：抽屉→servicePage→detail（AppShell:74-80）+ DebugNavBus 白名单挂载（:92-109） | 新增 |
| 共用组件五件套 | SectionCard/TelemetryText/EmptyState/ErrorLine/GuidanceCard | 全数延续 + 新增 StatusDot/ReadinessPill/FeedbackBanner/LoadingLine/AppDivider/tappable（AppComponents:148-342） | 一致+新增 |
| 底部面板基件 | `DraggableScrollableSheet` snap 多档（min 0.22 / max 0.95） | `BottomSheetPanel` 两档（折叠/展开，Animatable 180ms EaseOut；AppComponents:357-431） | 偏离·待裁（档位模型不同，见地图/天气章） |
| 钉选写路径 | DomainCard → `user_set_home_pinned_domain` 唯一写点 | **双写并存**：CapabilitiesScreen 内部 `settingsPort.setHomePinnedDomain`（:64-79）+ AppShell `onPinned` 回调再写一次（AppShell:194-198） | **偏离·待裁（双写冗余，R1 单一心智风险）** |

## 2. 能力 hub（capabilities_page.dart / CapabilitiesScreen.kt）

| 项 | 基线 | 现态 | 判定 |
|---|---|---|---|
| 四域卡 + 摘要 + 依赖说明 | DomainCard（InkWell ≥44dp + chevron + 图钉） | SectionCard 整卡 clickable + chevron + Star 图钉（:52-137） | 一致（图钉 icon 由 pin 换 star） |
| 图钉双通道 | 实心/轮廓 + 「首页快捷」文字 | Star 条件 contentDescription「已钉在首页/钉到首页」（:105）+ 正文「首页快捷」标记（:131-133） | 一致（第二通道由形状色改 icon 语义） |
| push 进域页 | MaterialPageRoute 裸 Scaffold 包裹 | AppShell 内部 when 切 detail（无路由栈，BackHandler 兜底） | 偏离·有意（导航模型统一收敛到 Shell） |
| 钉选在途态 | `_pinning` 防重入（无视觉反馈） | 同（pinning 静默忽略，:65） | 一致（均无在途视觉，基线即如此） |

## 3. 计算器（calculator_page.dart + block_canvas.dart / CalculatorScreen.kt + CalculatorViewModel.kt）

| 项 | 基线 | 现态 | 判定 |
|---|---|---|---|
| 区块模型 | `_LineRecord`（controller+view+invalid+pending），`evalLine(text, ans:)` 同步求值 | VM 内行记账 + `_results` StateFlow，`port.evalLine` 同步（CalcVM:29-38,150-167） | 一致 |
| ans DAG / UPSTREAM_ERROR (Line N) | 指向上一成功块；下游继承 pending；错误可点定位根因行 | 同（错误信息点击正则解析 Line N → setFocused + bringIntoView，Screen:446-452） | 一致 |
| 双防抖 | 重算 150ms / 保存 600ms，保存失败 [DEGRADE] 不打断 | 保存防抖 + 失败 `_saveError` → onMessage 提示（CalcVM:170-185） | 一致（保存失败由静默改可见提示，更严不更松） |
| 示例草稿 + 恢复 | SEED 4 行；DraftPort.read 恢复，`_userEdited` 防竞态 | 同 SEED_LINES；SavedStateHandle + draft.read 异步恢复（CalcVM:26,95-117） | 一致+新增（进程恢复多了 SavedStateHandle 层） |
| 括号配对 | TextInputFormatter 纯函数（折叠补对/跳过/连删，仅半角） | VM 内 `onValueChange` 括号自动配对（CalcVM:196-210） | 一致（实现位置 formatter→VM） |
| 粘贴裂变 | 剪贴板拦截 >30 行确认 + SnackBar 撤销（事务快照回滚） | 多行输入触发 `CalcFission.split` + **粘贴路径同样裂变**（2026-11-12 复核纠正误报：`commitRaw` → `CalcFission.split`，CalcVM:256-257）；>30 行 AlertDialog 确认；撤销 = fissionNotice 横幅 + `undo()` 快照恢复 | 一致+增强（撤销 UI 从 SnackBar 改常驻横幅，更显性） |
| 结果槽交互 | 单击复制 numeric / 长按 bottomSheet（复制格式化串 / 插入下一行） | 单击复制；长按 **DropdownMenu** 三项：复制数值/复制表达式【新增】/在下一行插入 | 偏离·有意（2026-11-12 用户裁决：保留 DropdownMenu，基线功能严格超集） |
| 删块 | 非 ghost 侧滑 Dismissible 直接删；空块退格两段式 | 侧滑删除**取消**；改为行尾删除钮 + 空块退格两段式（2500ms 超时自动取消，Screen:390-401,463-473） | 偏离·有意（触屏误删防护，超时归零为增强） |
| 沉降/汇总 | 95%/75% 迟滞沉降；汇总条三读数点击复制 | **沉降已完整实现**（2026-11-12 复核纠正误报：`textMeasurer` 测量 + twoLine 迟滞切换 95%/75%，CalculatorScreen:316-331，与 calculator-blocks.md 口径逐字一致）；汇总三读数在 | 一致 |
| Reader 模式 | SelectableText 全纸复制/切换 | SelectionContainer + paperText()（:299-302,286） | 一致 |
| 附件条 | 无 | `CalcAccessoryBar`（括号/^/%/to/sqrt/π/函数，:100-121） | 新增 |
| 行内快清 | 无 | 行左 28dp 区横向拖拽 >30f 清空该行 + 「清空」文字钮（:348-364,420） | 新增 |
| 动画 | 无显式（BlockCanvas AnimatedContainer ×2 + ensureVisible 200ms） | 无显式；聚焦滚动 `BringIntoViewRequester`（:314,340,451） | 一致（滚入 API 等价替换） |

## 4. 日历（calendar_page.dart + calendar_grid.dart / CalendarScreen.kt + CalendarCards.kt + CalendarViewModel.kt）

| 项 | 基线 | 现态 | 判定 |
|---|---|---|---|
| 三级缩放条带 | 月/年/年份块，页实例缓存（月64/年16）+ 定向摘除 | MonthBand/YearBand/YearGridBand（±100 年），条目级 `remember(y,m){ port.monthGrid }` 缓存（Screen:424-647） | 一致（缓存粒度从页实例改条目，语义等价） |
| 缩放入口双通道 | ① 双指捏合 ≥25% 逐级；② 甩出动量 ≥2.5 页；③ 点标题逐级 / 今天 / 跳转日期 | **捏合通道已补齐**（2026-11-12：`pinchZoom` 双指期间消费指针事件与滚动互斥【手测反馈修正】）+「视图」TextButton 循环 + 今天 + DatePickerDialog；**甩出自动升档已按 2026-11-12 用户裁决移除**（有捏合+视图钮后冗余），缩放 = 捏合+可见钮双通道 | 一致（基线甩出通道经裁决裁减） |
| 视图切换循环 | 月⇄年⇄块（块→月回环） | **已对齐回环**（2026-11-12：块→月）；月→年→块 + 甩出/捏合 | 一致 |
| 滚动物理 | 临界阻尼弹簧自由落点（任意位置可停）+ 松手重锚整月 | LazyColumn 条带整月分页 + 落定 `fraction>0.5` 归入下月（CalIndexMath:35） | **偏离·有意（2026-11-12 用户裁决：保留整月吸附，推翻 2026-10-27「自由滚动任意落点」拍板——见 devlog SSOT 修正）** |
| 标题联动 | 跨半页实时推导 + AnimatedSwitcher 200ms 淡入滑移 | `animatedTitle=true` → PageHeader 内 Animatable 12px 滑移 + Crossfade 120ms（AppComponents:111-133） | 偏离·有意（时长 200→120ms，2026-10-27 打磨口径延续） |
| 点日格 → 面板 | AnimatedSize 220ms 出现 + snapshot 竞态守卫 | 面板 Animatable 半屏起步 180ms（:693）；VM 层 loadSnapshot | 一致（时长 220→180ms，对齐全仓 180ms 档） |
| 面板四档 | peek/half/near/full + 把手拖拽 + 滚动接力 + 关闭弹簧滑出 320px | peek=200dp/half/near/fullH 同构；拖拽 + nestedScroll 接力；**关闭已补滑出动画**（2026-11-12：`dismissAnimated` 180ms EaseOut 收到 0 再 onClose，点把手/下甩/滚动接力三处关闭统一走滑出） | 一致（时长对齐全仓 180ms 档，弹簧改 EaseOut） |
| 全屏切换 | FAB 仅月视图+面板开时显示 | 无 FAB；全屏经拖拽档位与 `setPanelFull` 回写 | 偏离·有意（2026-11-12 用户裁决：不补 FAB，拖拽+把手双通道已覆盖，避免与 BottomSheetPanel 重复） |
| 键盘导航 | ↓/PageDown 翻页、Esc 关面板 | 无 | 偏离·有意（2026-11-12 用户裁决：移动端主场景，登记为有意裁减） |
| 「今天」归位 | 滑行回今天槽位 | `animateScrollToItem(centerItem)`（:200-207） | 一致 |
| 甩出/落定触觉 | ScrollEnd 落定 `selectionClick` | 月条带落定 `TextHandleMove`（:153）；**年条带落定已补同款触觉**（2026-11-12） | 一致（类型按 Compose 触觉档位映射） |
| 未授权态 | GuidanceCard 横幅 + 农历/节假日离线仍渲染 | 三重判定（权限/错误码/warnings）+ GuidanceCard + openAppSettings（:278-285）；离线 facts 不受权限影响 | 一致 |
| 空态/错误 | 「无日程」+ 重试（空/失败不可辨）；ErrorLine；warnings 恒占位 | 同构 + suggestion 增强（「确认已授予日历读取权限后重新点选日期」，Cards:207-217）；告警恒占位（Screen:291-297） | 一致+增强 |
| 进程恢复 | 无（State 内） | mode/选中/面板态经 SavedStateHandle（VM:32-42） | 新增 |

## 5. 地图（geo_page.dart / GeoScreen.kt + GeoCards.kt + AmapMapCanvas.kt + GeoViewModel.kt）

| 项 | 基线 | 现态 | 判定 |
|---|---|---|---|
| 画布引擎 | flutter_map + 高德公开 XYZ 瓦片（**零 Key 零原生依赖**）+ 暗色遮罩 | `AndroidView` 包**高德原生 MapView**（AmapMapCanvas:41-139）+ 22% 暗色蒙层 | **偏离·有意（2026-11-12 用户裁决：保留原生 MapView**，Kotlin 侧自绘 XYZ 成本高；Key 门在 Port 层错误码透传） |
| 手势 | drag/fling/pinch/双击缩放/**rotate** 全开 | 原生 MapView 内建手势 + **旋转手势已开启并回报 bearing**（AmapMapCanvas `isRotateGesturesEnabled` + onCameraChange 实时回报，2026-11-12 补齐） | 一致 |
| 指北针 | `\|rotation\|<0.5` 自动隐藏 + `Transform.rotate` 静态映射 | **已补齐**（2026-11-12）：`\|mapBearing\|≥0.5°` 才显示 + `animateFloatAsState(tween 200)` 随 -bearing 旋转 + 语义化 contentDescription；磁力计「方位 N°」文本保留 | 一致+增强（方位文本为新增第二通道） |
| 比例尺 | 墨卡托换算 1/2/5×10ⁿ 左下常驻 | **已补齐**（2026-11-12）：`ScaleBar` 左下常驻，同口径换算 | 一致 |
| 底部面板 | DraggableScrollableSheet snap（0.22–0.95 连续档）+ 搜索框常驻 | `BottomSheetPanel` 两档（260/420dp）+ 6 FilterChip 分段（:622-718） | 偏离·有意（2026-11-12 用户裁决：保留两档，全仓共用基件） |
| 六分段 | 搜索(条件)/路线/收藏/测距/天气/纠偏 | 同六段 FilterChip（:629-645,651-717） | 一致 |
| 收藏写路径 | `UserGeoFavoriteAdd/DeleteCommand` 经 CommandGateway（用户侧命令族） | `favoritePort.add/delete` → **Port 内部组装 `user_geo_favorite_add/delete` 走 `gateway.dispatchUser`**（GeoFavoritePort.kt:41-49，2026-11-12 读码核实） | 一致（收口在 Port 层） |
| 天气选点写路径 | `UserWeatherCityAddCommand` 经 gateway | `weatherCityPort.add` → Port 内部 `user_weather_city_add/delete` 走 `dispatchUser`（WeatherCityPort.kt:41-50，同日核实） | 一致（收口在 Port 层） |
| 收藏删除 | 即删（写后重拉 + favId 失配清引用） | **两段确认**（3s 超时复位，GeoCards:306-346） | 偏离·有意（2026-11-12 用户裁决：保留误删防护，与计算器两段删块同口径） |
| 定位 | `_locateMe` fail-closed + `lastLocation.save` 相机恢复 | `locateMe` 10s 看门狗 + locateTick 防竞态（:334-369）；进场自动定位（:443） | 一致+增强 |
| 路线 | 起点缺省用当前位兜底；fit bounds padding 320 | `planRouteFromMyLocation` 同构（:202-243）；`fitToPoints` 跨度估 zoom coerce 3-18 | 一致 |
| 搜索/纠偏/测距 | 竞态与截断口径（>10 条截断） | **搜索已对齐 take(10)**（2026-11-12，GeoCards:73）；路线 take(12) 同基线 | 一致 |
| 动画 | animateTo 220/240ms ×3 + 蓝点呼吸光圈 1600ms | **蓝点呼吸光圈已补齐**（2026-11-12：Circle 半径胀缩 + 描边渐隐，1600ms 往复 EaseOut，半径按缩放级别换算米数）；指北针 200ms；面板升降维持 BottomSheetPanel 内建 180ms（裁决：不加 240ms 第二档）；无面板 animateTo | 一致（面板快甩由两档拖拽承载，形态裁决见上） |
| 触觉 | 无 | 无 | 一致 |

## 6. 天气（weather_page.dart / WeatherScreen.kt + WeatherCards.kt）

| 项 | 基线 | 现态 | 判定 |
|---|---|---|---|
| 城市卡展开 | Dismissible+SectionCard 手风琴，单开；详情共用 30min TTL 缓存 | WeatherCityCard 单开手风琴 + 摘要预热（串行逐城 forecast，300ms 步进，:181-195） | 一致+增强（预热使摘要无需等点开） |
| 左滑删除 | 乐观移除 + gateway 命令 + 失败回滚 + SnackBar 撤销 | 自绘横拖露删除 + 乐观移除（removing + delay 180 + shrinkVertically 180ms 离场）+ **5s 倒计时撤销 Banner**（:197-210,263-275,334-336；代码内成文理由：入口独立于 notice 防写操作提示覆盖） | 偏离·有意（撤销比 SnackBar 更显性；写路径经 Port 收口已核实一致） |
| 搜索面板 | 底部 DraggableScrollableSheet + 把手 + ±60px 甩动 | 内联搜索条折叠/展开双态 + BackHandler 收起（:90,378-434；代码内成文理由：固定页头下方，城市多时不被推到列表底） | 偏离·有意 |
| 缺 Key 引导 | GuidanceCard「去设置」→ ShellNav.onOpenSettings | 同（`nav.openSettings`，:358-365,400-407；keyMissing/host 判定 :227-233） | 一致 |
| 坐标直接添加 | 无（仅搜索） | 页头按钮 → 全屏 Dialog `CityAddCard`（lat/lng/locationId 高级选项，:439-472,WeatherCards:316-400） | 新增 |
| 天数选择 | 无（固定） | FilterChip 3/7/…天，切换重取（:286-304） | 新增 |
| 缓存回放标记 | 摘要行 + 脚注双处 | 更新时间行（WeatherCards:211-221） | 一致 |
| 动画 | AnimatedRotation 200ms + animateTo 240ms | shrinkVertically+fadeOut 180ms 离场；**箭头旋转 200ms 已补齐**（2026-11-12：animateFloatAsState + tween(200)，文字「收起/展开」保留双通道）；展开为条件硬切（与基线同口径） | 一致 |
| 触觉 | 无 | 无 | 一致 |

## 7. 设置（settings_page.dart / SettingsScreen.kt + SettingsCards.kt + SettingsViewModel.kt）

| 项 | 基线 | 现态 | 判定 |
|---|---|---|---|
| 凭证段掩码纪律 | 不回显明文，「已配置+掩码尾号」 | `CredentialState(mask)` + StatusDot（:38-51）；成功才清输入 | 一致 |
| 写路径 | `user_*` 命令族经 CommandGateway | 卡片组装写块 → `vm.runWrite` IO 线程 `port.setXxx`，异常降级 `WRITE_EXCEPTION`（VM:38-53） | 一致（写收口在 SettingsPort，端口内部经网关） |
| 开关回流 | 开关不本地翻转，随快照重绘 | 同（switchBusy 在途禁用，:215,225） | 一致 |
| 就绪矩阵 | FutureBuilder + 三态 StatusDot（圆/方/三角）双通道 | 4 ReadinessPill；权限态由 `checkSelfPermission` 计算，Denied/Missing 区分（Screen:53-67） | 一致 |
| ICS 订阅段 | 完整（订阅/退订/刷新/状态点/按项 busy） | **已补迁**（2026-11-12 裁决补迁：SettingsPort `feedsList/subscribeFeed/unsubscribeFeed/refreshFeed` 三写一读走 `calendar_*` 用户命令族【CalendarActors 已注册】，`IcsFeedsCard` 卡段 = 列表状态点双通道 + 按 feedId 隔离 busy + 订阅表单） | 一致 |
| 反馈 | `_FeedbackBanner` 全宽 + 错误详情 | FeedbackBanner 3s 自动消退 + 失败 toast 双通道（:46-51） | 一致+增强 |
| 关于卡隐藏入口 | 仅长按进 MCP 页 | 长按 + **显式 TextButton 双入口**（Cards:237,247） | 偏离·待裁（隐藏性下降，或有意为可发现性让步） |
| 身份画像 | 无独立段（基线为 user_set_identity_profile 命令，UI 段未见） | `IdentityCard` 独立卡（:160-178） | 新增（补齐基线命令的 UI 面） |
| 动画/触觉 | 无 | 无 | 一致 |

## 8. MCP 服务页（mcp_service_page.dart / StatusScreen.kt）

| 项 | 基线 | 现态 | 判定 |
|---|---|---|---|
| 刷新模型 | 操作后 `setState((){})` 整体重读，无订阅 | `revision` 计数 + `remember(revision)` 重读 + Listener/CallEventListener 挂卸 + ON_RESUME 刷新（:59-90） | 一致+增强（新增调用事件流） |
| 令牌 | 直显（无掩码切换） | 掩码 + 点按揭示 30s 自动回掩码（:98-104） | 偏离·有意（安全增强） |
| 重生成令牌 | 恒可点，无确认 | **AlertDialog 确认**（:235-255） | 新增（危险操作防误触） |
| 启停 | await 期间按钮不禁用、无 spinner | `toggleBusy`「切换中…」禁用（:168） | 一致+增强 |
| 最近调用 | 无 | 最近 8 条事件列表（时间/工具名/成败双通道/耗时）+ 空态（:205-232） | 新增 |
| 桌面直连步骤 | adb reverse 卡 | 同 + 新增「生产通道」卡（:180-203） | 一致+新增 |

## 9. 触觉反馈基线（规范 §4.1 vs 双侧实现）

规范口径（ui-design §4.1）：L2 拦截卡弹出=双击警示震动；Abort/熔断=重度确认震动；L1 静默执行与完成=极轻微 tick。

| 场景 | 基线（main） | 原生现态 | 判定 |
|---|---|---|---|
| 日历滚动落定 | `selectionClick`（ScrollEnd 落定月） | 月条带落定 `TextHandleMove`（Screen:153）；年条带无 | 偏离·待裁（类型不同 + 覆盖减半） |
| 计算器复制 | 无 | `copyText` 内 `TextHandleMove`（CalcScreen:247） | 新增（近似 L1 tick，但复制属结果反馈非静默执行） |
| L2 拦截/Abort/熔断三档 | 未落地（无任何对应调用） | 未落地（全工程触觉仅上述两处） | **规范>实现悬空项（双侧同缺）** |
| 其余全部交互（地图/天气/设置/面板拖拽/删除确认/裂变） | 无 | 无 | 一致 |

结论：触觉基线 = **两处散点、无三档体系**。补齐方向（登记为待办，非本文职责）：按 §4.1 三档先定义类型映射（tick/警示/重度），再逐页挂点——现有两处先归入 L1 tick 档复核。

## 10. 无障碍语义基线（双侧盘点）

规范口径：ui-design §6 双通道（禁仅色传态）+ 对比度红线；热区 ≥44dp 双侧已普遍落实（`tappable`/padding 补足）。

### 10.1 已覆盖（可延续的存量）

| 项 | 位置 |
|---|---|
| 页头 ☰「导航」/ 返回「返回」、日历跳转「跳转到指定日期」、计算器清空/只读/行删除图标、天气删除/搜索/返回 | AppComponents:102,107 / CalendarScreen:260 / CalculatorScreen:284,289,470 / WeatherCards:83,257 |
| RoundIconButton 必填 description（地图浮钮四钮） | AppPrimitives:61-86 |
| ReadinessPill 三态文字 + StatusDot 形状通道（色相+形状双通道达标） | AppComponents:259-299 |
| 能力页 Star 条件语义「已钉在首页/钉到首页」 | CapabilitiesScreen:105 |

### 10.2 缺失清单（双侧共通或原生新缺，登记为补齐台账）

| 页 | 缺失项 |
|---|---|
| 共用 | `Modifier.tappable` 仅热区无语义——**关闭（2026-11-12 核对）**：全仓零调用点（纯备用件，不构成实际无障碍缺口）；~~BottomSheetPanel 把手无展开/折叠状态语义~~ **已补**（`stateDescription`「已展开/已折叠」+ Role.Button + onClickLabel，2026-11-12） |
| 日历 | ~~DayCellView 整格无状态描述~~ **已补**（contentDescription：日期+休/班/节气+今天/已选中，2026-11-12）；~~年/块条带格 `clickable` 无语义~~ **已补**（Role.Button + onClickLabel「进入 N 年/N 月」）；~~面板把手无语义~~ **已补**（Role.Button + onClickLabel「收起日程面板」）；~~密度点行纯视觉~~ **已补**（读屏摘要加「日程密度 N 档」第二通道，2026-11-12） |
| 地图 | ~~六张卡片零 semantics~~ 文本/按钮自身可读（保留观察）；~~MapView 无可访问名~~ **已补**（画布 contentDescription，2026-11-12）；~~胶囊可点无 Role~~ **已补**（`Role.Button` + onClickLabel「退出选点模式」） |
| 天气 | ~~滑删无 semantics 自定义动作~~ **已补**（卡片 `customActions("删除")`，2026-11-12）；~~展开/收起无 Role~~ **已补**（`Role.Button` + `onClickLabel` 展开/收起天气预报）；箭头 icon `contentDescription=null` 有意（文字承载） |
| 计算器 | ~~结果文本/行号/汇总读数无语义~~ **部分已补**（结果槽 `Role.Button`+「复制数值/打开操作菜单」、汇总读数 `Role.Button`+「复制N」，2026-11-12）；行号/附件条为纯展示文本——**关闭（2026-11-12 核对）**：行号对读屏是噪音而非信息，附件条 TextButton 文字自读，无需额外语义 |
| 设置 | AboutCard 长按手势无语义——**关闭（2026-11-12 核对）**：已有显式 TextButton 双通道兜底（§4.8 可发现性纪律达标）；StatusDot 无 contentDescription——**关闭（2026-11-12 核对）**：形状+旁邻文字双通道已足，加语义反而重复播报 |
| MCP 服务页 | ~~全页零 contentDescription~~ 文本自读（保留观察）；~~令牌点按切换仅靠文案自述~~ **已补**（Role.Button + onClickLabel「显示令牌全文/隐藏令牌」，2026-11-12） |

结论：语义覆盖为**散点式**，无双侧系统性台账；上表即补齐基线，逐项修完后在表内打勾归档。

## 11. 真机走查清单（静态对账无法判定、须设备侧载核实的行为漂移）

> 背景：同语义换到原生语法后，**表达出的行为可能不同**——下表是逐页对账 + 语义核对中收敛出的全部此类点。本环境 headless 无法侧载，每项待真机核实后在表内打勾；涉及 AmapMapCanvas 的项同时服务其文件头 `UNCERTAIN` 删标。

### 11.1 感知/手感类

| # | 项 | 语义 | 漂移点 | 状态 |
|---|---|---|---|---|
| 1 | 滚动落定触觉 | 「落定确认」轻反馈 | Dart `selectionClick`（中强度咔哒）vs Compose `TextHandleMove`（极轻滑块感）——**ui 1.7.x 无等价 API**（Confirm/GestureEnd 为 1.8+），升级 BOM 前接受现状；真机核对感知强度是否可辨 | ☐ 手测 |
| 2 | 日历捏合 + 滚动并行 | 双指捏合切档不抢滚动 | **手测反馈「会触发滚动」→已修**：`pinchZoom` 改双指期间消费全部指针事件（捏合与滚动互斥）；复测待用户 | ✓修复 / ☐ 复测 |
| 2b | 日历滚动顺畅度 | 惯性连续无跳变（长图式滚动） | **手测反馈四轮打磨**：①分隔签显隐改变条带高度致跳变 → 恒显；②「月份要分隔开」→ 每月块恒显「N 年 N 月」签 + hairline；③「跨月行混排」→ 苹果式每月块完整 6 行网格（删 `inMonth<4` 跳行裁定）；④「交界处应空出来」→ **邻月补位格空白不渲染**（仅 `isCurrentMonth` 格渲染，交界处日期留空，真机截屏 ✓）；⑤「标题跳变大」→ 年/月拆段动画（PageHeader 新增 `titleContent` 分段槽，`calTitleTransitionSpec` 数字纵滚 120ms EaseOut：跨月年份不动仅月滚）；真机截屏 ✓（网格/空白月界/分段标题正确），手感动效待用户 | ✓ / ☐ 复测 |
| 3 | 面板滑出关闭 | 「收起」反馈 | 180ms EaseOut 收到 0 再 onClose——**行为 ✅（2026-11-12 真机：点把手后面板消失、选中态保留）**；动画顺滑度 vs 基线弹簧滑出手感待主观确认 | ✓行为 / ☐手感 |
| 4 | 滚动接力链 | 列表顶下拉降档/内容推升档 | nestedScroll 双向接力——**⚠ 疑似异常（2026-11-12 真机：合成 swipe 两次慢/快上滑面板均未升档）**，`input swipe` 合成事件可能与真实手指不同，待真手复核；若确认异常修 onPreScroll 链路 | ⚠ 待手测 |
| 5 | 天气卡滑删 | 快甩删除/慢拖露钮 | **手测反馈「滑一点点就删」→已修**：删除阈值提高为拉满近整行（≤-195f）或快甩且过露钮位（≤-160f），轻滑只露钮；复测待用户 | ✓修复 / ☐ 复测 |
| 6 | 蓝点呼吸光圈 | 「定位就绪」动态指示 | **✅（2026-11-12 真机：初版动画循环把 Circle 更新写在两次 animateTo 之后致视觉静态——四连拍 MD5 全同实锤；改双协程每帧写入后四连拍 MD5 各异，动画确认运行）** | ✓ |

### 11.2 视觉/环境类

| # | 项 | 语义 | 漂移点 | 状态 |
|---|---|---|---|---|
| 7 | 地图暗色蒙层 | 暗色下地图不刺眼 | 22% 表面色罩——真机暗色下瓦片/POI 可读（截图初判通过）；**另发现 AppTheme 仅 darkColorScheme（锁暗色，「暗色优先」取舍）浅色档 token 未接线**，浅色下 app 不跟随系统——登记为有意取舍，需浅色支持时另立需求 | ✓（主观可追加） |
| 8 | 比例尺精度 | 距离标尺 | 墨卡托 1/2/5×10ⁿ 换算——**✅（2026-11-12 真机：左下「500 m」常驻显示）** | ✓ |
| 9 | 深浅主题对比度 | §6 对比度红线 | 暗色单主题（见 #7）；暗色下本轮新增前景色截图初判可读，主观复核待用户 | ✓初判 / ☐ 主观 |
| 10 | IME 避让 | 键盘不遮输入框 | **漂移实锤→已修**：基线面板有 viewInsets 避让、原生 GeoScreen 漏 imePadding，键盘弹出面板搜索框被整盖（真机截图实锤）；补根布局 `.imePadding()`（对齐 WeatherScreen 组合口径）后复测——面板完整抬升、输入框聚焦可见 | ✓ |
| 11 | 高德 Lite3dMap 渲染 | 画布可用性 | **✅（2026-11-12 真机：getMapAsyn 就绪/瓦片渲染/定位蓝点/选点回写/比例尺/呼吸光圈全部正常）**——AmapMapCanvas 文件头 UNCERTAIN 可删标（路线折线/标记叠加未专门走查，保留子项） | ✓（折线/标记子项待用） |

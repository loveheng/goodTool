---
status: deprecated
updated: 2026-12-24
---

# trip-plan · 地图标记与旅行规划设计

> [Deprecated 2026-12-24] 行程（trip）功能已整体移除（trip_* action / TripStore / GeoTripActors / GeoTripPort / 行程 UI 面板），本文档退役归档；地图标记（marker/group）现行口径以 `docs/project/index.md` 与 `docs/project/domain_gateway.md` 为准。

## 1. 定位与范围

在地图域（geo）现有能力（搜索 / 收藏 / 测距 / 定位 / 指南针 / 比例尺 / 坐标拾取）之上扩展**旅行规划**能力。两个一级能力：

1. **地图标记（Marker）**：收藏点的富化升级——样式、类别、备注、分组、批量操作（首期界面循环单条，独立批量接口延后）、导入导出。是一切的地基。
2. **行程（Trip）**：以标记为站点池的单/多日行程——站点序列、路线规划、按天可视化、顺序调整。

非目标（本期不做）：实时导航（跳转外部导航即止）、多人协同编辑、路线自动优化的高精度 TSP（仅邻近贪心近似）。

## 2. 数据模型（:core，纯 JVM）

### 2.1 GeoMarker（标记）

```kotlin
data class GeoMarker(
    val id: String,            // UUID，迁移时由 favorites 派生
    val lat: Double,           // GCJ-02 归一后坐标（入库存 GCJ-02，与现收藏口径一致）
    val lng: Double,
    val name: String,
    val category: MarkerCategory, // SCENIC / FOOD / HOTEL / TRANSPORT / OTHER
    val color: Int?,           // 用户自定义覆盖色；null = 类别默认色
    val note: String?,         // 多行备注
    val groupId: String?,      // 所属分组；null = 未分组
    val createdAt: Long,       // epoch millis（UTC）
    val updatedAt: Long,       // epoch millis（UTC）
)

data class MarkerGroup(
    val id: String,
    val name: String,
    // 纯标签/文件夹语义：不做天序号、不做排序号——行程顺序的唯一真相源在 Trip.days
)
```

> 标记是纯「站点池」：同一标记可被多个行程复用；顺序一律由 Trip 侧管理，标记侧不存任何顺序语义。

### 2.2 Trip（行程）

```kotlin
data class Trip(
    val id: String,
    val title: String,
    val startDate: LocalDate,  // 纯 JVM java.time，R4 允许
    val days: List<TripDay>,   // 按天组织的有序站点——行程结构的唯一真相源
    val lodgingMarkerId: String? = null, // 住宿锚点：每日路线以其为首尾接线点（null = 无锚点）
)

data class TripDay(
    val dayOffset: Int,        // 0 = startDate 当天，1 = 第二天…
    val title: String?,
    val stops: List<TripStop>, // 当天有序站点
)

data class TripStop(
    val markerId: String,      // GeoMarker.id 引用，同一标记可进多个行程
    val stayMinutes: Int? = null, // 停留时长预留（分钟）；UX 节奏提示延后，字段先立住避免二次迁移
)

data class RouteLegKey(
    val fromMarkerId: String,
    val toMarkerId: String,
    val mode: RouteMode,
)

data class RouteLeg(
    val mode: RouteMode,       // DRIVE / WALK / BICYCLE（BUS 首期不支持，见 §3.2）
    val distanceM: Int,
    val durationS: Int,
    val polyline: List<Pair<Double, Double>>, // GCJ-02 折线
    val plannedAt: Long,       // epoch millis（UTC）
    // 新鲜度双层口径：TTL 30 天仅做 stale 提示与可手动刷新，展示可用性不过期——
    // 无网/超期时已规划路线照常渲染（超 30 天标 stale），不存在「过期即不可用」
)

data class TripRouteCache(
    val legs: Map<RouteLegKey, RouteLeg>, // 懒规划缓存，随 Trip 存取
)
```

**缓存失效规则**：RouteLegKey 为复合值 Key，重排站点时未变化的相邻对继续命中；除 TTL 外，`marker_update` 修改 `lat`/`lng` 时必须失效涉及该 marker id 的所有缓存腿（仅靠 `plannedAt` 感知不到坐标变更）。

**行程变更为纯 reducer**：`trip_update_stops` 的天/站点操作在 `:core` 抽象为（旧 Trip + 操作 → 新 Trip + 受影响 RouteLegKey 集合）纯函数，撤销栈存快照或反向操作——不散落 UI/Actor，保证跨天移点/插入删除/单步撤销可 headless 单测。

### 2.3 持久化与迁移

- 落点：新 typed 端口 `GeoMarkerPort` / `TripPort`（存储实现经 `SettingsRepository` 或独立 KV namespace，UI 零直连，R5）。
- **迁移**：现 `GeoFavoritePort` 收藏 → `GeoMarker`（category=OTHER、groupId=null、追加序号）；一次性迁移逻辑 + KV 中的 schema 版本号（`marker_schema_v1`），旧键迁移成功后保留只读兜底、不静默删除（`// UNCERTAIN:` 是否需要回滚窗，首跑后登记）。**幂等锚点**：以「源收藏 id → 已迁移映射表」判重，中途崩溃重入按 id 跳过已完成条目；迁移窗口内旧收藏新增数据在下一次进入面板时补迁（版本号不升级）。

**引用完整性（marker_delete × Trip）**：标记被行程引用时执行**级联移除**——从所有 `Trip.days[].stops` 剔除该 markerId，并清除涉及它的缓存路线腿；删除反馈明示「已从 N 个行程移除」。不采用禁止删除（误建标记清理是高频操作）与软删除（引入第三种标记状态，复杂度不值）。

**建标去重**：建标/搜索转标/导入落库前三处共用同一去重检查——50m 半径内存在同名或同坐标（<10m）既有标记时提示「附近已有〈名称〉」，用户可选仍创建或取消；不静默合并、不静默拒绝。



## 3. 内核与网关

### 3.1 geo 内核扩展（core/geo/）

- `RoutePlanPort`：路线规划 REST 端口（高德路径规划 API，签名复用 `amapSign`，失败 fail-closed 带机器码 `ERR_ROUTE_*` / `ERR_AMAP_KEY_MISSING`，禁默认值兜底）。首期仅 DRIVE / WALK / BICYCLE；`BUS` 枚举保留但收到即报 `ERR_ROUTE_MODE_UNSUPPORTED`（高德公交返回结构强依赖 city 且换乘段渲染不在首期范围）。
- 距离/耗时汇总计算（Haversine 复用 `geo_distance` 的 `straight` 口径；实际路线距离来自 RouteLeg）。**缺腿兜底**：无缓存/未规划的腿以直线距离 + 按模式经验速度估算耗时，汇总中明确标注「估算」，与已规划腿分列（S4 单测 + S5 真机飞行模式验收）。
- 站点邻近贪心排序（最近邻近似，O(n²)，n≤100 直接算；**起点固定为 `stopIds.first()`**，保证同输入同输出，结果不随重算跳变）。
- **配额保护**：`trip_plan_route` 仅规划缺失/失效腿（RouteLegKey 命中的不重复请求）；多腿连续请求串行执行 + 批间退避，避免 15+ 站点一次全量规划触发高德 QPS 限流；触发限流报 `ERR_ROUTE_RATE_LIMITED`，已成功腿照常入库；**用户可关闭自动补全**（改序后不自动重算，仅手动触发规划）——弱网/漫游不误烧配额。

### 3.2 网关 action（geo 域扩展，契约 1:1 回写 docs/product/geo.md）

| action | 档位 | 说明 |
|---|---|---|
| `marker_add` / `marker_update` / `marker_delete` | W（写门禁） | 单标记 CRUD；W 档只 buildCommand，校验下沉 Actor；`marker_delete` 对被引用标记级联移除（见 §2.3） |
| `marker_list` | R | 支持按 groupId / category 过滤 |
| `marker_import` / `marker_export` | W / R | JSON + GPX + KML 三格式（KML 同 GPX 强制 WGS-84，coordinates 为 lng,lat 序）；GPX/KML 编解码边界强制 WGS-84 ↔ GCJ-02 转换（§3.3）；导入 fail-closed，错误码全集见 §3.3 |
| `group_add` / `group_update` / `group_delete` | W | 分组 CRUD；删除分组时组内标记回落未分组 |
| `trip_create` / `trip_update_stops` / `trip_delete` | W | 行程创建 / 天与站点序列调整 / 删除（站点退回标记池） |
| `trip_list` / `trip_get` / `trip_summary` | R | 行程列表 / 详情 / 单日汇总 |
| `trip_plan_route` | **W** | 路线规划涉及外部 REST 调用 + 写路线腿缓存（副作用），定 W 档；配额策略见 §3.1 |

批量操作（`marker_batch_*`）**不进首期**，S2 后迭代；首期批量由 UI 侧循环调单条 action 实现。

### 3.3 导入导出与坐标边界

- 内部存储保持 GCJ-02 单一口径不变；**GPX 编解码边界强制转换**：导出 GCJ-02 → WGS-84（GPX 规范强制 WGS-84，直出会偏 300–700 米）、导入 WGS-84 → GCJ-02，转换复用 `CoordConvert` 离线算法；
- JSON 格式自带显式 `coordSys: "GCJ-02"` 字段，无歧义；
- 错误码全集（geo.md 同步枚举）：`ERR_MARKER_IMPORT_FORMAT_INVALID` / `ERR_MARKER_IMPORT_COORD_OUT_OF_RANGE` / `ERR_MARKER_IMPORT_EMPTY_FILE` / `ERR_MARKER_IMPORT_PARTIAL`（部分成功，结果列明跳过条目与原因）/ `ERR_ROUTE_MODE_UNSUPPORTED` / `ERR_ROUTE_RATE_LIMITED` / `ERR_ROUTE_*`（网络与解析，沿用 fail-closed 口径）。

新增 action 需同步：`CategoryToolFace` 注册、`docs/product/geo.md` 契约、`contract-freeze.md` 对账断言、能力页域卡（桥侧自动注册）。

## 4. UI 层（:app，Compose）

- **标记样式渲染**：marker 按类别/颜色/序号绘制（普通标记=类别图标+色点；行程站点=序号徽标，按天着色）。
- **信息卡**：点击 marker 弹底部卡——查看/编辑/删除/加入行程/分享坐标。
- **建标流程**：现有 pickMode 扩展「拾取→建标」；长按图面快捷建标。
- **标记面板**：GeoScreen 悬浮面板新增「标记」档——分组列表、显示/隐藏开关、批量入口。
- **行程视图**：按天分色 polyline + 站点序号 marker；单日汇总卡（总里程/总耗时，数据来自 `trip_summary` 投影）。
- **写路径纪律**：全部经 `CommandGateway.dispatchUser`（R1）；UI 只消费 `MarkerView`/`TripView` 类型化投影（R2/R5）；图标资源与平台判断不进 :core（R4）。
- **UI spec 回写**：地图相关新交互按「安静纸面」口径回写 `docs/project/ui-paper-spec.md` §5（扩展必须回写 spec 防漂移）。

## 5. 实施切分（S 序）

| 阶段 | 内容 | 验收 |
|---|---|---|
| S1 | GeoMarker/MarkerGroup/TripStop 模型 + GeoMarkerPort + favorites 幂等迁移 + 网关 CRUD action | :core headless 单测全绿；迁移后旧收藏无损呈现；去重检查单测 |
| S2 | UI marker 渲染升级 + 信息卡 + 建标流程 + 搜索结果转 Marker（POI 名称/类别预填）+ 50m 去重提示 + 行程聚焦模式（选中行程时弱化非行程点、一键只看当前天） | 真机：建/改/删/分组与类别显隐；搜索→存标闭环 |
| S3 | 导入导出（JSON/GPX）+ 导入前预览（条数/非法点清单），冲突默认另建+去重提示 | fail-closed 校验单测 + 真机往返导入导出 |
| S4 | Trip 模型 + trip_* action + RoutePlanPort + 跨天移动站点 + 插入/删除后相邻腿自动重算（显式验收）+ 单步撤销 + 住宿锚点（行程级引用住宿标记，每日路线以其为首尾接线点） | headless 单测 + 契约对账 |
| S5 | 行程视图 UI（分天 polyline / 序号 / 汇总卡 / 顺序调整）+ 行程文本摘要分享 + 无网时展示缓存内已规划路线（超期标 stale 不过期）+ 缺腿直线兜底标注「估算」的验收链路 | 真机端到端（含飞行模式）；门禁 gradle 编译 + 单测 |

延后项（下一期评估）：批量改属性（颜色/加入行程）、导入冲突逐条确认 UI、停留时长 UX（节奏提示/时间窗排程）、行程复制/模板化、公交模式。

## 6. 决策日志

- 2026-12-21：标记先于行程（S1→S2 在前）——标记是行程的站点池，反向依赖不成立。
- 2026-12-21：marker 坐标沿用 GCJ-02 单一口径，不做 WGS-84 双存（与现收藏及高德系一致，避免双源漂移）。
- 2026-12-21：路线规划走高德路径规划 API，与现 amapSign/静态图同栈；不引入第二地图供应商。
- 2026-12-21（评审修订）：行程结构唯一真相源 = `Trip.days`（TripDay 按天分组），标记侧删除 sortNo/dayNo——解耦「站点池」与「行程顺序」，支持标记多行程复用。
- 2026-12-21（评审修订）：路线腿缓存 Key 改复合值 `RouteLegKey(from,to,mode)`，弃下标 Key（插入/删除会错位命中）；`marker_update` 改坐标强制失效涉及腿。
- 2026-12-21（评审修订）：GPX 边界强制 WGS-84 ↔ GCJ-02 转换（GPX 规范强制 WGS-84），内部存储口径不变；JSON 带 `coordSys` 显式字段。
- 2026-12-21（评审修订）：`marker_delete` 对被引用标记级联移除（弃禁止删除与软删除）；`trip_plan_route` 定 W 档（带外部调用+缓存写副作用）；`BUS` 移出首期；批量 action 移出首期。
- 2026-12-21（体验评审）：建标三入口共用 50m 去重检查（提示不静默合并）；TripStop 预留 stayMinutes（UX 延后字段先立）；住宿锚点行程级引用（贪心排序首尾接线，避免多日游绕路）；聚焦模式解决标记与行程同屏图标冲突。
- 2026-12-21（体验评审）：延后清单定界——批量改属性/导入逐条确认/节奏提示/行程模板化/公交；首期批量=多选后界面循环单条 action，非逐次点卡。
- 2026-12-21（开工前抹平）：缓存 TTL 双层口径（展示可用性不过期、30 天仅 stale 提示）；Trip 补 lodgingMarkerId 住宿锚点字段；行程变更为纯 reducer（旧 Trip+操作 → 新 Trip+受影响 RouteLegKey 集合，撤销栈存快照）；缺腿直线兜底标注「估算」进 S4/S5 验收；自动补全可关闭防弱网烧配额。版本冻结进 S1。
- 2026-12-22（交互裁决）：标记数据录入源头回归地图本体——浮钮「建标」入口（pickMode=marker）+ 长按图面直接落点弹框（MarkerEntryDialog），面板表单录入入口退役、面板回归纯管理；交互契约回写 ui-paper-spec.md §5。
- 2026-12-22（裁决汇总，源自真机走查）：
  - 落点入口收敛：长按 + 点 POI（完整版 SDK `setOnPOIClickListener`）为唯一建标入口，浮钮建标钮退役；POI/逆地理名称预填 + 弱网 3.5s 超时兜底弹框（预填是增强非阻塞条件）。
  - 测距收敛地图浮钮 + 多点化（去 2 点上限，逐段+总距走 notice 胶囊），面板测距 tab 退役。
  - 收藏入口收敛：搜索结果直接弹 MarkerEntryDialog（预填），面板新建表单退役（仅编辑态渲染）。
  - 行程入口退役：人类界面零暴露（面板仅「标记」tab），core 工具面（trip 7 action）与 GeoTripPort 数据层保留——无头红线口径同路线退役。
  - SDK 升级：高德完整版 3D SDK 10.0.600（Maven）；完整版强制隐私合规前置（`MapsInitializer.updatePrivacyShow/updatePrivacyAgree`，errorCode 555570）。
  - 视觉：底图定 MAP_TYPE_NORMAL 亮瓦片（夜间瓦片对比度过低，2026-11-14 夜间样式裁决作废；10% 蒙层移除）。
  - 分组「仅看」互斥模式（soloGroupId，优先于逐组隐藏，类别隐藏叠加）。
  - 数据面增强：marker 加 `visited` 轻属性；KML 导入导出（WGS-84 边界 + lng,lat 序）。

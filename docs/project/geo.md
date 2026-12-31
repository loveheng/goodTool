---
status: draft
updated: 2026-12-23
---

# goodTools · 个人地理标注增强设计

## 1. 背景与定位

个人使用场景（自驾/徒步探路、探店、钓鱼露营、看房记录、地理笔记）下的地图标注增强。设计原则 = **个人版减法**：无团队权限、无审批流、无冲突合并；重心在轻快打点、数据自主可控、跨设备可迁移。

2026-12-23 需求评估结论：geo 域现有 25 action 已覆盖需求约六成（标记 CRUD/分组/导入导出 JSON+GPX+KML/行程编排/测距/罗盘）。本设计只补真缺口，不重复造已有能力。

## 2. 现状基线（引用，不复制）

- 工具面与代码落点：`docs/project/index.md` 域表（GeoMarkerTool/GeoTripTool/GeoTool，25 action）。
- 交互裁决现行口径：`docs/project/trip-plan.md` §6（长按+POI 双入口、测距浮钮多点化、行程入口退役等）。
- 产品能力面：`docs/product/geo.md`（⚠ Flutter 时代旧文，仅存档线索级依赖——L1；以代码为准）。

## 3. 需求裁决

| 需求项 | 裁决 | 理由 |
|---|---|---|
| SQLite/SpatiaLite 迁移 | **不做** | 个人几千点量级 JSON/KV 全量加载毫秒级；迁移只增运维复杂度。触发条件：>1 万点或启动可感知变慢 |
| 标注自动挂天气 | **不做** | 破坏「标注是纯静态数据」简洁性；需要时手动调 weather 域 |
| 语音速记转文字 | **砍掉** | 依赖在线转写服务，与「数据归自己」定位冲突；最多保留纯本地音频，暂不排期 |
| 面标注（多边形/圆） | **缓做** | 面积周长纯算简单但顶点编辑 UI 不便宜；个人频率低。登记延后清单 |
| 自动挂海拔/时间戳 | **P2 随轨迹做** | 时间戳已有；海拔随轨迹采样的海拔记录一并落 |
| MBTiles/PMTiles 离线底图 | **缓做（最后）** | 最大工程项（瓦片渲染/下载管理/配额）；城市场景在线瓦片够用，徒步场景才刚需 |
| WebDAV 云备份 | **P3** | 第一期以「导出即备份」（现有 export + 系统分享）过渡 |
| GPS 轨迹录制 | **做（核心新增）** | 唯一需要新子系统（前台服务/耗电/权限）的需求项，价值最高 |
| 地理相册 | **做（P3 首项）** | 沙盒存图 + marker 挂附件路径，比轨迹简单 |
| 同步状态机（draft/pending_sync/synced/conflict）+ 断点续传 + 冲突合并 UI | **否决** | 单用户零服务器架构下不存在「条目级同步」——P3 WebDAV 是文件级快照备份，无远端条目可冲突；多人并发编辑（版本号+乐观锁）同理无场景 |
| 创建人字段 | **否决** | 单用户无归属歧义；创建时间已有 |
| 结构化动态表单（按类型切字段/必填校验/草稿暂存） | **缓做** | 个人场景固定字段（名称/类别/备注/星级）已够；模板化表单等消费需求出现再评估 |
| 状态字段（待核查/处理中/已完成工作流） | **裁剪** | 保留 `visited`（已有「已去/想去」）；工作流状态是团队巡检语义，个人不需要 |
| 顶点编辑/拖拽/吸附 | **缓做（随面标注）** | 吸附与顶点编辑是面绘制的伴生能力，面标注缓做则一并缓 |
| CSV 导入导出 | **否决** | CSV 无坐标系语义与字段契约，是偏移事故之源；GeoJSON/KML/GPX 已闭环 |
| 坐标系显式记录 | **已有，确认** | 数据模型带 `coordSys` + GPX/KML 边界强制 WGS-84↔GCJ-02 转换，坑点已防 |
| 离线语音/视频附件 | **维持原裁决（砍）** | 语音转写依赖在线服务；视频体积与个人场景不匹配；照片足够 |

## 4. 功能设计

### 4.1 P1 补齐（小刀，全部零结构性风险）

| 项 | 设计 | 落点 |
|---|---|---|
| 屏幕中心准星打点 | 建标入口加准星模式：地图中央固定准星 + 相机跟随，确认钮落点——单手比长按精准；与长按/POI 双入口共用 MarkerEntryDialog | `AmapMapCanvas` 相机回调 + `GeoScreen` 浮钮 |
| 星级评分 | Marker 加 `rating: Int?`（1~5，可空）；add/update 参数 + JSON/GPX/KML 往返保真（GPX 放 `<rating>` 扩展节点，非标字段容忍丢弃） | `GeoMarker` 模型 + Codec |
| 本地标记全文搜索 | `marker_search(keywords)`：标题/备注子串匹配（大小写不敏感），返回过滤清单；UI 标记面板顶部过滤框 | `:core` 纯算 + GeoMarkerTool |
| 附近筛选 | `marker_near(lat, lng, radiusMeters?)`：Haversine 距离排序返回（纯本地算，无网络）；UI chip「5km 内」快捷档 | 同上 |
| 外部导航调起 | 标记信息卡动作加「导航」：高德/腾讯 URI 直传 GCJ-02；**百度 URI 必带 `coord_type=gcj02` 参数（BD-09 与 GCJ-02 不同系，直传偏移数百米）**；均未安装时降级标准 `geo:lat,lng?q=<name>` Intent 由系统分发给可选地图应用——不报错硬失败 | `:app` Intent（平台层） |
| GeoJSON 导出 | `marker_export` 格式加 `geojson`（FeatureCollection，WGS-84 边界，与 GPX 同口径） | `GeoMarkerCodec` 增量 |

### 4.2 P2 GPS 轨迹录制（核心新增）

- **采集（:app 平台层）**：前台服务（复用 `McpForegroundService` 通知通道模式）+ FusedLocation 采样——移动中 5s/5m 自适应间隔，静止自动降频；权限缺失 fail-closed 拒录并提示（不伪造轨迹）。
- **推演（:core 纯算，可 headless 单测）**：`TrackMath`——Haversine 里程累加、耗时/平均配速、海拔爬升（累计 ascent，过滤传感器噪声抖动阈值）、RDP 抽稀出图（复用现有 `rdp`）。
- **数据模型**：`GeoTrack(id, title, startedAt, endedAt, points[lat,lng,ele?,t], stats, coordSys)`；**存储口径与 GeoMarker 一致 = GCJ-02**（`coordSys` 显式字段；FusedLocation 原生 WGS-84 在采集入口经 `CoordConvert.normalize` 一次性转换后入库，TrackMath 推演与折线渲染全程同系零转换）；Kv 持久化同 GeoMarkerStore 口径；轨迹与标记解耦，POI 关联 = marker 加可选 `trackId` 引用（删轨迹标记独立存活）。
- **防杀进程纪律**：录制中采集点**增量落盘**（每 10 点或每 30 秒 append，不等 `track_stop` 一次性写）；启动时检测到未闭合录制会话（有 startedAt 无 endedAt）→ 状态机标 `UNCLOSED` 并在地图页给「恢复录制 / 结束并保存 / 丢弃」三选一——不静默续录也不静默丢弃。
- **导入边界纪律**：外部软件标准 GPX/GeoJSON 导入无 `rating`/`tags`/`expiresAt` 扩展字段时置默认值（null/空表），不覆盖现有同 ID 条目的扩展字段。
- **UI**：地图浮钮「录制」钮（启停）；录制中常驻胶囊（里程/耗时/点数）；结束后轨迹入库并上图（折线复用现有 polyline 通道）。
- **Action 契约草案**：

| action | 档 | 说明 |
|---|---|---|
| `track_start` / `track_stop` | W | 启停录制；服务由 :app 端口承载，core 只管状态机与落库 |
| `track_pause` / `track_resume` | W | 中途暂停/继续（状态机加 `PAUSED`，服务区用餐/徒步休息不拆碎轨迹；暂停期间停采样停落盘，增量落盘逻辑复用） |
| `track_list` / `track_get` | R | 轨迹清单 / 全文（含 stats 与抽稀后点集） |
| `track_delete` | W | 删除轨迹（标记引用回落 null） |
| `track_export` | R | GPX `<trk>`/`<trkseg>` 输出（WGS-84 边界，同 marker_export 纪律） |

- **录制中顺手打 POI**：录制胶囊常驻「记个点」钮 → 复用 MarkerEntryDialog（长按/POI/准星同款），保存时自动带入当前 `trackId`——复盘时轨迹与点位天然关联，四项补足里优先级最高。
- **延后**：`track_import`（外部 GPX 路书读入为只读参考线）——涉及参考线渲染通道与语义区分，按实际需求再立项。

### 4.3 P3 地理相册 + 备份

- **带定位照片墙**：拍照/选图存 app 沙盒目录，marker 加 `attachments: [path]`（相对路径，随导出走可选打包）；地图缩放聚合泡泡（带数字）为纯 UI 增量。导出附件打包 zip 为独立子项（GPX 不携带二进制，与标准格式解耦）。**图片压缩 + 缩略图分离 + 存储预警**（原图不入库，防存储膨胀——采纳外部评估坑点）。
- **WebDAV 自动备份**：第一版先做**本地 ZIP 导出**（store 快照 JSON + 缩略图/原图，手动丢微信文件助手/网盘即可容灾，零服务配置）；WebDAV 自动化在其后；凭据入 SecretStore（R5），明文不入 context/与代码。
- **离线底图**：最后评估；落点若做 = 瓦片下载管理与 MBTiles 渲染层单独出设计稿（本稿不定案）。

### 4.4 个人地理资产化（数据模型口子，2026-12-23 需求二次评估采纳）

旅行标注升级为「可复用的个人地理资产」的三个数据口子：

1. **实体与行程解耦——已有，维持**：marker 本身即实体（不挂 trip_id 死绑），trip/track 均以可选 id 引用（`TripStop`/`trackId` 先例），同一点可同时进「某次行程」与「常去库」。不新增 Place 本体——marker 已经是 Place。
2. **多维标签 `tags: [String]`（P2 落地）**：在现有 MarkerGroup 单分组之上叠加自由多标签（`#咖啡` `#适合办公` `#京都`），标签即检索维度，不建独立实体（对齐收藏夹「按值派生分组」口径）；`marker_search` 扩展标签匹配。分组（空间归档）与标签（横向复用检索）互补不互替。
3. **有效期 `expiresAt: Long?`（P2 落地，随 tags 同批）**：临时标注（施工/封路/快闪店）带过期时间；到点不过滤删除（个人数据不静默销毁），仅在检索/推荐中降权并列表标记「已过期」，手动清或一键过滤。
4. **「沉淀」先行，联动缓做**：先做好一键「收藏到常驻库」（`soloGroupId`/常访过滤已具雏形）；跨 App 自动化、日程联动、消费复盘反哺等均登记延后清单，等数据攒厚了再做。

### 4.5 界面口径（2026-12-23 四项裁决定案，视觉 SSOT 同步 ui-paper-spec §5）

- **四区布局**：顶部搜索/筛选浮层（搜索框 + 单行 Chip 条：5km 内/未去/已过期/高频 tags——**2026-12-23 裁决改回顶部**，作废底栏归一的搜索位置条款）；中央全屏画布；右下浮钮列 **4 钮**（罗盘指北/加/减/**准星打点**——定位回中维持退役、分组显隐在面板）；底部抽屉 + 状态胶囊。地图 ≥80% 可视，控件全浮层，高频操作压拇指热区。
- **准星打点模式（S1 第三落点入口）**：进入态隐藏其他浮钮防误触；中央固定准星「拖动上抬、停定落下」微动效；底栏极简「取消/在此打点」两大钮 + 一行实时坐标微字；与长按/POI 共用 MarkerEntryDialog。
- **MarkerEntryDialog 底部半屏弹窗**：字段按频率排序——名称（自动聚焦）→ 分组 + 星级 → 历史常用标签 Chip 快选（右侧 `+ 新标签`，不手打 #）→ 备注（默认 2 行折叠）。
- **标记信息卡**：首屏只放当场决策信息（标题/星级/距我直线距离/想去-已去胶囊）；动作横排 ≤4：**导航**（中性高对比，无主色——语义色零豁免）/编辑/分享/更多（含删除）；第二层：分组、tags、备注、trackId 轨迹链接、已过期灰标（不隐藏）。
- **轨迹录制胶囊（S2）**：贴底部安全区——左侧**录制实心黑点/暂停灰点**（形状区分，无红点豁免）+ 耗时/里程/点数（mono 等宽轨），右侧暂停/顺手打点（自动填 trackId）/结束；UNCLOSED 会话恢复 = 顶部非阻断提示条（复用 `UndoNoticeBar` 模式，「检测到上次未结束的轨迹（XX km）」+ 恢复/保存/丢弃）。
- **视觉降噪**：visited 点透明度 50~60% 或低饱和；已过期图标灰化保留可点；轨迹线走 `AppTheme` 新 token（`trackLine`，与主干道高反差）4~5dp + 1dp 白描边；浮层高不透明底色 + 细描边/轻阴影（强光可读，不搞毛玻璃）；空态直白文案 + 「清除筛选」钮，无大插画。

## 5. 架构落点与红线映射

| 红线 | 落法 |
|---|---|
| R1（UI 禁直连 repo 写） | 轨迹启停/星级/删除全部走 `CommandGateway.dispatchUser`，UI 只读 store 投影 |
| R4（core 禁 Android） | `TrackMath`/搜索/GeoJSON 编解码纯 JVM；前台服务、Intent、存储 I/O 全在 :app 适配层 |
| R7（禁绕网关） | 新 action 经 `CategoryToolFace` 注册，装配只改 `ToolFaceAssembly.buildDefaultToolFace` 单点 |
| 装配纪律 | HTTP 调试通道与 Binder 生产通道共用同一份装配，新增 track_* action 两通道自动生效 |

## 6. 实施切分与验收

| 切分 | 内容 | 验收 |
|---|---|---|
| S1 P1 补齐 | 准星打点 / rating / marker_search / marker_near / 外部导航 / GeoJSON | gradle 三件套全绿；导入导出往返保真单测（含 rating 与 geojson）；真机长按/POI/准星三入口回归 |
| S2 轨迹录制 | 前台服务 + TrackMath + track_* 8 action（含 pause/resume）+ 录制 UI + 录制中带 trackId 打 POI | TrackMath headless 单测（里程/配速/爬升/抽稀确定性）；模拟器走一圈里程单调递增；权限拒绝 fail-closed 不录；杀进程后未闭合会话恢复/丢弃三选一断言；增量落盘断言（杀进程最多丢一个批次）；暂停期间不采样不落盘 |
| S2.5 资产化口子 | `tags` 多标签 + `expiresAt` 有效期 + 组合筛选（搜索×附近×标签×visited 一组查询复合参数，UI chips 拼参零新增 action）+ 历史常用标签 Chip 快选 UI（不手打 #） | 模型往返保真单测；标签检索/组合筛选 headless 单测；过期降权不过滤删除；tags/expiresAt/rating 三格式（GPX extensions/GeoJSON/KML）导出导入往返保真；准星模式落点命中 50m/10m 去重提示 |
| S3 相册与备份 | attachments + 照片墙 + 聚合泡泡 + 本地 ZIP 备份 + WebDAV | 沙盒路径不随导出泄漏；备份含 store 快照 + 附件清单；凭据仅 SecretStore；断链容错（缺文件显占位图 + 一键清理失效路径，列表不崩）；ZIP 分享包可选剥离照片 EXIF（GPS/设备信息） |
| 延后清单 | 面标注（多边形/圆+面积周长）、离线底图（MBTiles）、语音音频便签 | 触发条件见 §3 裁决表 |

## 7. 决策日志

- 2026-12-23：个人版减法定案——不做 SQLite 迁移/自动挂天气/语音转写/面标注（裁决理由见 §3）；核心新增只有 GPS 轨迹录制一个新子系统。
- 2026-12-23：轨迹与标记解耦——marker 挂可选 `trackId` 引用而非归属，删轨迹标记独立存活（对齐 group_delete 不级联的既有口径）。
- 2026-12-23：海拔不做 DEM 离线查表，直接采设备传感器 `hasAltitude`读数，缺失置 null 不估算（fail-closed，杜绝编造数据）。
- 2026-12-23：本设计稿挂载 geo epic（替换原 `docs/product/geo.md` 挂载指针）；产品文档保持 Flutter 时代存量、不随本稿同步——待 P1 动工时按 docs-spec 重写或墓碑。
- 2026-12-23（需求二次评估）：定位收口为「辅助日常使用的个人标注工具」——采纳个人地理资产化三口子（实体解耦维持现状 + tags 多标签 + expiresAt 有效期，P2 落地）；否决离线行业版同步体系（状态机/冲突合并/乐观锁/创建人/CSV）——单用户零服务器下无条目级同步与并发场景，WebDAV 文件级备份即终点；工作流状态字段裁剪为保留 visited。
- 2026-12-23：反哺联动（日程推荐/消费复盘/跨 App 自动化）全部登记延后清单——先沉淀后联动，等 tags 数据攒厚再评估；分享场景的公开/私人脱敏边界依赖已有 `PII_MASK_LOCATION` 全局规则，标注层不另设字段。
- 2026-12-23（设计稿外评审回写，六条全采纳）：①GeoTrack 存储口径定死 GCJ-02（与 GeoMarker 同系，WGS-84 入库前一次性转换）+ 增量落盘（10 点/30 秒）+ 未闭合会话恢复三选一；②百度 URI 必带 `coord_type=gcj02` + `geo:` 通用 Intent 兜底；③扩展字段（rating/tags/expiresAt）外部导入默认值不覆盖 + S2.5 三格式往返验收；④S2 action 计数笔误 5→6；⑤S2.5 加历史标签 Chip 快选；⑥备份第一版 = 本地 ZIP 导出，WebDAV 随后。
- 2026-12-23（轻量补足四点终审）：采纳 pause/resume（track_* 增至 8 action）+ 录制中带 trackId 打 POI（四点中优先级最高）进 S2 正稿；组合筛选进 S2.5（零新增 action，查询复合参数）；断链容错 + EXIF 剥离降为 S3 验收条目；track_import（外部 GPX 参考线）登记延后——按「遇到再立项」口径，不预建渲染通道。
- 2026-12-23~24（模拟器自动化收口）：冻结契约 49→59→57 两刀——①导入/导出整体退役（UI+MCP action+错误码同步撤，未来做整 app 备份）；②地图备份整体退役（BackupExporter/BackupZip 纯函数保留供未来复用）；SSOT 修正——测距入口恢复「测距」tab（浮钮仅激活打点致 GeoMeasureCard 不可达）；准星打点退役（第四条冗余建标入口，浮钮换「回到当前定位位置」）。
- 2026-12-24（用户裁决三连）：①标记收藏极简化——只要增删改查，图片走图库 URI（takePersistableUriPermission 持久读权），AttachmentStore 沙盒整体退役；②照片与收藏解耦——GeoPhotoLayer（MediaStore 最近 200 张+EXIF GPS wgs84→gcj02+浮钮开关 fail-closed）；③满滑即删+无确认+无撤销（CollapsibleBlockShell；删除钮可达性树恒 6px 露出条，UI 自动化勿走左滑手势）。
- 2026-12-24（交互增强定案）：类别节头 solo（与分组 solo 同构，地图/列表同源过滤，折叠降级尾部箭头）；编辑表单内联条目正下方（列表末尾全局表单退役）；测距打点底部操作条（保存即清场防折线叠加）；测距结果持久化 GeoMeasure（上限 50 条/50 点，专用琥珀序号圆标+段距标签）。
- 2026-12-25（SDK 版本治理）：低版本 aar 轮次基础设施 `-Pamap3dmapVersion` gradle 属性切换（默认 11.3.300 真机基线不动；低版本自动补 search 9.7.1，禁挂 location 防双源）；completeCodeCompat 按名反射（9.8.3 getter 为 getcompleteCode 非 JavaBean）。
- 2026-12-30（两风险裁决 A，用户拍板）：KV 损坏自愈 ReplaceFileCorruptionHandler（损坏清空重建换启动可用，geo_markers 同文件代价已记）；罗盘方位胶囊补 UI（compassText/compassAzimuth 死状态转正，needle 随方位旋转，contentDescription 可桥采）。
- 2026-12-31（发布与竞态修复）：v0.1.5 (59) 发布链全绿上 R2（bump→预检→dry-run→发布，同版本码竞态修复重发）；罗盘首读竞态——离场 releaseCompass 复位缓存致重进页首读必空，readCompass 短轮询 ≤600ms 修复；模拟器镜像无 TYPE_ROTATION_VECTOR，fail-closed「无磁力计读数」为正确行为。
- 2026-12-31（桥侧整改）：调试桥 Dialog/Popup 独立窗口语义采集落地——多根树按根序编号路径防 stableId 碰撞；窗口枚举分层（直呼 stub→getViews 本镜像已删→mViews 字段反射命中；hidden-API 政策仅拦反射/JNI，方法 blocklist ≠ 字段清单）；桥库 Robolectric 4.12.2→4.18.1（targetSdk 37 超 maxSdk 34）。
- 2026-12-31（维护态移交）：台账 #8 尾项（画布 native 层语义不可达 + 注入手势怪癖）转办 misc——自动化需求驱动才修；FGS 夜间观察锚点 2026-12-31 09:04 在册（明晨核对 pid/isForeground/通知/拉回四项）。



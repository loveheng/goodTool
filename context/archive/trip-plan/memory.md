---
dev-loop: memory
format: v1
epic: trip-plan
total-merged: 1
last-merge: 2026-12-23
state: maintenance
---

# trip-plan

- [挂载] docs/project/trip-plan.md

## 要点

- S1-S5 全量落地（2026-12-21~22）：GeoMarker/MarkerGroup/Trip/TripDay/RouteLeg 模型 + Kv/InMemory 双 Store；geo 域扩至 25 action（marker CRUD + group CRUD + export/import JSON/GPX/KML + trip_* 7）；GeoMarkerPort/GeoTripPort（app 层读 store 写 dispatchUser）+ GeoMarkerCard/GeoTripCard；W 档只 buildCommand 校验下沉 Actor（R1/R5/R7 全程）。
- 结构裁决：行程唯一真相源 = Trip.days；腿缓存 RouteLegKey 复合 Key + 坐标变更失效；GPX/KML 边界强制 WGS-84↔GCJ-02；marker_delete 级联行程剔除；trip_plan_route W 档（串行+退避+缺腿直线兜底标估算）。
- 交互裁决（详录 docs/project/trip-plan.md §6）：建标 = 长按 + POI 点击双入口弹框（浮钮/面板表单退役）；测距 = 浮钮多点化 + 胶囊报距；收藏入口 = 搜索结果直接弹框；行程入口退役（人类界面零暴露，core 工具面与数据层保留）；分组 solo「仅看」互斥。
- 环境坑：完整版 3D SDK 10.0.600 强制隐私合规前置（updatePrivacyShow/Agree，555570 报错=地图空白根因）；MAP_TYPE_NORMAL 亮瓦片裁决（夜间瓦片对比度过低，旧夜间样式裁决作废）；Lite3d 无 POI 监听已迁完整版。
- 呼吸光圈失效句柄防御（AmapMapCanvas try-catch + 置 null 停帧）；GeocodeSearch 弱网 3.5s 超时兜底弹框。

## 断点
- [断点] 已完结：行程（trip）功能已于 2026-12-24 整体移除（trip_* action/TripStore/GeoTripActors/GeoTripPort/行程 UI 面板），挂载文档已退役为墓碑；功能真退役晋级终态

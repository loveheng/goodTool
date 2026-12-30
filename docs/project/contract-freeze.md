---
status: active
updated: 2026-12-30
---

# 契约冻结清单（S1-1）

> ui-rewrite S1-1 产物：UI v2 施工期间视为冻结的对外契约面，配套机械对账断言（`core/src/test/.../ContractFreezeTest.kt`）逐节 1:1 对账——断言挂即契约漂移，改契约须同轮改本清单 + 断言并在 devlog 留痕。

## 1. MCP 工具面（47 action）

四类工具经 `ToolFaceAssembly.buildDefaultToolFace` 单点收口为 1 个 McpToolFace；action 名 = `override val name` 字符串：

| 工具类 | action |
|---|---|
| MathTool（4） | `calc_eval` `unit_convert` `unit_list` `list_stats` |
| GeoTool（27） | `geo_compass` `geo_current` `geo_distance` `geo_geocode` `geo_ip_locate` `geo_reverse` `geo_route` `geo_search_poi` `geo_static_map` + `marker_add`(W) `marker_update`(W) `marker_delete`(W) `marker_list` `group_add`(W) `group_update`(W) `group_delete`(W)（S1）+ `marker_export` `marker_import`(W)（S3）+ `marker_search` `marker_near`（geo S1，契约 = docs/project/geo.md §4.1）+ `trip_create`(W) `trip_update_stops`(W) `trip_delete`(W) `trip_list` `trip_get` `trip_summary` `trip_plan_route`(W)（S4，契约 = docs/project/trip-plan.md §3.2） |
| WeatherTool（2） | `weather_air` `weather_forecast`（2026-12-25 淘汰 `weather_indices` / `weather_astronomy` / `weather_minutely`：AI 低频不依赖，UI 未引用） |
| SystemPimTool（15） | `time_now` `calendar_date_calc` `calendar_date_diff` `calendar_feeds` `calendar_marker_add` `calendar_marker_delete` `calendar_marker_list` `calendar_month_grid` `calendar_query` `calendar_refresh` `calendar_resolve_date` `calendar_subscribe` `calendar_tz_convert` `calendar_unsubscribe` `calendar_workdays_between` |

W 档写命令 5 个（`CALENDAR_WRITE_ACTIONS`，action 名 = `CommandGateway.admits` 键，fail-closed）：`calendar_subscribe` `calendar_unsubscribe` `calendar_refresh` `calendar_marker_add` `calendar_marker_delete`。

## 2. 错误码（两族）

**域错误码（`ERR_*` / 工具错误返回 `code` 字段）**：`ERR_INVALID_URL` `ERR_INVALID_ARGUMENT` `ERR_PARSE_FAILED` `ERR_RATE_LIMITED` `ERR_NETWORK` `ERR_LOCATION_UNAVAILABLE` `ERR_CITY_NOT_FOUND` `ERR_FEED_NOT_FOUND` `ERR_MARKER_NOT_FOUND` `ERR_RANGE_TOO_WIDE` `ERR_AMAP_KEY_MISSING` `ERR_AMAP_API` `ERR_AMAP_TIMEOUT` `ERR_AMAP_NETWORK` `ERR_WEATHER_UNKNOWN` `ERR_WEATHER_KEY_MISSING` `ERR_WEATHER_UNAUTHORIZED` `ERR_WEATHER_HOST_MISSING` `ERR_WEATHER_HOST_INVALID` `ERR_CALENDAR_UNKNOWN` `ERR_CALENDAR_PERMISSION` `ERR_CALENDAR_SOURCE_UNAVAILABLE`

**通用结果码（工具/Actor 返回 `status` 值）**：`INVALID_ARGUMENT` `MISSING_ARGUMENT` `PERMISSION_DENIED` `NOT_FOUND` `DIVISION_BY_ZERO` `MATH_DOMAIN_ERROR` `UNKNOWN_UNIT` `UNMATCHED_PARENTHESIS` `UNEXPECTED_TOKEN` `PII_MASK_PHONE_EMAIL`

## 3. Binder 帧协议（app/McpBinderService.kt）

- 通道 = Binder 直连 `McpServer.handleJsonRpc`，JSON-RPC 帧透传，协议面 = initialize / tools/list / tools/call。
- **F1 分流**：宿主回调在线且 method=tools/call → 立回 `_async` 占位帧，真实结果经 `onEvent` 推同 id 终帧（规避宿主 5s Binder 预算）。
- **B1 兜底**：非 tools/call 与回调缺失走同步路径，per-call ≤5s 超时（超时回 JSON-RPC `-32000`；dispatch 异常回 `-32603`）。
- 服务标识：SERVER_ID=`goodtools`，SERVER_TITLE=`GoodTools`。

## 4. 端口面（core/ports/，9 Port）

`BinderStatusPort`（2026-12-30 扩列：Binder 通道连接状态端口，服务写/调试页读，断连透出）`CalculatorPort` `CalendarPort` `CalendarSnapshotPort` `GeoLbsPort` `GeoPort` `GeoLastLocationPort` `WeatherPort` `OfflineMapPort`——UI（:app）只消费类型化投影，端口签名冻结（R2/R5 红线载体）。

## 5. 版本源（仓库根 `version.properties`）

唯一版本源：`versionName` / `versionCode` 两键；bump-version 双写、release-r2 优先读、:app 构建读取。当前 0.1.4 (53)。

## 6. 机械对账断言

落点 `core/src/test/kotlin/com/goodhub/goodtools/core/ContractFreezeTest.kt`，五节 1:1：①47 action 名单 ②W 档 5 命令 = CALENDAR_WRITE_ACTIONS ③错误码两族全集 ④ports/ 目录 9 文件 ⑤version.properties 两键存在。

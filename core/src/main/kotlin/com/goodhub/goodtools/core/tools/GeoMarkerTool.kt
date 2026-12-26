// 地图标记网关 action（trip-plan S1）：marker_list（R 档直读）+ marker/group CRUD
// （W 档只 buildCommand，鉴权与派发由 CategoryTool 网关执行——G3 / 无头红线 R7；
// 校验下沉 GeoMarkerActors）。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.mcp.SubAction
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.service.GeoMarkerActions
import com.goodhub.goodtools.core.service.GeoMarkerStore
/** W 档基类：execute 恒抛（R 档入口对 W 档物理不可达），isWrite 恒 true。 */
internal abstract class GeoMarkerWriteSub : SubAction {
    override val isWrite: Boolean
        get() = true

    override fun execute(params: Map<String, Any?>): SubActionResult =
        throw UnsupportedOperationException("W 档子操作不得直接 execute")
}

/** marker_list（R 档）：按 groupId / category 过滤（省略 = 全量）。 */
internal class GeoMarkerListSub(private val store: GeoMarkerStore) : SubAction {
    override val name = "marker_list"
    override val isWrite = false

    override val description =
        "读取地图标记列表（站点池；可按 groupId / category 过滤，均省略 = 全量）。" +
            "条目含 id/name/lat/lng/category/color/note/groupId/createdAt/updatedAt。"

    override val paramSignature = "marker_list(groupId?: string, category?: string) [全可选]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val groupId = params["groupId"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val category = params["category"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        if (category != null && com.goodhub.goodtools.core.service.MarkerCategory.parse(category) == null) {
            return err("INVALID_ARGUMENT", "非法 category：$category", "可选 SCENIC/FOOD/HOTEL/TRANSPORT/OTHER")
        }
        var markers = store.listMarkers()
        if (groupId != null) markers = markers.filter { it.groupId == groupId }
        if (category != null) {
            markers = markers.filter {
                it.category == com.goodhub.goodtools.core.service.MarkerCategory.parse(category)
            }
        }
        val payload = linkedMapOf<String, Any?>(
            "count" to markers.size,
            "markers" to markers.map { m ->
                linkedMapOf<String, Any?>(
                    "id" to m.id,
                    "name" to m.name,
                    "lat" to m.lat,
                    "lng" to m.lng,
                    "category" to m.category.name,
                    "color" to m.color,
                    "note" to m.note,
                    "groupId" to m.groupId,
                    "visited" to m.visited,
                    "rating" to m.rating,
                    "createdAt" to m.createdAt,
                    "updatedAt" to m.updatedAt,
                )
            },
        )
        return jsonSuccess(payload)
    }

    private fun err(code: String, msg: String, suggestion: String? = null): SubActionResult {
        val text = buildString {
            append("geo.$name: $code")
            append("：$msg")
            suggestion?.let { append("；$it") }
        }
        return SubActionResult.error(code, text)
    }
}

/** 标记条目出参（marker_list/search/near 共用形状；distanceMeters 仅 near 带出）。 */
internal fun markerPayload(m: com.goodhub.goodtools.core.service.GeoMarker, distanceMeters: Double? = null): Map<String, Any?> =
    linkedMapOf(
        "id" to m.id,
        "name" to m.name,
        "lat" to m.lat,
        "lng" to m.lng,
        "category" to m.category.name,
        "color" to m.color,
        "note" to m.note,
        "groupId" to m.groupId,
        "visited" to m.visited,
        "rating" to m.rating,
        "createdAt" to m.createdAt,
        "updatedAt" to m.updatedAt,
        "distanceMeters" to distanceMeters,
    )

/** marker_search（R 档，geo S1）：标题/备注子串匹配（大小写不敏感），离线本地纯算。 */
internal class GeoMarkerSearchSub(private val store: GeoMarkerStore) : SubAction {
    override val name = "marker_search"
    override val isWrite = false

    override val description =
        "本地标记全文搜索：标题/备注子串匹配（大小写不敏感），纯本地算不依赖网络。配合 marker_near 做附近筛选。"

    override val paramSignature = "marker_search(keywords: string) [必填: keywords]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val kw = params["keywords"]?.toString()?.trim()
            ?: return SubActionResult.error("MISSING_ARGUMENT", "geo.marker_search: MISSING_ARGUMENT：缺少必填参数 keywords")
        if (kw.isEmpty()) {
            return SubActionResult.error("INVALID_ARGUMENT", "geo.marker_search: INVALID_ARGUMENT：keywords 不能为空")
        }
        val hits = store.listMarkers().filter { m ->
            m.name.contains(kw, ignoreCase = true) || (m.note?.contains(kw, ignoreCase = true) == true)
        }
        return jsonSuccess(
            linkedMapOf(
                "count" to hits.size,
                "keywords" to kw,
                "markers" to hits.map { markerPayload(it) },
            ),
        )
    }
}

/** marker_near（R 档，geo S1）：距定点 Haversine 距离升序（纯本地算）；radiusMeters 缺省 = 全量排序。 */
internal class GeoMarkerNearSub(private val store: GeoMarkerStore) : SubAction {
    override val name = "marker_near"
    override val isWrite = false

    override val description =
        "附近标记筛选：以给定点为圆心按 Haversine 直线距离升序返回（可选 radiusMeters 截断，缺省全量排序）。" +
            "纯本地算不依赖网络。"

    override val paramSignature = "marker_near(lat: number, lng: number, radiusMeters?: number) [必填: lat, lng]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val lat = com.goodhub.goodtools.core.service.GeoFavoriteActors.asDouble(params["lat"])
            ?: return SubActionResult.error("MISSING_ARGUMENT", "geo.marker_near: MISSING_ARGUMENT：缺少必填参数 lat / lng")
        val lng = com.goodhub.goodtools.core.service.GeoFavoriteActors.asDouble(params["lng"])
            ?: return SubActionResult.error("MISSING_ARGUMENT", "geo.marker_near: MISSING_ARGUMENT：缺少必填参数 lat / lng")
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return SubActionResult.error("INVALID_ARGUMENT", "geo.marker_near: INVALID_ARGUMENT：经纬度越界（lat=$lat, lng=$lng）")
        }
        val radius: Double? = if ("radiusMeters" in params) {
            val v = com.goodhub.goodtools.core.service.GeoFavoriteActors.asDouble(params["radiusMeters"])
            if (v == null || v <= 0) {
                return SubActionResult.error("INVALID_ARGUMENT", "geo.marker_near: INVALID_ARGUMENT：radiusMeters 须为正数")
            }
            v
        } else null
        val ranked = store.listMarkers()
            .map { it to haversineMeters(lat, lng, it.lat, it.lng) }
            .filter { radius == null || it.second <= radius }
            .sortedBy { it.second }
        return jsonSuccess(
            linkedMapOf(
                "count" to ranked.size,
                "markers" to ranked.map { markerPayload(it.first, it.second) },
            ),
        )
    }

    /** Haversine 球面距离（米）——与 GeoTool.geo_distance straight 同公式。 */
    private fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371008.8
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return 2 * r * Math.asin(Math.sqrt(a))
    }
}

internal class MarkerAddSub : GeoMarkerWriteSub() {
    override val name = GeoMarkerActions.ADD
    override val description =
        "新增一个地图标记（名称/坐标 GCJ02/类别五选一/可选颜色与备注/可选分组）。" +
            "50m 内已有同名或 10m 内已有同点位标记时返回 MARKER_DUPLICATE_HINT（不静默合并），" +
            "确认去重后附带 force=true 重试。"
    override val paramSignature =
        "marker_add(name: string, lat: number, lng: number, category: string, color?: string, note?: string, groupId?: string, visited?: bool, rating?: int, force?: bool) [必填: name, lat, lng, category]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoMarkerActions.ADD, params)
}

internal class MarkerUpdateSub : GeoMarkerWriteSub() {
    override val name = GeoMarkerActions.UPDATE
    override val description = "更新标记：仅传入的字段被修改（id 必填；坐标变更会使相关行程路线腿缓存失效）。"
    override val paramSignature =
        "marker_update(id: string, name?: string, lat?: number, lng?: number, category?: string, note?: string, groupId?: string, visited?: bool, rating?: int) [必填: id]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoMarkerActions.UPDATE, params)
}

internal class MarkerDeleteSub : GeoMarkerWriteSub() {
    override val name = GeoMarkerActions.DELETE
    override val description =
        "删除标记。被行程引用时级联从行程站点序列剔除（S4 起生效），不静默保留幽灵引用。"
    override val paramSignature = "marker_delete(id: string) [必填: id]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoMarkerActions.DELETE, params)
}

internal class GroupAddSub : GeoMarkerWriteSub() {
    override val name = GeoMarkerActions.GROUP_ADD
    override val description = "新建标记分组（纯标签；同名拒绝）。"
    override val paramSignature = "group_add(name: string) [必填: name]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoMarkerActions.GROUP_ADD, params)
}

internal class GroupUpdateSub : GeoMarkerWriteSub() {
    override val name = GeoMarkerActions.GROUP_UPDATE
    override val description = "分组重命名。"
    override val paramSignature = "group_update(id: string, name: string) [必填: id, name]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoMarkerActions.GROUP_UPDATE, params)
}

internal class GroupDeleteSub : GeoMarkerWriteSub() {
    override val name = GeoMarkerActions.GROUP_DELETE
    override val description = "删除分组：组内标记回落未分组（不删标记），返回释放的标记数。"
    override val paramSignature = "group_delete(id: string) [必填: id]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoMarkerActions.GROUP_DELETE, params)
}


/** 地图页收集的 W 档 action 名（供能力页/对账断言）；导入/导出已退役（2026-12-24 用户裁决，后续并入整 app 备份）。 */
val GEO_MARKER_WRITE_ACTIONS: Set<String> = setOf(
    GeoMarkerActions.ADD,
    GeoMarkerActions.UPDATE,
    GeoMarkerActions.DELETE,
    GeoMarkerActions.GROUP_ADD,
    GeoMarkerActions.GROUP_UPDATE,
    GeoMarkerActions.GROUP_DELETE,
)

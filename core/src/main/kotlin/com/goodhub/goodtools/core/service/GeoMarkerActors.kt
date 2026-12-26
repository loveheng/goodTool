// 地图标记 Actor——W 档校验下沉（docs/project/trip-plan.md §3.2）。
// 纪律同 GeoFavoriteActors / CalendarActors：校验在 Actor 内，失败回结构化机器码 +
// suggestion；共享逻辑函数双出口——AI 侧 gateway.register（文本信封）、用户侧
// registerUser（类型化结果），物理分离（CommandGateway 信任模型）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import com.google.gson.Gson
import java.security.SecureRandom

/** 网关 action 名（MCP W 档命令与用户侧命令同名同族，契约 = docs/project/trip-plan.md §3.2）。 */
object GeoMarkerActions {
    const val ADD = "marker_add"
    const val UPDATE = "marker_update"
    const val DELETE = "marker_delete"
    const val GROUP_ADD = "group_add"
    const val GROUP_UPDATE = "group_update"
    const val GROUP_DELETE = "group_delete"
}

/** 名称/备注长度上限（对齐收藏口径）。 */
const val MARKER_NAME_MAX_LENGTH = 40
const val MARKER_NOTE_MAX_LENGTH = 500

/** 单标记附件上限（geo S3，个人版量级保护）。 */
const val MAX_ATTACHMENTS = 12

fun newGeoMarkerId(): String {
    val b = ByteArray(4)
    SecureRandom().nextBytes(b)
    return "geo_mk_" + b.toHexString().padStart(8, '0')
}

fun newGeoGroupId(): String {
    val b = ByteArray(4)
    SecureRandom().nextBytes(b)
    return "geo_grp_" + b.toHexString().padStart(8, '0')
}

/** 去重命中候选（50m 同名/10m 同点，docs/project/trip-plan.md §2.4）。 */
data class MarkerDuplicateHint(val markerId: String, val name: String)

class GeoMarkerActors(
    private val store: GeoMarkerStore,
    private val writer: GeoMarkerWriter,
) {
    /** 只读快照（单测/调用方核对落库结果；UI 读路径经 Repository，R5）。 */
    fun listMarkers(): List<GeoMarker> = store.listMarkers()

    /** 登记进用户侧注册表（AI 不可触达；UI/网关各取所需）。 */
    fun register(gateway: CommandGateway) {
        // AI 侧（W 档经 CategoryTool 网关派发，文本信封）。
        gateway.register(GeoMarkerActions.ADD) { cmd -> toMcp(markerAdd(cmd.payload)) }
        gateway.register(GeoMarkerActions.UPDATE) { cmd -> toMcp(markerUpdate(cmd.payload)) }
        gateway.register(GeoMarkerActions.DELETE) { cmd -> toMcp(markerDelete(cmd.payload)) }
        gateway.register(GeoMarkerActions.GROUP_ADD) { cmd -> toMcp(groupAdd(cmd.payload)) }
        gateway.register(GeoMarkerActions.GROUP_UPDATE) { cmd -> toMcp(groupUpdate(cmd.payload)) }
        gateway.register(GeoMarkerActions.GROUP_DELETE) { cmd -> toMcp(groupDelete(cmd.payload)) }
        // 用户侧（UI 直派，类型化结果）。
        gateway.registerUser(GeoMarkerActions.ADD) { cmd -> markerAdd(cmd.payload) }
        gateway.registerUser(GeoMarkerActions.UPDATE) { cmd -> markerUpdate(cmd.payload) }
        gateway.registerUser(GeoMarkerActions.DELETE) { cmd -> markerDelete(cmd.payload) }
        gateway.registerUser(GeoMarkerActions.GROUP_ADD) { cmd -> groupAdd(cmd.payload) }
        gateway.registerUser(GeoMarkerActions.GROUP_UPDATE) { cmd -> groupUpdate(cmd.payload) }
        gateway.registerUser(GeoMarkerActions.GROUP_DELETE) { cmd -> groupDelete(cmd.payload) }
    }

    // -------------------------------------------------------------------
    // 共享逻辑（返回类型化结果；AI 侧经 toMcp 转文本信封）
    // -------------------------------------------------------------------

    fun markerAdd(p: Map<String, Any?>): UserCommandResult {
        val name = p.string("name") ?: return fail("MISSING_ARGUMENT", "缺少必填参数 name（非空字符串）")
        if (name.length > MARKER_NAME_MAX_LENGTH) {
            return fail("INVALID_ARGUMENT", "name 超长（$name.length > $MARKER_NAME_MAX_LENGTH 字符）")
        }
        val lat = GeoFavoriteActors.asDouble(p["lat"])
            ?: return fail("MISSING_ARGUMENT", "缺少必填参数 lat / lng（数值）")
        val lng = GeoFavoriteActors.asDouble(p["lng"])
            ?: return fail("MISSING_ARGUMENT", "缺少必填参数 lat / lng（数值）")
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return fail("INVALID_ARGUMENT", "经纬度越界（lat=$lat, lng=$lng）", "纬度 -90~90，经度 -180~180")
        }
        val category = MarkerCategory.parse(p["category"])
            ?: return fail("INVALID_ARGUMENT", "非法 category：${p["category"]}", "可选 SCENIC/FOOD/HOTEL/TRANSPORT/OTHER")

        var note: String? = null
        if ("note" in p) {
            note = p["note"]?.let { it as? String ?: return fail("INVALID_ARGUMENT", "note 须为字符串") }
            if ((note?.length ?: 0) > MARKER_NOTE_MAX_LENGTH) {
                return fail("INVALID_ARGUMENT", "note 超长（> $MARKER_NOTE_MAX_LENGTH 字符）")
            }
        }
        val groupId = p["groupId"]?.let {
            (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } ?: return fail("INVALID_ARGUMENT", "groupId 须为非空字符串或省略")
        }
        if (groupId != null && store.listGroups().none { g -> g.id == groupId }) {
            return fail("NOT_FOUND", "分组不存在：$groupId", "先读分组列表取有效 id")
        }
        val color = p["color"]?.let {
            (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() }?.let { s ->
                s.toIntOrNull(16) ?: return fail("INVALID_ARGUMENT", "color 须为 16 进制 ARGB 串：$s")
            }
        }

        // 去重检查（§2.4）：50m 同名 / 10m 同点；未 force 且命中 → 结构化提示，不静默合并。
        if (p["force"] != true) {
            duplicateOf(lat, lng, name)?.let { hint ->
                return UserCommandResult.failure(
                    "MARKER_DUPLICATE_HINT",
                    "附近已有标记「${hint.name}」",
                    "确认去重仍可创建：附带 force=true 重试；或直接复用既有标记 ${hint.markerId}",
                )
            }
        }

        // 访问状态（差异化②a）：布尔宽容解析；缺省 = 想去（false）。
        val visited = when (val raw = p["visited"]) {
            is Boolean -> raw
            is String -> raw.lowercase().let { s ->
                when (s) { "true" -> true; "false" -> false; else -> return fail("INVALID_ARGUMENT", "visited 须为布尔值：$raw") }
            }
            null -> false
            else -> return fail("INVALID_ARGUMENT", "visited 须为布尔值")
        }

        // 星级（geo S1）：显式传入才校验（1~5 = 设置，0 = 清除）；缺省/显式 null = 未评。
        val rating = if ("rating" in p && p["rating"] != null) {
            parseRating(p["rating"]) ?: return fail("INVALID_ARGUMENT", "rating 须为 1~5 整数（0 = 清除评分）")
        } else null

        val now = System.currentTimeMillis()
        val marker = GeoMarker(
            id = newGeoMarkerId(),
            name = name,
            lat = lat,
            lng = lng,
            category = category,
            color = color,
            note = note?.ifEmpty { null },
            groupId = groupId,
            visited = visited,
            rating = rating,
            // 顺手打点（geo S2）：录制中弹框保存自动关联当前轨迹（引用口径同 trip 引用）。
            trackId = p["trackId"]?.toString()?.trim()?.ifEmpty { null },
            createdAt = now,
            updatedAt = now,
        )
        return try {
            val id = writer.addMarker(marker)
            UserCommandResult.success(
                linkedMapOf(
                    "id" to id,
                    "name" to name,
                    "category" to category.name,
                    "count" to store.listMarkers().size,
                ),
            )
        } catch (e: MarkerLimitExceeded) {
            fail("MARKER_LIMIT_EXCEEDED", "标记已达上限 ${e.limit} 条", "删除不再需要的标记后再添加")
        }
    }

    fun markerUpdate(p: Map<String, Any?>): UserCommandResult {
        val id = p.string("id") ?: return fail("MISSING_ARGUMENT", "缺少必填参数 id")
        val all = store.listMarkers()
        val old = all.firstOrNull { it.id == id }
            ?: return fail("NOT_FOUND", "标记 id 不存在：$id", "先读标记列表取有效 id")

        var name = old.name
        p["name"]?.let {
            name = (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() }
                ?: return fail("INVALID_ARGUMENT", "name 须为非空字符串")
            if (name.length > MARKER_NAME_MAX_LENGTH) {
                return fail("INVALID_ARGUMENT", "name 超长（> $MARKER_NAME_MAX_LENGTH 字符）")
            }
        }
        var lat = old.lat
        var lng = old.lng
        p["lat"]?.let { lat = GeoFavoriteActors.asDouble(it) ?: return fail("INVALID_ARGUMENT", "lat 须为数值") }
        p["lng"]?.let { lng = GeoFavoriteActors.asDouble(it) ?: return fail("INVALID_ARGUMENT", "lng 须为数值") }
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return fail("INVALID_ARGUMENT", "经纬度越界（lat=$lat, lng=$lng）")
        }
        var category = old.category
        p["category"]?.let {
            category = MarkerCategory.parse(it)
                ?: return fail("INVALID_ARGUMENT", "非法 category：$it", "可选 SCENIC/FOOD/HOTEL/TRANSPORT/OTHER")
        }
        var note = old.note
        if ("note" in p) {
            note = p["note"]?.let { it as? String ?: return fail("INVALID_ARGUMENT", "note 须为字符串") }
            if ((note?.length ?: 0) > MARKER_NOTE_MAX_LENGTH) {
                return fail("INVALID_ARGUMENT", "note 超长（> $MARKER_NOTE_MAX_LENGTH 字符）")
            }
        }
        var groupId = old.groupId
        if ("groupId" in p) {
            groupId = p["groupId"]?.let {
                (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() }
                    ?: return fail("INVALID_ARGUMENT", "groupId 须为非空字符串或 null")
            }
            if (groupId != null && store.listGroups().none { g -> g.id == groupId }) {
                return fail("NOT_FOUND", "分组不存在：$groupId")
            }
        }
        var visited = old.visited
        if ("visited" in p) {
            visited = when (val raw = p["visited"]) {
                is Boolean -> raw
                is String -> raw.lowercase().let { s ->
                    when (s) { "true" -> true; "false" -> false; else -> return fail("INVALID_ARGUMENT", "visited 须为布尔值：$raw") }
                }
                else -> return fail("INVALID_ARGUMENT", "visited 须为布尔值")
            }
        }
        var rating = old.rating
        if ("rating" in p && p["rating"] != null) {
            rating = parseRating(p["rating"])
                ?: return fail("INVALID_ARGUMENT", "rating 须为 1~5 整数（0 = 清除评分）")
        }
        return try {
            val updated = old.copy(
                name = name, lat = lat, lng = lng, category = category,
                note = note, groupId = groupId, visited = visited, rating = rating,
                updatedAt = System.currentTimeMillis(),
            )
            writer.updateMarker(updated)
            UserCommandResult.success(linkedMapOf("id" to id, "updatedAt" to updated.updatedAt))
        } catch (e: MarkerLimitExceeded) {
            fail("MARKER_LIMIT_EXCEEDED", "标记已达上限 ${e.limit} 条")
        }
    }

    fun markerDelete(p: Map<String, Any?>): UserCommandResult {
        val id = p.string("id") ?: return fail("MISSING_ARGUMENT", "缺少必填参数 id")
        val deleted = writer.deleteMarker(id)
        if (!deleted) {
            return fail("NOT_FOUND", "标记 id 不存在：$id", "先读标记列表取有效 id")
        }
        // 级联移除：行程引用剔除在 S4 接入 TripStore（ trip-plan.md §2.3 引用完整性）。
        return UserCommandResult.success(
            linkedMapOf("deleted" to true, "count" to store.listMarkers().size),
        )
    }

    fun groupAdd(p: Map<String, Any?>): UserCommandResult {
        val name = p.string("name") ?: return fail("MISSING_ARGUMENT", "缺少必填参数 name（非空字符串）")
        if (name.length > FAVORITE_FOLDER_NAME_MAX_LENGTH) {
            return fail("INVALID_ARGUMENT", "name 超长（> $FAVORITE_FOLDER_NAME_MAX_LENGTH 字符）")
        }
        return try {
            val id = writer.addGroup(MarkerGroup(id = newGeoGroupId(), name = name, createdAt = System.currentTimeMillis()))
            UserCommandResult.success(linkedMapOf("id" to id, "name" to name, "count" to store.listGroups().size))
        } catch (e: GroupExists) {
            fail("MARKER_GROUP_EXISTS", "分组已存在：${e.name}")
        }
    }

    fun groupUpdate(p: Map<String, Any?>): UserCommandResult {
        val id = p.string("id") ?: return fail("MISSING_ARGUMENT", "缺少必填参数 id")
        val name = p.string("name") ?: return fail("MISSING_ARGUMENT", "缺少必填参数 name（非空字符串）")
        if (name.length > FAVORITE_FOLDER_NAME_MAX_LENGTH) {
            return fail("INVALID_ARGUMENT", "name 超长（> $FAVORITE_FOLDER_NAME_MAX_LENGTH 字符）")
        }
        return try {
            if (!writer.renameGroup(id, name)) {
                return fail("NOT_FOUND", "分组 id 不存在：$id")
            }
            UserCommandResult.success(linkedMapOf("id" to id, "name" to name))
        } catch (e: GroupExists) {
            fail("MARKER_GROUP_EXISTS", "分组已存在：${e.name}")
        }
    }

    fun groupDelete(p: Map<String, Any?>): UserCommandResult {
        val id = p.string("id") ?: return fail("MISSING_ARGUMENT", "缺少必填参数 id")
        val released = writer.deleteGroup(id)
        if (released < 0) {
            return fail("NOT_FOUND", "分组 id 不存在：$id")
        }
        // 组内标记回落未分组（不删标记），released = 释放的标记数。
        return UserCommandResult.success(linkedMapOf("deleted" to true, "releasedMarkers" to released))
    }



    /** rating 解析（geo S1）：1~5 整数有效；0 = 清除（null）；缺省 null = 不动；其余非法。 */
    private fun parseRating(raw: Any?): Int? {
        val v = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull() ?: return null
            null -> return null
            else -> return null
        }
        return if (v in 1..5) v else null
    }

    /** 50m 半径内同名，或 10m 内同点（Haversine 近似：1° lat ≈ 111320m）。 */
    private fun duplicateOf(lat: Double, lng: Double, name: String): MarkerDuplicateHint? {
        val cosLat = Math.cos(Math.toRadians(lat))
        store.listMarkers().firstOrNull { m ->
            val dLat = (m.lat - lat) * 111320.0
            val dLng = (m.lng - lng) * 111320.0 * cosLat
            val dist = Math.sqrt(dLat * dLat + dLng * dLng)
            (dist <= DUPLICATE_SAME_POINT_M) || (dist <= DUPLICATE_NEAR_M && m.name == name)
        }?.let { return MarkerDuplicateHint(it.id, it.name) }
        return null
    }

    companion object {
        const val DUPLICATE_NEAR_M = 50.0
        const val DUPLICATE_SAME_POINT_M = 10.0

        /** 类型化结果 → MCP 文本信封（AI 侧；错误码带 suggestion 对齐收藏口径）。 */
        /** AI 侧信封：成功透传 data；失败输出 JSON 信封（fromActor 解析后 isError=true，
         *  失败对 AI 可见——纯文本会被 parseToPlain 按成功透传，G4 口径缺口）。 */
        fun toMcp(r: UserCommandResult): List<Map<String, Any?>> {
            val envelope = if (r.ok) {
                linkedMapOf("success" to true, "data" to r.data)
            } else {
                linkedMapOf(
                    "success" to false,
                    "error" to linkedMapOf(
                        "code" to r.errorCode,
                        "message" to r.message,
                        "suggestion" to r.suggestion,
                    ),
                )
            }
            return listOf(linkedMapOf("type" to "text", "text" to Gson().toJson(envelope)))
        }

        private fun fail(code: String, msg: String, suggestion: String? = null) =
            UserCommandResult.failure(code, msg, suggestion)
    }
}

/** Map<String, Any?> 便捷读取：trim 后非空字符串，否则 null。 */
private fun Map<String, Any?>.string(key: String): String? =
    (this[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }

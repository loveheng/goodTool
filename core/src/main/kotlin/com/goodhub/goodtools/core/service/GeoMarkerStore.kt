// 地图标记（GeoMarker）用户自决数据——trip-plan S1 落地（docs/project/trip-plan.md §2）。
// 模式照抄 FavoritePlace.kt：SettingsKv 单键 JSON 串持久化；Gson 绕过构造器默认值，
// 缺字段按可空防御性读取后归位（不可留 null 冒充非空）。
//
// 口径（设计冻结版）：
// - 标记是纯「站点池」：无排序号、无天序号（行程模型已随 trip 功能退役删除）；
// - 坐标入库 GCJ-02 单一口径（GPX 边界转换属 S3 编解码层）；
// - 时间戳 epoch millis（UTC）。
package com.goodhub.goodtools.core.service

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

/** 标记 KV 键（GeoMarker JSON 数组）。 */
const val GEO_MARKERS_KV_KEY = "geo_markers"

/** 分组 KV 键（MarkerGroup JSON 数组）。 */
const val GEO_GROUPS_KV_KEY = "geo_marker_groups"

/** 迁移幂等锚点键（源收藏 id → 已迁移 markerId 映射）。 */
const val GEO_MARKER_MIGRATED_KV_KEY = "geo_marker_migrated"

/** 迁移版本号（marker_schema_v1）。 */
const val GEO_MARKER_SCHEMA_KEY = "marker_schema_v1"

/** 标记条数硬上限（性能验收 ≤500，docs/project/trip-plan.md §6）。 */
const val GEO_MARKER_LIMIT = 500

/** 分组条数硬上限。 */
const val GEO_GROUP_LIMIT = 100

/** 标记类别（设计冻结五类；非法入参报错，禁默认兜底）。 */
enum class MarkerCategory {
    SCENIC, FOOD, HOTEL, TRANSPORT, OTHER;

    companion object {
        /** 宽容解析：大小写不敏感；未知值返回 null（调用方转 INVALID_ARGUMENT，禁默认值）。 */
        fun parse(raw: Any?): MarkerCategory? {
            if (raw !is String) return null
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        }
    }
}

/** 地图标记（站点池条目；纯标签语义，见 §2.1）。 */
data class GeoMarker(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val category: MarkerCategory = MarkerCategory.OTHER,
    /** 用户自定义覆盖色（ARGB Int）；null = 类别默认色。 */
    val color: Int? = null,
    /** 多行备注。 */
    val note: String? = null,
    /** 所属分组 id；null = 未分组。 */
    val groupId: String? = null,
    /** 访问状态（trip-plan 差异化②a）：true = 已去，false = 想去（默认）。 */
    val visited: Boolean = false,
    /** 星级评分（geo 个人版 S1）：1~5；null = 未评。 */
    val rating: Int? = null,
    /** 关联轨迹（geo S2）：可选引用，删轨迹标记独立存活（引用回落 null）。 */
    val trackId: String? = null,
    /** 一次性迁移来源：迁移生成的标记记录源收藏 id（幂等锚点）；手工建标为 null。 */
    val migratedFrom: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** 标记分组（纯标签/文件夹语义；删除分组时组内标记回落未分组，不删标记）。 */
data class MarkerGroup(
    val id: String,
    val name: String,
    val createdAt: Long,
)

/** 读端口（UI 经 Repository 只读聚合层访问，R5）。 */
interface GeoMarkerStore {
    fun listMarkers(): List<GeoMarker>
    fun listGroups(): List<MarkerGroup>
}

/** 写端口（用户侧 Actor / 网关 Actor 持有）。 */
interface GeoMarkerWriter {
    /** 新增标记，返回 id；超出 [GEO_MARKER_LIMIT] 抛 [MarkerLimitExceeded]。 */
    fun addMarker(marker: GeoMarker): String

    /** 按 id 整条替换更新；无匹配返回 false。 */
    fun updateMarker(marker: GeoMarker): Boolean

    /** 按 id 删除；无匹配返回 false。 */
    fun deleteMarker(id: String): Boolean

    /** 新建分组，返回 id；同名（trim 后精确匹配）报 [GroupExists]。 */
    fun addGroup(group: MarkerGroup): String

    /** 分组重命名；无匹配返回 false；新名撞既有分组报 [GroupExists]。 */
    fun renameGroup(id: String, name: String): Boolean

    /** 删除分组，组内标记回落未分组（返回释放的标记数）；无匹配返回 -1。 */
    fun deleteGroup(id: String): Int
}

/** 超出标记上限（转 `MARKER_LIMIT_EXCEEDED`，不静默挤掉旧条目）。 */
class MarkerLimitExceeded(val limit: Int) : Exception("标记已达上限 $limit")

/** 分组重名（转 `MARKER_GROUP_EXISTS`）。 */
class GroupExists(val name: String) : Exception("分组已存在：$name")

/** 内存实现：进程重启即失（单测用）。 */
class InMemoryGeoMarkerStore : GeoMarkerStore, GeoMarkerWriter {
    private val markers = mutableListOf<GeoMarker>()
    private val groups = mutableListOf<MarkerGroup>()

    override fun listMarkers(): List<GeoMarker> = markers.toList()
    override fun listGroups(): List<MarkerGroup> = groups.toList()

    override fun addMarker(marker: GeoMarker): String {
        if (markers.size >= GEO_MARKER_LIMIT) throw MarkerLimitExceeded(GEO_MARKER_LIMIT)
        markers.add(marker)
        return marker.id
    }

    override fun updateMarker(marker: GeoMarker): Boolean {
        val idx = markers.indexOfFirst { it.id == marker.id }
        if (idx < 0) return false
        markers[idx] = marker
        return true
    }

    override fun deleteMarker(id: String): Boolean = markers.removeAll { it.id == id }

    override fun addGroup(group: MarkerGroup): String {
        if (groups.size >= GEO_GROUP_LIMIT) throw MarkerLimitExceeded(GEO_GROUP_LIMIT)
        if (groups.any { it.name == group.name }) throw GroupExists(group.name)
        groups.add(group)
        return group.id
    }

    override fun renameGroup(id: String, name: String): Boolean {
        if (groups.any { it.name == name && it.id != id }) throw GroupExists(name)
        val idx = groups.indexOfFirst { it.id == id }
        if (idx < 0) return false
        groups[idx] = groups[idx].copy(name = name)
        return true
    }

    override fun deleteGroup(id: String): Int {
        val before = groups.size
        groups.removeAll { it.id == id }
        if (groups.size == before) return -1
        var released = 0
        markers.forEachIndexed { i, m ->
            if (m.groupId == id) {
                markers[i] = m.copy(groupId = null)
                released++
            }
        }
        return released
    }
}

/** SettingsKv 持久化实现（标记/分组/迁移映射三键分离；非凭证，不走 SecretStore 分流）。 */
class KvGeoMarkerStore(
    private val kv: com.goodhub.goodtools.core.mcp.SettingsKv,
) : GeoMarkerStore, GeoMarkerWriter {
    private val gson = Gson()

    override fun listMarkers(): List<GeoMarker> = decodeMarkers()
    override fun listGroups(): List<MarkerGroup> = decodeGroups()

    override fun addMarker(marker: GeoMarker): String {
        val all = decodeMarkers()
        if (all.size >= GEO_MARKER_LIMIT) throw MarkerLimitExceeded(GEO_MARKER_LIMIT)
        saveMarkers(all + marker)
        return marker.id
    }

    override fun updateMarker(marker: GeoMarker): Boolean {
        val all = decodeMarkers()
        val idx = all.indexOfFirst { it.id == marker.id }
        if (idx < 0) return false
        saveMarkers(all.toMutableList().also { it[idx] = marker })
        return true
    }

    override fun deleteMarker(id: String): Boolean {
        val all = decodeMarkers()
        val next = all.filterNot { it.id == id }
        if (next.size == all.size) return false
        saveMarkers(next)
        return true
    }

    override fun addGroup(group: MarkerGroup): String {
        val all = decodeGroups()
        if (all.size >= GEO_GROUP_LIMIT) throw MarkerLimitExceeded(GEO_GROUP_LIMIT)
        if (all.any { it.name == group.name }) throw GroupExists(group.name)
        saveGroups(all + group)
        return group.id
    }

    override fun renameGroup(id: String, name: String): Boolean {
        val all = decodeGroups()
        if (all.any { it.name == name && it.id != id }) throw GroupExists(name)
        val idx = all.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val next = all.toMutableList().also { it[idx] = all[idx].copy(name = name) }
        saveGroups(next)
        return true
    }

    override fun deleteGroup(id: String): Int {
        val all = decodeGroups()
        if (all.none { it.id == id }) return -1
        saveGroups(all.filterNot { it.id == id })
        var released = 0
        val markers = decodeMarkers().toMutableList()
        markers.forEachIndexed { i, m ->
            if (m.groupId == id) {
                markers[i] = m.copy(groupId = null)
                released++
            }
        }
        if (released > 0) saveMarkers(markers)
        return released
    }

    internal fun saveMarkers(markers: List<GeoMarker>) {
        kv.settingsSet(mapOf(GEO_MARKERS_KV_KEY to gson.toJson(markers)))
    }

    internal fun saveGroups(groups: List<MarkerGroup>) {
        kv.settingsSet(mapOf(GEO_GROUPS_KV_KEY to gson.toJson(groups)))
    }

    private fun decodeMarkers(): List<GeoMarker> {
        val raw = kv.settingsGet(GEO_MARKERS_KV_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = try {
            gson.fromJson(raw, Array<GeoMarker>::class.java)
        } catch (e: JsonSyntaxException) {
            throw IllegalArgumentException("geo_markers 解码失败", e)
        }
        // Gson 绕过构造器默认值：缺字段（历史数据/手改 KV）须显式归位，不可留 null 冒充非空。
        @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
        return arr.map { m ->
            m.copy(
                name = m.name ?: "",
                category = m.category ?: MarkerCategory.OTHER,
                visited = m.visited ?: false,
                migratedFrom = m.migratedFrom,
            )
        }
    }

    private fun decodeGroups(): List<MarkerGroup> {
        val raw = kv.settingsGet(GEO_GROUPS_KV_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = try {
            gson.fromJson(raw, Array<MarkerGroup>::class.java)
        } catch (e: JsonSyntaxException) {
            throw IllegalArgumentException("geo_marker_groups 解码失败", e)
        }
        @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
        return arr.map { g -> g.copy(name = g.name ?: "") }
    }
}

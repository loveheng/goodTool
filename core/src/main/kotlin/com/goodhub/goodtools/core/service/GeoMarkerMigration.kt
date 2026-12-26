// 收藏 → 标记幂等迁移（docs/project/trip-plan.md §2.3）。
// 幂等锚点 = 「源收藏 id → 已迁移 markerId」映射表（GEO_MARKER_MIGRATED_KV_KEY）：
// 中途崩溃重入按 id 跳过已完成条目；迁移窗口内旧收藏新增数据重入补迁（版本号不升级）。
// 纯函数核心（输入旧状态 → 输出新状态）便于 headless 单测；KV 包装层只做读写。
package com.goodhub.goodtools.core.service

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

/** 迁移结果（供 Notice 文案与单测断言）。 */
data class MigrationOutcome(
    /** 本次新迁移的条数（重入已完成的条目不计入）。 */
    val migrated: Int,
    /** 累计已完成迁移的条数（含历史）。 */
    val totalMigrated: Int,
    /** 迁移后全部标记（含历史）。 */
    val markers: List<GeoMarker>,
    /** 迁移后全部分组（folder 名 → 分组 find-or-create）。 */
    val groups: List<MarkerGroup>,
    /** 迁移后映射表（源收藏 id → markerId）。 */
    val migratedMap: Map<String, String>,
)

/** 迁移输入超上限（转 `MARKER_LIMIT_EXCEEDED`）。 */
class MarkerMigrationOverflow(val limit: Int, val pending: Int) :
    Exception("待迁移 $pending 条超出标记上限 $limit")

/**
 * 纯函数迁移：把收藏列表并入标记池。
 *
 * - 已在 [migratedMap] 中的收藏直接跳过（幂等重入）；
 * - folder 非空的收藏 find-or-create 同名分组（分组 id 由名称派生，稳定可重入）；
 * - 新 markerId = `"geo_mk_" + 源收藏 id`（同源必同 id，天然幂等）；
 * - category 固定 OTHER、groupId 按 folder；坐标原样继承（收藏已按 GCJ02/WGS84 标注，
 *   迁移不改写坐标系统——UI 选点本就来自高德检索结果 GCJ02）。
 */
fun migrateFavorites(
    favorites: List<FavoritePlace>,
    existingMarkers: List<GeoMarker>,
    existingGroups: List<MarkerGroup>,
    migratedMap: Map<String, String>,
): MigrationOutcome {
    val markers = existingMarkers.toMutableList()
    val groups = existingGroups.toMutableList()
    val map = migratedMap.toMutableMap()

    val pending = favorites.count { it.id !in map }
    if (existingMarkers.size + pending > GEO_MARKER_LIMIT) {
        throw MarkerMigrationOverflow(GEO_MARKER_LIMIT, pending)
    }

    fun groupIdFor(folder: String): String {
        if (folder.isBlank()) return "geo_grp_" + folderHash("")
        groups.firstOrNull { it.name == folder }?.let { return it.id }
        val id = "geo_grp_" + folderHash(folder)
        groups.add(MarkerGroup(id = id, name = folder, createdAt = System.currentTimeMillis()))
        return id
    }

    var migrated = 0
    for (fav in favorites) {
        if (fav.id in map) continue
        val id = "geo_mk_" + fav.id.removePrefix("geo_fav_")
        val marker = GeoMarker(
            id = id,
            name = fav.name,
            lat = fav.lat,
            lng = fav.lng,
            category = MarkerCategory.OTHER,
            color = null,
            note = fav.address,
            groupId = if (fav.folder.isBlank()) null else groupIdFor(fav.folder),
            migratedFrom = fav.id,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        markers.add(marker)
        map[fav.id] = id
        migrated++
    }
    return MigrationOutcome(migrated, map.size, markers, groups, map)
}

/** folder 名 → 稳定短 id（无加密诉求，仅去中文/空格做键）。 */
private fun folderHash(folder: String): String =
    folder.trim().lowercase().toCharArray().joinToString("") { "%04x".format(it.code) }
        .take(32)
        .ifEmpty { "unfiled" }

/** KV 包装：读当前状态 → 纯函数迁移 → 三键写回。返回本次新迁移条数。 */
fun migrateFavoritesInto(
    store: KvGeoMarkerStore,
    kv: com.goodhub.goodtools.core.mcp.SettingsKv,
    favorites: List<FavoritePlace>,
    gson: Gson = Gson(),
): Int {
    kv.settingsSet(mapOf(GEO_MARKER_SCHEMA_KEY to "1"))
    val migratedRaw = kv.settingsGet(GEO_MARKER_MIGRATED_KV_KEY)
    val migratedMap: Map<String, String> = if (migratedRaw.isNullOrBlank()) {
        emptyMap()
    } else {
        try {
            @Suppress("UNCHECKED_CAST")
            val raw = gson.fromJson(migratedRaw, Map::class.java) as Map<String, Any?>
            raw.mapValues { (_, v) -> v.toString() }
        } catch (e: JsonSyntaxException) {
            throw IllegalArgumentException("geo_marker_migrated 解码失败", e)
        }
    }
    val outcome = migrateFavorites(
        favorites = favorites,
        existingMarkers = store.listMarkers(),
        existingGroups = store.listGroups(),
        migratedMap = migratedMap,
    )
    if (outcome.migrated == 0) return 0
    store.saveMarkers(outcome.markers)
    store.saveGroups(outcome.groups)
    kv.settingsSet(mapOf(GEO_MARKER_MIGRATED_KV_KEY to gson.toJson(outcome.migratedMap)))
    return outcome.migrated
}

// 收藏地点（用户自决数据），移植自 lib/service/favorite_place_store.dart。
// JVM 同步化；SharedPreferences → SettingsKv（单键存 JSON 数组串）。
// 写端口只给用户侧 Actor 持有；UI 层只见读端口（R5 口径延续）。
package com.goodhub.goodtools.core.service

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import java.security.SecureRandom

/** shared_preferences 键（FavoritePlace JSON 数组）。 */
const val GEO_FAVORITES_KV_KEY = "geo_favorites"

/** 收藏条数硬上限（geo.md：防无限增长）。 */
const val FAVORITE_PLACE_LIMIT = 50

/** 收藏夹名长度上限（Actor 校验）。 */
const val FAVORITE_FOLDER_NAME_MAX_LENGTH = 20

/** 收藏地点（用户自决数据）。 */
data class FavoritePlace(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    /** `GCJ02`（默认，UI 选点来自高德检索结果）/ `WGS84`。 */
    val coordSystem: String = "GCJ02",
    val address: String? = null,
    /** 收藏夹名；`''` = 未分类（默认）。派生分组：夹内收藏删空即夹消失。 */
    val folder: String = "",
)

/** id 生成（对齐 marker_store：进程内足够唯一，删除按 id 精确匹配）。 */
fun newFavoritePlaceId(): String {
    val b = ByteArray(4)
    SecureRandom().nextBytes(b)
    val hex = b.toHexString().padStart(8, '0')
    return "geo_fav_$hex"
}

/** 读端口（UI 经 Repository 只读聚合层访问，R5）。 */
interface FavoritePlaceStore {
    fun list(): List<FavoritePlace>
}

/** 写端口（只给用户侧 Actor 持有）。 */
interface FavoritePlaceWriter {
    /** 新增一条，返回 id；超出 [FAVORITE_PLACE_LIMIT] 抛 [FavoriteLimitExceeded]。 */
    fun addPlace(place: FavoritePlace): String

    /** 按 id 删除；无匹配返回 false（Actor 转 NOT_FOUND）。 */
    fun deletePlace(id: String): Boolean
}

/** 超出收藏上限（Actor 转 `FAVORITE_LIMIT_EXCEEDED`，不静默挤掉旧条目）。 */
class FavoriteLimitExceeded(val limit: Int) : Exception("收藏已达上限 $limit")

/** 内存实现：进程重启即失。 */
class InMemoryFavoritePlaceStore : FavoritePlaceStore, FavoritePlaceWriter {
    private val items = mutableListOf<FavoritePlace>()

    override fun list(): List<FavoritePlace> = items.toList()

    override fun addPlace(place: FavoritePlace): String {
        if (items.size >= FAVORITE_PLACE_LIMIT) throw FavoriteLimitExceeded(FAVORITE_PLACE_LIMIT)
        items.add(place)
        return place.id
    }

    override fun deletePlace(id: String): Boolean {
        val before = items.size
        items.removeAll { it.id == id }
        return items.size != before
    }
}

/** SettingsKv 持久化实现（单键 JSON 数组串；非凭证，不走 SecretStore 分流）。 */
class KvFavoritePlaceStore(
    private val kv: com.goodhub.goodtools.core.mcp.SettingsKv,
) : FavoritePlaceStore, FavoritePlaceWriter {
    private val gson = Gson()

    override fun list(): List<FavoritePlace> = decode()

    override fun addPlace(place: FavoritePlace): String {
        val all = decode()
        if (all.size >= FAVORITE_PLACE_LIMIT) throw FavoriteLimitExceeded(FAVORITE_PLACE_LIMIT)
        save(all + place)
        return place.id
    }

    override fun deletePlace(id: String): Boolean {
        val all = decode()
        val next = all.filterNot { it.id == id }
        if (next.size == all.size) return false
        save(next)
        return true
    }

    private fun decode(): List<FavoritePlace> {
        val raw = kv.settingsGet(GEO_FAVORITES_KV_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = try {
            gson.fromJson(raw, Array<FavoritePlace>::class.java)
        } catch (e: JsonSyntaxException) {
            throw IllegalArgumentException("geo_favorites 解码失败", e)
        }
        // Gson 绕过构造器默认值：缺字段（历史数据无 folder）须显式归位，不可留 null。
        // 注：FavoritePlace 字段为非空类型，Gson 反序列化缺字段时实际置 null（绕过
        // 类型检查），故仍按可空防御性读取后归位。
        @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
        return arr.map {
            it.copy(
                coordSystem = it.coordSystem ?: "GCJ02",
                folder = it.folder?.trim() ?: "",
            )
        }
    }

    private fun save(places: List<FavoritePlace>) {
        kv.settingsSet(mapOf(GEO_FAVORITES_KV_KEY to gson.toJson(places)))
    }
}

// 收藏地点用户侧 Actor，移植自 lib/service/geo_favorite_actors.dart。
// 纪律同日历 W 档 / 设置 Actor：校验在 Actor 内，失败回结构化机器码 + suggestion；
// 写后回写入确认（id + 当前条数，standards §5.2 轻量快照）；
// 写端口只在此持有；UI 经 Repository 读端口（R5）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult

class GeoFavoriteActors(
    private val store: FavoritePlaceStore,
    private val writer: FavoritePlaceWriter,
) {
    /** 登记进用户侧注册表（AI 不可触达）。 */
    fun register(gateway: CommandGateway) {
        gateway.registerUser("user_geo_favorite_add", ::addFavorite)
        gateway.registerUser("user_geo_favorite_delete", ::deleteFavorite)
    }

    /** 新增收藏地点。载荷 `{name, lat, lng, coordSystem?, address?, folder?}`。
     * `folder` 可选：缺省/空串 = 未分类；1~[FAVORITE_FOLDER_NAME_MAX_LENGTH] 字符。
     */
    fun addFavorite(cmd: Command): UserCommandResult {
        val p = cmd.payload

        val name = p["name"]
        if (name !is String || name.trim().isEmpty()) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少必填参数 name（非空字符串）",
                suggestion = "name 取地点名称，1~40 字符",
            )
        }
        val trimmedName = name.trim()
        if (trimmedName.length > 40) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "name 超长（${trimmedName.length} > 40 字符）",
                suggestion = "name 压缩到 40 字符以内",
            )
        }

        val lat = asDouble(p["lat"])
        val lng = asDouble(p["lng"])
        if (lat == null || lng == null) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少必填参数 lat / lng（数值）",
                suggestion = "lat/lng 为 double；LLM 弱类型字符串由调用方宽容解析",
            )
        }
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "经纬度越界（lat=$lat, lng=$lng）",
                suggestion = "纬度 -90~90，经度 -180~180",
            )
        }

        val coordSystem = p["coordSystem"]
        var cs = "GCJ02"
        if (coordSystem is String && coordSystem.trim().isNotEmpty()) {
            val v = coordSystem.trim()
            if (v != "GCJ02" && v != "WGS84") {
                return UserCommandResult.failure(
                    "INVALID_ARGUMENT",
                    "未知 coordSystem：$v",
                    suggestion = "coordSystem 仅支持 GCJ02 / WGS84",
                )
            }
            cs = v
        }

        val address = p["address"]
        var trimmedAddress: String? = null
        if (address is String && address.trim().isNotEmpty()) {
            trimmedAddress = address.trim()
            if (trimmedAddress.length > 100) {
                return UserCommandResult.failure(
                    "INVALID_ARGUMENT",
                    "address 超长（> 100 字符）",
                    suggestion = "address 压缩到 100 字符以内",
                )
            }
        }

        val folderRaw = p["folder"]
        var folder = ""
        if (folderRaw is String && folderRaw.trim().isNotEmpty()) {
            val v = folderRaw.trim()
            if (v.length > FAVORITE_FOLDER_NAME_MAX_LENGTH) {
                return UserCommandResult.failure(
                    "INVALID_ARGUMENT",
                    "folder 超长（${v.length} > $FAVORITE_FOLDER_NAME_MAX_LENGTH 字符）",
                    suggestion = "收藏夹名压缩到 $FAVORITE_FOLDER_NAME_MAX_LENGTH 字符以内",
                )
            }
            folder = v
        }

        val place = FavoritePlace(
            id = newFavoritePlaceId(),
            name = trimmedName,
            lat = lat,
            lng = lng,
            coordSystem = cs,
            address = trimmedAddress,
            folder = folder,
        )
        return try {
            val id = writer.addPlace(place)
            UserCommandResult.success(
                linkedMapOf<String, Any?>(
                    "id" to id,
                    "name" to trimmedName,
                    "folder" to folder,
                    "count" to listCount(),
                ),
            )
        } catch (e: FavoriteLimitExceeded) {
            UserCommandResult.failure(
                "FAVORITE_LIMIT_EXCEEDED",
                "收藏已达上限 ${e.limit} 条",
                suggestion = "删除不再需要的收藏后再添加",
            )
        }
    }

    /** 删除收藏地点。载荷 `{id}`。 */
    fun deleteFavorite(cmd: Command): UserCommandResult {
        val id = cmd.payload["id"]
        if (id !is String || id.trim().isEmpty()) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少必填参数 id（收藏条目 id）")
        }
        val deleted = writer.deletePlace(id.trim())
        if (!deleted) {
            return UserCommandResult.failure(
                "NOT_FOUND",
                "收藏 id 不存在：${id.trim()}",
                suggestion = "先读收藏列表取有效 id（Agent 无权凭空操作）",
            )
        }
        return UserCommandResult.success(
            linkedMapOf<String, Any?>("deleted" to true, "count" to listCount()),
        )
    }

    private fun listCount(): Int = store.list().size

    companion object {
        /** LLM 弱类型漂移：数字可包字符串（宽容解析）。 */
        fun asDouble(v: Any?): Double? = when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        }
    }
}

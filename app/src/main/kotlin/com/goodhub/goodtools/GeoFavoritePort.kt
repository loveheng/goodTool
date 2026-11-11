// 收藏地点类型化端口：读走 FavoritePlaceStore，写组装用户命令交
// CommandGateway.dispatchUser（唯一写入口，AI 侧注册表物理分离）。
// 纯 Kotlin，可 headless 单测；UI 不碰 KV / Command / JSON。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.ports.FavoritePlaceView
import com.goodhub.goodtools.core.service.FavoritePlaceStore

/** 写结果：结构化失败 + 写后最新收藏列表（standards §5.2）。 */
data class FavoriteWriteResult(
    val ok: Boolean,
    val places: List<FavoritePlaceView>,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

class GeoFavoritePort(
    private val store: FavoritePlaceStore,
    private val gateway: CommandGateway,
) {
    fun list(): List<FavoritePlaceView> = FavoritePlaceView.listFrom(store.list())

    fun add(
        name: String,
        lat: Double,
        lng: Double,
        folder: String? = null,
    ): FavoriteWriteResult = write(
        "user_geo_favorite_add",
        mapOf("name" to name, "lat" to lat, "lng" to lng, "folder" to folder),
    )

    fun delete(id: String): FavoriteWriteResult = write(
        "user_geo_favorite_delete",
        mapOf("id" to id),
    )

    private fun write(name: String, payload: Map<String, Any?>): FavoriteWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        return FavoriteWriteResult(
            ok = result.ok,
            places = list(),
            errorCode = result.errorCode,
            message = result.message,
            suggestion = result.suggestion,
        )
    }
}

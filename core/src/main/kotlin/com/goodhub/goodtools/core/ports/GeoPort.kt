// 时空计算 UI 适配层，移植自 lib/ui_ports/geo_port.dart。
// 坐标纠偏与测距为纯内核（不需 Key/权限）；静态图端口 Key 经注入懒读闭包
// 获取，未配置 fail-closed（ERR_AMAP_KEY_MISSING），UI 不接触 Key 明文。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.geo.AmapStaticMap
import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.CoordSystem
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.geo.StaticMapMarker
import com.goodhub.goodtools.core.service.FavoritePlace

/** 坐标点视图（类型化；遥测轨渲染用）。 */
data class GeoPointView(
    /** 坐标系标签（如 `WGS-84` / `GCJ-02` / `BD-09`）。 */
    val label: String,
    val lat: Double,
    val lng: Double,
) {
    /** 定点格式化（6 位小数 ≈ 0.1m 精度）。 */
    val formatted: String
        get() = "${"%.6f".format(lat)}, ${"%.6f".format(lng)}"
}

/** 坐标换算 / 测距结果视图。 */
data class GeoView(
    val ok: Boolean,
    /** 三坐标系下的同一点（成功时非空）。 */
    val points: List<GeoPointView> = emptyList(),
    /** 两点直线距离（米；测距时非空）。 */
    val distanceMeters: Double? = null,
    /** 机器码（失败时非空）。 */
    val errorCode: String? = null,
    /** 人类可读说明。 */
    val message: String? = null,
) {
    /** 距离展示串（米 → 千米自适应）。 */
    val distanceText: String
        get() {
            val meters = distanceMeters ?: return ""
            return if (meters < 1000) "%.1f m".format(meters)
            else "%.3f km".format(meters / 1000)
        }
}

/** 时空计算端口：坐标纠偏与测距（纯内核，无 Key/权限依赖，地图子页面永远可用）。 */
class GeoPort {
    /** 把一个 WGS-84 坐标换算到三种坐标系。 */
    fun convertPoint(lat: Double, lng: Double): GeoView {
        if (!valid(lat, lng)) {
            return GeoView(
                ok = false,
                errorCode = "INVALID_ARGUMENT",
                message = "经纬度越界（纬度 -90~90，经度 -180~180）",
            )
        }
        val source = GeoPoint(lat, lng)
        val gcj = CoordConvert.wgs84ToGcj02(source)
        val bd = CoordConvert.wgs84ToBd09(source)
        return GeoView(
            ok = true,
            points = listOf(
                GeoPointView(label = "WGS-84", lat = lat, lng = lng),
                GeoPointView(label = "GCJ-02", lat = gcj.lat, lng = gcj.lng),
                GeoPointView(label = "BD-09", lat = bd.lat, lng = bd.lng),
            ),
        )
    }

    /** 两点直线测距（米；坐标系无关）。 */
    fun distance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): GeoView {
        if (!valid(lat1, lng1) || !valid(lat2, lng2)) {
            return GeoView(
                ok = false,
                errorCode = "INVALID_ARGUMENT",
                message = "经纬度越界（纬度 -90~90，经度 -180~180）",
            )
        }
        val meters = CoordConvert.haversineMeters(GeoPoint(lat1, lng1), GeoPoint(lat2, lng2))
        return GeoView(ok = true, distanceMeters = meters)
    }

    companion object {
        /** 校验经纬度范围；越界返回带机器码的失败（不静默兜底）。 */
        fun valid(lat: Double, lng: Double): Boolean =
            lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180
    }
}

/** 收藏地点视图（类型化；地图子页面收藏列表渲染用）。 */
data class FavoritePlaceView(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    /** `GCJ02` / `WGS84`（域模型原样透传，UI 展示与静态图归一化据此判断）。 */
    val coordSystem: String,
    val address: String? = null,
    /** 收藏夹名；`''` = 未分类。 */
    val folder: String = "",
) {
    /** 坐标展示串（6 位小数，对齐 [GeoPointView.formatted] 口径）。 */
    val formatted: String
        get() = "${"%.6f".format(lat)}, ${"%.6f".format(lng)}"

    companion object {
        /** 域模型 → 视图模型（ui_ports 唯一出口；UI 禁直接消费 store 域模型）。 */
        fun fromFavorite(p: FavoritePlace) = FavoritePlaceView(
            id = p.id,
            name = p.name,
            lat = p.lat,
            lng = p.lng,
            coordSystem = p.coordSystem,
            address = p.address,
            folder = p.folder,
        )

        /** 批量映射。 */
        fun listFrom(places: List<FavoritePlace>) = places.map { fromFavorite(it) }
    }
}

/** 收藏夹分组（收藏夹 = 派生分组：夹名来自收藏的 folder 字段）。 */
data class FavoriteFolderGroup(
    /** 夹名；`''` = 未分类。 */
    val folder: String,
    val places: List<FavoritePlaceView>,
)

/** 按收藏夹分组（纯函数，headless 可单测）：
 * 非空夹名按字典序升序在前，未分类（`''`）恒在最后；
 * 组内保持收藏列表原顺序（按添加时间）。
 */
fun groupFavoritesByFolder(places: List<FavoritePlaceView>): List<FavoriteFolderGroup> {
    val folders = LinkedHashSet<String>()
    for (p in places) {
        if (p.folder.isNotEmpty()) folders.add(p.folder)
    }
    val ordered = buildList {
        addAll(folders.sorted())
        if (places.any { it.folder.isEmpty() }) add("")
    }
    return ordered.map { f ->
        FavoriteFolderGroup(folder = f, places = places.filter { it.folder == f })
    }
}

/** 静态地图预览结果（类型化；UI 只吃本视图，不碰 Key 明文）。 */
data class GeoStaticMapView(
    val ok: Boolean,
    /** 高德静态图 URL（成功时非空）。 */
    val url: String? = null,
    /** 机器码（失败时非空，如 `ERR_AMAP_KEY_MISSING`）。 */
    val errorCode: String? = null,
    val message: String? = null,
)

/** 简易地图端口：静态图 URL 构建（免 Native SDK 轻量渲染）。
 * Key/Secret 经注入的同步懒读闭包获取；未配置 Key fail-closed。
 */
class GeoMapPort(
    /** 高德 Web 服务 Key 懒读（未配置回 null）。 */
    val readKey: () -> String?,
    /** 数字签名密钥懒读（可选项，未配置回 null）。 */
    val readSecret: () -> String?,
) {
    /** 构建单点标记静态图 URL（收藏地点选中即渲染的场景）。
     * [coordSystem] 声明入参坐标系（收藏点默认 GCJ02），内核统一归一化。
     */
    fun staticMapUrl(
        lat: Double,
        lng: Double,
        coordSystem: String = "GCJ02",
        zoom: Int = 14,
        label: String? = null,
    ): GeoStaticMapView {
        val key = readKey()
        if (key.isNullOrEmpty()) {
            return GeoStaticMapView(
                ok = false,
                errorCode = "ERR_AMAP_KEY_MISSING",
                message = "未配置高德 Web 服务 Key",
            )
        }
        val url = AmapStaticMap.buildUrl(
            key = key,
            center = GeoPoint(lat, lng),
            zoom = zoom,
            size = 600 to 360,
            scale = 2,
            markers = listOf(StaticMapMarker(point = GeoPoint(lat, lng), label = label)),
            coordSystem = if (coordSystem == "WGS84") CoordSystem.WGS84 else CoordSystem.GCJ02,
            secret = readSecret(),
        )
        return GeoStaticMapView(ok = true, url = url)
    }
}

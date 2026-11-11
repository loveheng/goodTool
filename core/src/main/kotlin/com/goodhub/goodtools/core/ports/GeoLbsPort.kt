// 地理 LBS 用户端口（人机同源），移植自 lib/ui_ports/geo_lbs_port.dart。
// 与 MCP 工具面并列共享同一 GeoHttpProvider（同路径/同解析口径/同 Key 懒读），
// 差异只在出口——本端口吐类型化视图（UI 直接吃，禁 JSON 信封，R2）。
// 入参坐标默认 GCJ-02，请求高德前统一归一化——与 MCP geo_route 同口径。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.CoordSystem
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.goodhub.goodtools.core.mcp.GeoHttpException

/** 简单经纬度对（GCJ-02；与平台地图 SDK 的 LatLng 解耦，保持本层无 Android 依赖）。 */
data class PortLatLng(val lat: Double, val lng: Double)

/** 地点视图（地理编码 / POI 检索结果）。可序列化以便 SavedStateHandle 承担进程恢复。 */
data class PlaceView(
    val name: String,
    val lat: Double,
    val lng: Double,
    val id: String? = null,
    val address: String? = null,
    /** 省/市/区拼接（有则展示）。 */
    val district: String? = null,
) : java.io.Serializable {
    /** 坐标展示串（6 位小数，对齐 GeoPointView.formatted 口径）。 */
    val formatted: String
        get() = "${"%.6f".format(lat)}, ${"%.6f".format(lng)}"
}

/** 路线步骤视图（instruction + 可选折线，供画布叠加）。 */
data class RouteStepView(
    val instruction: String,
    val distanceMeters: Double? = null,
    val durationSec: Double? = null,
    /** 步骤折线（GCJ-02 点序列；高德 step.polyline 解析，画布 Polyline 叠加用）。 */
    val polyline: List<PortLatLng> = emptyList(),
    /** 高德 `step.orientation` 原样（中文绝对方位；transit 段常缺）。 */
    val orientation: String? = null,
)

/** 路线规划结果视图。 */
data class RouteView(
    val ok: Boolean,
    /** `walking` | `bicycling` | `driving` | `transit`。 */
    val mode: String? = null,
    val distanceMeters: Double? = null,
    val durationSec: Double? = null,
    val taxiCost: Double? = null,
    val steps: List<RouteStepView> = emptyList(),
    val errorCode: String? = null,
    val message: String? = null,
) {
    /** 耗时展示串（秒 → 分）。 */
    val durationText: String
        get() {
            val s = durationSec ?: return ""
            val min = Math.round(s / 60).toInt()
            return if (min >= 60) "${min / 60}小时${min % 60}分" else "${min}分钟"
        }

    /** 距离展示串（米 → 千米自适应）。 */
    val distanceText: String
        get() {
            val m = distanceMeters ?: return ""
            return if (m < 1000) "${m.toInt()} m" else "%.1f km".format(m / 1000)
        }
}

/** 搜索结果视图（地理编码 + POI 双源合并）。 */
data class GeoSearchView(
    val ok: Boolean,
    /** 合并结果（地理编码命中在前，POI 在后）。 */
    val places: List<PlaceView> = emptyList(),
    /** 单源失败但另一源成功时的告警（不静默吞错）。 */
    val warnings: List<String> = emptyList(),
    val errorCode: String? = null,
    val message: String? = null,
)

/** 地图页 LBS 端口：搜索选点 / 四模态路径规划。
 *  `open` 供平台原生实现（AMapSearch SDK）继承 override——原生优先、REST 父实现兜底双轨。 */
open class GeoLbsPort(val http: GeoHttpProvider) {

    /** 搜索地点：地理编码（地址→坐标）与 POI 关键字检索**双源合并**。
     * 双源都失败 → 失败视图（带首源机器码）；单源失败 → 成功 + warnings（不静默）。
     */
    open fun searchPlaces(
        keywords: String,
        city: String? = null,
        coordSystem: CoordSystem = CoordSystem.GCJ02,
        near: GeoPoint? = null,
    ): GeoSearchView {
        val kw = keywords.trim()
        if (kw.isEmpty()) {
            return GeoSearchView(ok = false, errorCode = "MISSING_ARGUMENT", message = "搜索词为空")
        }
        val warnings = mutableListOf<String>()
        val places = mutableListOf<PlaceView>()
        var firstError: Exception? = null

        // 源 1：地理编码。
        try {
            val query = mutableMapOf("address" to kw)
            city?.trim()?.takeIf { it.isNotEmpty() }?.let { query["city"] = it }
            val body = http.get("/v3/geocode/geo", query)
            val raw = body["geocodes"] as? List<*> ?: emptyList<Any>()
            for (e in raw) {
                val m = e as? Map<*, *> ?: continue
                val loc = parseLoc(m["location"] as? String)
                if (loc == null) continue
                places.add(
                    PlaceView(
                        name = (m["formatted_address"] as? String) ?: kw,
                        lat = loc.first,
                        lng = loc.second,
                        district = districtOf(m),
                    ),
                )
            }
        } catch (e: GeoHttpException) {
            warnings.add("geocode: ${e.code}")
            if (firstError == null) firstError = e
        }

        // 源 2：POI 关键字检索。
        try {
            val query = mutableMapOf("keywords" to kw, "offset" to "10")
            city?.trim()?.takeIf { it.isNotEmpty() }?.let { query["city"] = it }
            near?.let {
                val g = CoordConvert.normalize(it, coordSystem, CoordSystem.GCJ02)
                query["location"] = locQuery(g)
            }
            val body = http.get("/v3/place/text", query)
            val raw = body["pois"] as? List<*> ?: emptyList<Any>()
            for (e in raw) {
                val m = e as? Map<*, *> ?: continue
                val loc = parseLoc(m["location"] as? String)
                if (loc == null) continue
                places.add(
                    PlaceView(
                        id = m["id"] as? String,
                        name = (m["name"] as? String) ?: kw,
                        lat = loc.first,
                        lng = loc.second,
                        address = m["address"] as? String,
                        district = districtOf(m),
                    ),
                )
            }
        } catch (e: GeoHttpException) {
            warnings.add("poi: ${e.code}")
            if (firstError == null) firstError = e
        }

        if (places.isEmpty()) {
            val e = firstError
            return GeoSearchView(
                ok = false,
                errorCode = (e as? GeoHttpException)?.code ?: "NO_RESULT",
                message = (e as? GeoHttpException)?.message ?: "未找到匹配地点",
            )
        }
        return GeoSearchView(ok = true, places = places, warnings = warnings)
    }

    /** 四模态路径规划（与 MCP geo_route 同路径/同解析口径，另解析步骤折线）。
     * [mode] ∈ walking/bicycling/driving/transit；transit 时 [city] 必填（高德强制）。
     */
    open fun route(
        from: GeoPoint,
        to: GeoPoint,
        mode: String,
        city: String? = null,
        coordSystem: CoordSystem = CoordSystem.GCJ02,
    ): RouteView {
        if (mode !in setOf("walking", "bicycling", "driving", "transit")) {
            return RouteView(ok = false, errorCode = "INVALID_ARGUMENT", message = "未知出行方式：$mode")
        }
        if (mode == "transit" && city.isNullOrBlank()) {
            return RouteView(ok = false, errorCode = "CITY_REQUIRED", message = "公交规划须指定城市")
        }
        val gFrom = CoordConvert.normalize(from, coordSystem, CoordSystem.GCJ02)
        val gTo = CoordConvert.normalize(to, coordSystem, CoordSystem.GCJ02)
        val path = when (mode) {
            "walking" -> "/v3/direction/walking"
            "bicycling" -> "/v3/direction/bicycling"
            "transit" -> "/v3/direction/transit/integrated"
            else -> "/v3/direction/driving"
        }
        val query = mutableMapOf(
            "origin" to locQuery(gFrom),
            "destination" to locQuery(gTo),
        )
        if (mode == "transit") query["city"] = city!!.trim()

        return try {
            val body = http.get(path, query)
            parseRoute(body, mode)
        } catch (e: GeoHttpException) {
            RouteView(ok = false, mode = mode, errorCode = e.code, message = e.message)
        } catch (e: IllegalArgumentException) {
            RouteView(ok = false, mode = mode, errorCode = "AMAP_PARSE_ERROR", message = e.message)
        }
    }

    // ---------------------------------------------------------------------
    // 解析（口径对齐 GeoTool._parseRouteBody；另带步骤折线）
    // ---------------------------------------------------------------------

    private fun parseRoute(body: Map<String, Any?>, mode: String): RouteView {
        val route = body["route"] as? Map<*, *>
            ?: throw IllegalArgumentException("缺少 route 字段")
        val paths = route["paths"] as? List<*> ?: emptyList<Any>()
        val transits = route["transits"] as? List<*> ?: emptyList<Any>()
        val candidates = paths + transits
        val host = candidates.firstOrNull() as? Map<*, *>
            ?: throw IllegalArgumentException("route 下无 paths / transits 段")

        val distanceMeters = num(host["distance"])
        val durationSec = num(host["duration"])
        if (distanceMeters == null && durationSec == null) {
            throw IllegalArgumentException("路径段缺少 distance / duration")
        }

        val rawSteps = host["steps"] as? List<*> ?: emptyList<Any>()
        val steps = rawSteps.mapNotNull { s ->
            val m = s as? Map<*, *> ?: return@mapNotNull null
            RouteStepView(
                instruction = (m["instruction"] as? String) ?: "",
                distanceMeters = num(m["distance"]),
                durationSec = num(m["duration"]),
                polyline = parsePolyline(m["polyline"] as? String),
                orientation = (m["orientation"] as? String)?.trim(),
            )
        }

        val taxiCost = num(route["taxi_cost"]) ?: num(host["cost"])
        return RouteView(
            ok = true,
            mode = mode,
            distanceMeters = distanceMeters,
            durationSec = durationSec,
            taxiCost = taxiCost,
            steps = steps,
        )
    }

    companion object {
        /** `"lng,lat;lng,lat"` → 点序列（GCJ-02）。 */
        fun parsePolyline(raw: String?): List<PortLatLng> {
            if (raw.isNullOrEmpty()) return emptyList()
            return raw.split(";").mapNotNull { pair ->
                parseLoc(pair)?.let { PortLatLng(it.first, it.second) }
            }
        }

        /** `"lng,lat"` → (lat, lng)。 */
        fun parseLoc(raw: String?): Pair<Double, Double>? {
            if (raw == null) return null
            val parts = raw.split(",")
            if (parts.size != 2) return null
            val lng = parts[0].trim().toDoubleOrNull() ?: return null
            val lat = parts[1].trim().toDoubleOrNull() ?: return null
            return lat to lng
        }

        fun districtOf(m: Map<*, *>): String? {
            val province = m["province"] as? String
            val city = m["city"] as? String
            val district = m["district"] as? String
            val parts = buildList {
                if (!province.isNullOrEmpty()) add(province)
                if (!city.isNullOrEmpty() && city != province) add(city)
                if (!district.isNullOrEmpty()) add(district)
            }
            return parts.joinToString(" · ").ifEmpty { null }
        }

        fun locQuery(p: GeoPoint): String = "%.6f,%.6f".format(p.lng, p.lat)

        fun num(v: Any?): Double? = when (v) {
            is Number -> v.toDouble()
            is String -> v.toDoubleOrNull()
            else -> null
        }
    }
}

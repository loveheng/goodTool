// 高德原生 LBS 端口（AMapSearch 9.8.1，三合一 AAR）：继承 :core GeoLbsPort，
// override searchPlaces / route——原生 SDK 优先（同步调用），异常回落 REST 父实现。
// 原生链走 Native Key（manifest meta-data 鉴权），REST 链走 Web Key 懒读，双轨互补。
// 坐标系：原生 SDK 输入输出均为 GCJ-02（端口契约口径一致，无需转换）。
// UNCERTAIN: [2026-11-10] 真机未复验（原生搜索命中率/路线耗时），设备到位走查后删标。
package com.goodhub.goodtools

import android.content.Context
import android.util.Log
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.geocoder.GeocodeAddress
import com.amap.api.services.geocoder.GeocodeQuery
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.poisearch.PoiSearchV2
import com.amap.api.services.route.BusRouteResult
import com.amap.api.services.route.DriveRouteResult
import com.amap.api.services.route.Path
import com.amap.api.services.route.RideRouteResult
import com.amap.api.services.route.RouteSearch
import com.amap.api.services.route.WalkRouteResult
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.PlaceView
import com.goodhub.goodtools.core.ports.PortLatLng
import com.goodhub.goodtools.core.ports.RouteStepView
import com.goodhub.goodtools.core.ports.RouteView

class AmapLbsPort(context: Context, http: com.goodhub.goodtools.core.mcp.GeoHttpProvider) : GeoLbsPort(http) {
    private val appContext = context.applicationContext

    // 搜索 SDK 隐私合规（AMapException「先调 updatePrivacyShow/updatePrivacyAgree」）：
    // 幂等一次，nativeSearch/nativeRoute 首次调用前确保；未合规时 SDK 全接口拒绝。
    private val privacyEnsured = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun ensureSearchPrivacy() {
        if (privacyEnsured.compareAndSet(false, true)) {
            com.amap.api.services.core.ServiceSettings.updatePrivacyShow(appContext, true, true)
            com.amap.api.services.core.ServiceSettings.updatePrivacyAgree(appContext, true)
        }
    }

    /** 搜索：地理编码 + POI 双源合并（原生），任一源异常转 warnings，全败回落 REST。 */
    override fun searchPlaces(
        keywords: String,
        city: String?,
        coordSystem: com.goodhub.goodtools.core.geo.CoordSystem,
        near: GeoPoint?,
    ): GeoSearchView {
        return try {
            nativeSearch(keywords.trim(), city, near)
        } catch (e: Exception) {
            Log.w(TAG, "[LBS] 原生搜索失败，回落 REST：${e.message}")
            super.searchPlaces(keywords, city, coordSystem, near)
        }
    }

    private fun nativeSearch(kw: String, city: String?, near: GeoPoint?): GeoSearchView {
        ensureSearchPrivacy()
        if (kw.isEmpty()) {
            return GeoSearchView(ok = false, errorCode = "MISSING_ARGUMENT", message = "搜索词为空")
        }
        val warnings = mutableListOf<String>()
        val places = mutableListOf<PlaceView>()

        // 源 1：地理编码（同步）。
        try {
            val search = GeocodeSearch(appContext)
            val query = GeocodeQuery(kw, city ?: "")
            val addresses: List<GeocodeAddress> = search.getFromLocationName(query) ?: emptyList()
            for (a in addresses) {
                val p = a.latLonPoint ?: continue
                places.add(
                    PlaceView(
                        name = a.formatAddress ?: kw,
                        lat = p.latitude,
                        lng = p.longitude,
                        district = listOfNotNull(a.province, a.city, a.district)
                            .filter { it.isNotBlank() }
                            .distinct()
                            .joinToString(" · ")
                            .ifEmpty { null },
                    ),
                )
            }
        } catch (e: Exception) {
            warnings.add("geocode: ${(e as? AMapException)?.errorCode ?: e.message}")
        }

        // 源 2：POI 关键字检索（同步）——near 存在时设周边 bound（10km 半径，距离优先）。
        try {
            val query = PoiSearchV2.Query(kw, "", city ?: "").apply { pageSize = 10 }
            val search = PoiSearchV2(appContext, query)
            if (near != null) {
                search.bound = PoiSearchV2.SearchBound(
                    LatLonPoint(near.lat, near.lng),
                    10_000,
                )
            }
            val result = search.searchPOI()
            for (poi in result.pois ?: emptyList()) {
                val p = poi.latLonPoint ?: continue
                places.add(
                    PlaceView(
                        id = poi.poiId,
                        name = poi.title ?: kw,
                        lat = p.latitude,
                        lng = p.longitude,
                        address = poi.snippet,
                        district = listOfNotNull(poi.provinceName, poi.cityName, poi.adName)
                            .filter { it.isNotBlank() }
                            .distinct()
                            .joinToString(" · ")
                            .ifEmpty { null },
                    ),
                )
            }
        } catch (e: Exception) {
            warnings.add("poi: ${(e as? AMapException)?.errorCode ?: e.message}")
        }

        // 周边优先：near 存在时按到当前位置距离升序（地理编码源无城市约束会混入全国命中，
        // 不排序则远端结果压过周边 POI）。
        if (near != null) {
            places.sortBy { p ->
                val dLat = p.lat - near.lat
                val dLng = p.lng - near.lng
                dLat * dLat + dLng * dLng
            }
        }
        if (places.isEmpty()) {
            return GeoSearchView(ok = false, errorCode = "NO_RESULT", message = "未找到匹配地点", warnings = warnings)
        }
        return GeoSearchView(ok = true, places = places, warnings = warnings)
    }

    /** 四模态路径规划（原生同步），异常回落 REST 父实现。 */
    override fun route(
        from: GeoPoint,
        to: GeoPoint,
        mode: String,
        city: String?,
        coordSystem: com.goodhub.goodtools.core.geo.CoordSystem,
    ): RouteView {
        return try {
            nativeRoute(from, to, mode, city)
        } catch (e: Exception) {
            Log.w(TAG, "[LBS] 原生路线失败，回落 REST：${e.message}")
            super.route(from, to, mode, city, coordSystem)
        }
    }

    private fun nativeRoute(from: GeoPoint, to: GeoPoint, mode: String, city: String?): RouteView {
        ensureSearchPrivacy()
        if (mode !in setOf("walking", "bicycling", "driving", "transit")) {
            return RouteView(ok = false, errorCode = "INVALID_ARGUMENT", message = "未知出行方式：$mode")
        }
        if (mode == "transit" && city.isNullOrBlank()) {
            return RouteView(ok = false, errorCode = "CITY_REQUIRED", message = "公交规划须指定城市")
        }
        val search = RouteSearch(appContext)
        val fromPoint = LatLonPoint(from.lat, from.lng)
        val toPoint = LatLonPoint(to.lat, to.lng)
        val fromAndTo = RouteSearch.FromAndTo(fromPoint, toPoint)

        // 四模态各自的结果类（route 包顶层），Path 基类统一取距离/时长。
        val path: Path? = when (mode) {
            "walking" -> search.calculateWalkRoute(RouteSearch.WalkRouteQuery(fromAndTo))
                .paths?.firstOrNull()
            "bicycling" -> search.calculateRideRoute(
                RouteSearch.RideRouteQuery(fromAndTo, RouteSearch.RidingDefault),
            ).paths?.firstOrNull()
            "driving" -> search.calculateDriveRoute(
                RouteSearch.DriveRouteQuery(fromAndTo, RouteSearch.DrivingDefault, null, null, ""),
            ).paths?.firstOrNull()
            else -> search.calculateBusRoute(
                RouteSearch.BusRouteQuery(fromAndTo, RouteSearch.BusDefault, city!!, 0),
            ).paths?.firstOrNull()
        } ?: return RouteView(ok = false, mode = mode, errorCode = "NO_RESULT", message = "未找到可用路线")

        // 步骤映射：步行/骑行/驾车 step 有 instruction/orientation/polyline；
        // 公交 step 结构不同（分段含步行段与线路段），按「步行 X 米 + 乘坐线路」聚合为步骤。
        val steps = when (mode) {
            "walking" -> (path as com.amap.api.services.route.WalkPath).steps.map { s ->
                RouteStepView(
                    instruction = s.instruction ?: "",
                    distanceMeters = s.distance.toDouble(),
                    durationSec = s.duration.toDouble(),
                    polyline = s.polyline?.map { PortLatLng(it.latitude, it.longitude) } ?: emptyList(),
                    orientation = s.orientation?.trim(),
                )
            }
            "bicycling" -> (path as com.amap.api.services.route.RidePath).steps.map { s ->
                RouteStepView(
                    instruction = s.instruction ?: "",
                    distanceMeters = s.distance.toDouble(),
                    durationSec = s.duration.toDouble(),
                    polyline = s.polyline?.map { PortLatLng(it.latitude, it.longitude) } ?: emptyList(),
                    orientation = s.orientation?.trim(),
                )
            }
            "driving" -> (path as com.amap.api.services.route.DrivePath).steps.map { s ->
                RouteStepView(
                    instruction = s.instruction ?: "",
                    distanceMeters = s.distance.toDouble(),
                    durationSec = s.duration.toDouble(),
                    polyline = s.polyline?.map { PortLatLng(it.latitude, it.longitude) } ?: emptyList(),
                    orientation = s.orientation?.trim(),
                )
            }
            else -> (path as com.amap.api.services.route.BusPath).steps.map { s ->
                val line = s.busLines.firstOrNull()
                val walkDistance = s.walk?.distance?.toDouble()
                RouteStepView(
                    instruction = buildString {
                        walkDistance?.let { append("步行 %.0f 米；".format(it)) }
                        line?.busLineName?.let { append("乘坐 ").append(it) }
                    }.ifEmpty { "换乘段" },
                    distanceMeters = walkDistance,
                    durationSec = null,
                    polyline = line?.polyline?.map { PortLatLng(it.latitude, it.longitude) } ?: emptyList(),
                )
            }
        }
        return RouteView(
            ok = true,
            mode = mode,
            distanceMeters = path.distance.toDouble(),
            durationSec = path.duration.toDouble(),
            taxiCost = if (mode == "transit") (path as com.amap.api.services.route.BusPath).cost.toDouble() else null,
            steps = steps,
        )
    }

    companion object {
        private const val TAG = "AmapLbsPort"
    }
}

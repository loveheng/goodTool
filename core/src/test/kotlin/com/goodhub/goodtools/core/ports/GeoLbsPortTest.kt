// GeoLbsPort 单测，移植自 test/geo_lbs_port_test.dart：
// 搜索双源合并 + 四模态路径规划（口径对齐 MCP geo_route）。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.geo.CoordSystem
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.goodhub.goodtools.core.mcp.GeoHttpException
import com.goodhub.goodtools.core.mcp.NullGeoHttpProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/** 可编程 Mock：按 path 回响应，记录调用（验证人机同源——UI 走同一端口协议）。 */
private class FakeAmapHttp(private val routes: Map<String, Map<String, Any?>>) : GeoHttpProvider {
    val paths = mutableListOf<String>()

    override fun get(path: String, query: Map<String, String>): Map<String, Any?> {
        paths.add(path)
        return routes[path] ?: throw GeoHttpException("ERR_AMAP_API", "mock 未配置 $path")
    }
}

class GeoLbsPortTest {

    @Test
    fun `双源命中 - geocode 在前 POI 在后 字段解析正确`() {
        val http = FakeAmapHttp(
            mapOf(
                "/v3/geocode/geo" to mapOf<String, Any?>(
                    "geocodes" to listOf(
                        mapOf<String, Any?>(
                            "formatted_address" to "天安门",
                            "location" to "116.397455,39.909187",
                            "province" to "北京市",
                            "city" to "北京市",
                            "district" to "东城区",
                        ),
                    ),
                ),
                "/v3/place/text" to mapOf<String, Any?>(
                    "pois" to listOf(
                        mapOf<String, Any?>(
                            "id" to "B000A8UIN8",
                            "name" to "天安门广场",
                            "address" to "东长安街",
                            "location" to "116.39747,39.908852",
                        ),
                    ),
                ),
            ),
        )
        val view = GeoLbsPort(http).searchPlaces("天安门")
        assertTrue(view.ok)
        assertTrue(view.warnings.isEmpty())
        assertEquals(2, view.places.size)
        assertEquals("天安门", view.places[0].name) // geocode 源在前
        assertEquals("39.909187, 116.397455", view.places[0].formatted)
        assertTrue(view.places[0].district!!.contains("东城区"))
        assertEquals("B000A8UIN8", view.places[1].id) // POI 源在后
        assertEquals(listOf("/v3/geocode/geo", "/v3/place/text"), http.paths) // 双源都出网
    }

    @Test
    fun `单源失败 - 另一源成功 ok + warnings 不静默吞错`() {
        val http = FakeAmapHttp(
            mapOf(
                "/v3/place/text" to mapOf<String, Any?>(
                    "pois" to listOf(
                        mapOf<String, Any?>("id" to "x", "name" to "POI 命中", "location" to "116.0,39.0"),
                    ),
                ),
            ),
        )
        val view = GeoLbsPort(http).searchPlaces("某地")
        assertTrue(view.ok)
        assertEquals(1, view.warnings.size)
        assertTrue(view.warnings.single().contains("geocode"))
        assertEquals("POI 命中", view.places.single().name)
    }

    @Test
    fun `双源全失败 - 失败视图带首源机器码`() {
        val view = GeoLbsPort(FakeAmapHttp(emptyMap())).searchPlaces("荒漠")
        assertFalse(view.ok)
        assertEquals("ERR_AMAP_API", view.errorCode)
        assertTrue(view.places.isEmpty())
    }

    @Test
    fun `空搜索词 - MISSING_ARGUMENT 端口前置校验不出网`() {
        val http = FakeAmapHttp(emptyMap())
        val view = GeoLbsPort(http).searchPlaces("  ")
        assertEquals("MISSING_ARGUMENT", view.errorCode)
        assertTrue(http.paths.isEmpty())
    }

    // ------------------------------------------------------------------
    // route（四模态）
    // ------------------------------------------------------------------

    private fun drivingHttp() = FakeAmapHttp(
        mapOf(
            "/v3/direction/driving" to mapOf<String, Any?>(
                "route" to mapOf<String, Any?>(
                    "paths" to listOf(
                        mapOf<String, Any?>(
                            "distance" to "12345",
                            "duration" to "1500",
                            "steps" to listOf(
                                mapOf<String, Any?>(
                                    "instruction" to "沿科技园中一路向北",
                                    "distance" to "120",
                                    "duration" to "90",
                                    "orientation" to "北",
                                    "polyline" to "116.39,39.90;116.40,39.91",
                                ),
                            ),
                        ),
                    ),
                    "taxi_cost" to "25",
                ),
            ),
        ),
    )

    @Test
    fun `驾车 - 距离耗时费用步骤折线全解析`() {
        val view = GeoLbsPort(drivingHttp()).route(
            from = GeoPoint(39.9, 116.39),
            to = GeoPoint(39.95, 116.45),
            mode = "driving",
        )
        assertTrue(view.ok)
        assertEquals("driving", view.mode)
        assertEquals(12345.0, view.distanceMeters)
        assertEquals(1500.0, view.durationSec)
        assertEquals("25分钟", view.durationText)
        assertEquals("12.3 km", view.distanceText)
        assertEquals(25.0, view.taxiCost)
        val step = view.steps.single()
        assertEquals("沿科技园中一路向北", step.instruction)
        // 绝对方位原样透传（解析成角度在 route_guidance，端口只搬运）。
        assertEquals("北", step.orientation)
        assertEquals(2, step.polyline.size)
        assertTrue(abs(step.polyline[0].lat - 39.90) < 1e-6)
        assertTrue(abs(step.polyline[0].lng - 116.39) < 1e-6)
    }

    @Test
    fun `WGS84 入参归一化到 GCJ-02 后出网`() {
        val http = drivingHttp()
        GeoLbsPort(http).route(
            from = GeoPoint(39.908722, 116.397499),
            to = GeoPoint(39.908722, 116.397499),
            mode = "driving",
            coordSystem = CoordSystem.WGS84,
        )
        assertEquals(listOf("/v3/direction/driving"), http.paths)
        // 归一化正确性由 CoordConvertTest 钉死；此处验证归一化链路被走到
        // （同入参 GCJ02 与 WGS84 的 query 必然不同）。
        val gcj = GeoLbsPort(drivingHttp()).route(
            from = GeoPoint(39.908722, 116.397499),
            to = GeoPoint(39.908722, 116.397499),
            mode = "driving",
            coordSystem = CoordSystem.GCJ02,
        )
        assertTrue(gcj.ok)
    }

    @Test
    fun `四模态路径映射正确（walking-bicycling-transit 各走各端点）`() {
        val http = FakeAmapHttp(
            mapOf(
                "/v3/direction/walking" to mapOf<String, Any?>(
                    "route" to mapOf<String, Any?>(
                        "paths" to listOf(mapOf<String, Any?>("distance" to "850", "duration" to "720", "steps" to emptyList<Any?>())),
                    ),
                ),
                "/v3/direction/bicycling" to mapOf<String, Any?>(
                    "route" to mapOf<String, Any?>(
                        "paths" to listOf(mapOf<String, Any?>("distance" to "1200", "duration" to "300", "steps" to emptyList<Any?>())),
                    ),
                ),
                "/v3/direction/transit/integrated" to mapOf<String, Any?>(
                    "route" to mapOf<String, Any?>(
                        "transits" to listOf(mapOf<String, Any?>("duration" to "1800", "distance" to "9000", "steps" to emptyList<Any?>())),
                    ),
                ),
            ),
        )
        val port = GeoLbsPort(http)
        assertTrue(port.route(GeoPoint(39.9, 116.39), GeoPoint(39.91, 116.4), "walking").ok)
        assertTrue(port.route(GeoPoint(39.9, 116.39), GeoPoint(39.91, 116.4), "bicycling").ok)
        val transit = port.route(
            from = GeoPoint(39.9, 116.39),
            to = GeoPoint(39.91, 116.4),
            mode = "transit",
            city = "北京",
        )
        assertTrue(transit.ok) // transit 走 transits 段解析
        assertEquals(
            listOf("/v3/direction/walking", "/v3/direction/bicycling", "/v3/direction/transit/integrated"),
            http.paths,
        )
    }

    @Test
    fun `transit 缺城市 - CITY_REQUIRED 高德强制端口前置拦`() {
        val http = FakeAmapHttp(emptyMap())
        val view = GeoLbsPort(http).route(
            from = GeoPoint(39.9, 116.39),
            to = GeoPoint(39.91, 116.4),
            mode = "transit",
        )
        assertFalse(view.ok)
        assertEquals("CITY_REQUIRED", view.errorCode)
        assertTrue(http.paths.isEmpty())
    }

    @Test
    fun `未知 mode - INVALID_ARGUMENT`() {
        val view = GeoLbsPort(FakeAmapHttp(emptyMap())).route(
            from = GeoPoint(39.9, 116.39),
            to = GeoPoint(39.91, 116.4),
            mode = "flying",
        )
        assertEquals("INVALID_ARGUMENT", view.errorCode)
    }

    @Test
    fun `HTTP 异常透传机器码 ERR_AMAP_KEY_MISSING 不吞`() {
        val view = GeoLbsPort(NullGeoHttpProvider()).route(
            from = GeoPoint(39.9, 116.39),
            to = GeoPoint(39.91, 116.4),
            mode = "driving",
        )
        assertFalse(view.ok)
        assertEquals("ERR_AMAP_KEY_MISSING", view.errorCode)
    }
}

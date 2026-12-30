// geo 领域网关（S4）单测（移植自 test/geo_tool_test.dart）：
// 9 个 action 派发闭环 + 坐标归一化 + 错误口径 + G5 宽容解析。
//
// 全部走 Mock Provider，无网络、无 Key、无设备，结果 100% 确定性。
// 动作名与 product/geo.md 表格第一列 1:1 对账（domain_gateway §落地验证 G1）。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.mcp.CompassReading
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.goodhub.goodtools.core.mcp.GeoHttpException
import com.goodhub.goodtools.core.mcp.LocationReading
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.parseToPlain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private val beijingWgs = GeoPoint(39.9042, 116.4074)

/** Mock 传感器：按构造入参返回读数（null 模拟无权限/无硬件）。 */
private class MockSensor(
    private val reading: LocationReading? = null,
    private val compassReading: CompassReading? = null,
) : LocationSensorProvider {
    override fun current(): LocationReading? = reading
    override fun compass(): CompassReading? = compassReading
}

private class HttpCall(val path: String, val query: Map<String, String>)

/** Mock 高德 HTTP：按 path 返回固化响应，并记录调用（供断言查询串）。 */
private class MockHttp(private val responses: Map<String, Map<String, Any?>>) : GeoHttpProvider {
    val calls = mutableListOf<HttpCall>()

    override fun get(path: String, query: Map<String, String>): Map<String, Any?> {
        calls.add(HttpCall(path, query))
        return responses[path]
            ?: throw GeoHttpException("ERR_AMAP_API", "未被 mock 的路径 $path")
    }
}

private fun reading() = LocationReading(
    lat = beijingWgs.lat,
    lng = beijingWgs.lng,
    accuracy = 12.5,
    coordSystem = "WGS84",
    timestamp = 1700000000000L,
    altitude = 43.0,
)

private val drivingResponse = linkedMapOf<String, Any?>(
    "status" to "1",
    "route" to linkedMapOf<String, Any?>(
        "taxi_cost" to "38.5",
        "paths" to listOf(
            linkedMapOf<String, Any?>(
                "distance" to "12345",
                "duration" to "1500",
                "steps" to listOf(
                    linkedMapOf<String, Any?>(
                        "instruction" to "沿深南大道向东行驶",
                        "distance" to "500",
                        "duration" to "60",
                    ),
                ),
            ),
        ),
    ),
)

private val geocodeResponse = linkedMapOf<String, Any?>(
    "status" to "1",
    "geocodes" to listOf(
        linkedMapOf<String, Any?>(
            "formatted_address" to "北京市朝阳区xxx大厦",
            "province" to "北京市",
            "city" to "北京市",
            "district" to "朝阳区",
            "location" to "116.407400,39.904200",
        ),
    ),
)

private val regeoResponse = linkedMapOf<String, Any?>(
    "status" to "1",
    "regeocode" to linkedMapOf<String, Any?>(
        "formatted_address" to "北京市朝阳区科技园中一路10号",
        "addressComponent" to linkedMapOf<String, Any?>(
            "province" to "北京市",
            "city" to "北京市",
            "district" to "朝阳区",
            "township" to "xx街道",
        ),
        "pois" to listOf(linkedMapOf<String, Any?>("name" to "腾讯大厦")),
    ),
)

private val poiResponse = linkedMapOf<String, Any?>(
    "status" to "1",
    "pois" to listOf(
        linkedMapOf<String, Any?>(
            "id" to "B000A83:  ",
            "name" to "腾讯大厦",
            "type" to "商务写字楼",
            "address" to "科技园中一路10号",
            "location" to "116.407400,39.904200",
            "distance" to "120",
        ),
    ),
)

private val amapFailResponse = linkedMapOf<String, Any?>(
    "status" to "0",
    "info" to "INVALID_USER_SCODE",
    "infocode" to "10001",
)

@Suppress("UNCHECKED_CAST")
private fun parse(r: SubActionResult): Map<String, Any?> =
    parseToPlain(r.content.first()["text"] as String) as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun errorOf(r: SubActionResult): Map<String, Any?> = parse(r)["error"] as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun firstMapOf(items: List<*>): Map<String, Any?> = items.first() as Map<String, Any?>

class GeoToolTest {

    private val http = MockHttp(
        linkedMapOf(
            "/v3/direction/driving" to drivingResponse,
            "/v3/geocode/geo" to geocodeResponse,
            "/v3/geocode/regeo" to regeoResponse,
            "/v3/place/text" to poiResponse,
            "/v3/place/around" to poiResponse,
            "/v3/ip" to linkedMapOf<String, Any?>(
                "status" to "1",
                "province" to "北京市",
                "city" to "北京市",
                "adcode" to "110000",
                "rectangle" to "116.0,39.8;116.8,40.2",
            ),
        ),
    )
    private val tool = buildGeoTool(
        MockSensor(
            reading = reading(),
            compassReading = CompassReading(heading = 324.0, accuracy = 2),
        ),
        http,
        webKeyReader = { "TESTKEY" },
    )

    private fun run(action: String, params: Map<String, Any?>): Map<String, Any?> = parse(tool.call(action, params))

    // ---------------- 能力矩阵 1:1 对账（product/geo.md） ----------------

    @Test
    fun `geo 分类恰好注册 9 个 action，名称与能力文档一致`() {
        val schema = tool.toSchema()
        @Suppress("UNCHECKED_CAST")
        val props = (schema["inputSchema"] as Map<String, Any?>)["properties"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val enums = ((props["action"] as Map<String, Any?>)["enum"] as List<String>).sorted()
        assertEquals(
            listOf(
                "geo_compass", "geo_current", "geo_distance", "geo_geocode",
                "geo_ip_locate", "geo_reverse", "geo_route", "geo_search_poi", "geo_static_map",
            ),
            enums,
        )
    }

    // ---------------- geo_ip_locate / geo_current IP 兜底（域深化） ----------------

    @Test
    fun `geo_ip_locate：rectangle 中心点 加 省市 adcode 加 GCJ02`() {
        val j = run("geo_ip_locate", linkedMapOf())
        assertEquals(true, j["success"])
        assertEquals(40.0, j["lat"] as Double, 1e-9)
        assertEquals(116.4, j["lng"] as Double, 1e-9)
        assertEquals("GCJ02", j["coordSystem"])
        assertEquals("ip", j["source"])
        assertEquals("北京市", j["province"])
        assertEquals("北京市", j["city"])
        assertEquals("110000", j["adcode"])
    }

    @Test
    fun `geo_ip_locate 缺 rectangle AMAP_PARSE_ERROR（fail-closed）`() {
        val bad = MockHttp(linkedMapOf("/v3/ip" to linkedMapOf("status" to "1")))
        val t = buildGeoTool(MockSensor(reading = null), bad)
        val e = errorOf(t.call("geo_ip_locate", linkedMapOf()))
        assertTrue(e["code"].toString().startsWith("geo.geo_ip_locate:"))
        assertTrue(e["code"].toString().contains("AMAP_PARSE_ERROR"))
    }

    @Test
    fun `geo_current GPS 失败 IP 兜底（source=ip 缺省 GCJ02 不绕换算）`() {
        val t = buildGeoTool(MockSensor(reading = null), http)
        val j = parse(t.call("geo_current", linkedMapOf()))
        assertEquals(true, j["success"])
        assertEquals("ip", j["source"])
        assertEquals(40.0, j["lat"] as Double, 1e-9)
        assertEquals("GCJ02", j["coordSystem"])
        assertFalse(j.containsKey("accuracy"))
    }

    @Test
    fun `geo_current GPS 与 IP 兜底皆失败 PERMISSION_DENIED`() {
        val t = buildGeoTool(
            MockSensor(reading = null),
            MockHttp(linkedMapOf("/v3/ip" to linkedMapOf("status" to "0", "info" to "FAILED", "infocode" to "10000"))),
        )
        val e = errorOf(t.call("geo_current", linkedMapOf()))
        assertTrue(e["code"].toString().startsWith("geo.geo_current:"))
        assertTrue(e["code"].toString().contains("PERMISSION_DENIED"))
        assertTrue(e["message"].toString().contains("IP 定位兜底"))
    }

    @Test
    fun `geo_current GPS 正常时不出 IP 兜底（source=gps）`() {
        val before = http.calls.size
        val j = run("geo_current", linkedMapOf())
        assertEquals("gps", j["source"])
        assertEquals(before, http.calls.size)
    }

    @Test
    fun `geo_search_poi 传 near 走 place around（radius 生效）`() {
        val beforeAround = http.calls.count { it.path == "/v3/place/around" }
        run(
            "geo_search_poi",
            linkedMapOf(
                "keywords" to "咖啡馆",
                "near" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                "radius" to 1000,
            ),
        )
        val around = http.calls.filter { it.path == "/v3/place/around" }
        assertTrue(around.size > beforeAround)
        assertEquals("1000", around.last().query["radius"])
        assertNotNull(around.last().query["location"])
    }

    // ---------------- geo_current ----------------

    @Test
    fun `缺省按传感器原生坐标系输出`() {
        val j = run("geo_current", linkedMapOf())
        assertEquals(true, j["success"])
        assertEquals(beijingWgs.lat, j["lat"] as Double, 1e-9)
        assertEquals(beijingWgs.lng, j["lng"] as Double, 1e-9)
        assertEquals("WGS84", j["coordSystem"])
        assertEquals(12.5, j["accuracy"])
        assertEquals(43.0, j["altitude"])
        assertEquals(1700000000000L, j["timestamp"])
    }

    @Test
    fun `指定 coordSystem GCJ02 时输出火星坐标（发生正向偏移）`() {
        val j = run("geo_current", linkedMapOf("coordSystem" to "GCJ02"))
        assertEquals("GCJ02", j["coordSystem"])
        val g = CoordConvert.wgs84ToGcj02(beijingWgs)
        assertEquals(g.lat, j["lat"] as Double, 1e-9)
        assertEquals(g.lng, j["lng"] as Double, 1e-9)
    }

    @Test
    fun `无定位权限 PERMISSION_DENIED 带前缀`() {
        val denied = buildGeoTool(
            MockSensor(),
            // 无 /v3/ip 桩：IP 兜底同败，收敛为 PERMISSION_DENIED。
            MockHttp(linkedMapOf("/v3/geocode/geo" to geocodeResponse)),
        )
        val r = denied.call("geo_current", linkedMapOf())
        assertTrue(r.isError)
        val err = errorOf(r)
        assertTrue(err["code"].toString().startsWith("geo.geo_current:"))
        assertTrue(err["code"].toString().contains("PERMISSION_DENIED"))
    }

    // ---------------- geo_compass ----------------

    @Test
    fun `324 度 西北（含 accuracy）`() {
        val j = run("geo_compass", linkedMapOf())
        assertEquals(true, j["success"])
        assertEquals(324.0, j["heading"])
        assertEquals("西北", j["direction"])
        assertEquals(2L, j["accuracy"])
    }

    @Test
    fun `无磁力计硬件 PERMISSION_DENIED`() {
        val denied = buildGeoTool(MockSensor(), http)
        val err = errorOf(denied.call("geo_compass", linkedMapOf()))
        assertTrue(err["code"].toString().contains("PERMISSION_DENIED"))
    }

    // ---------------- geo_distance ----------------

    @Test
    fun `straight 直线测距 = 内核 Haversine（不依赖网络）`() {
        val j = run(
            "geo_distance",
            linkedMapOf(
                "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
            ),
        )
        assertEquals(true, j["success"])
        val expected = CoordConvert.haversineMeters(GeoPoint(39.9, 116.4), GeoPoint(39.91, 116.4))
        assertEquals(expected, j["meters"] as Double, 1e-6)
        assertEquals("straight", j["mode"])
    }

    @Test
    fun `G5 宽容解析 数字串入参亦可（与数值入参等价）`() {
        val a = GeoPoint(39.9, 116.4)
        val b = GeoPoint(39.91, 116.4)
        val expected = CoordConvert.haversineMeters(a, b)

        val strJ = run(
            "geo_distance",
            linkedMapOf(
                "from" to linkedMapOf("lat" to "39.9", "lng" to "116.4"),
                "to" to linkedMapOf("lat" to "39.91", "lng" to "116.4"),
            ),
        )
        val numJ = run(
            "geo_distance",
            linkedMapOf(
                "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
            ),
        )
        assertEquals(true, strJ["success"])
        assertEquals(expected, strJ["meters"] as Double, 1e-6)
        assertEquals(numJ["meters"], strJ["meters"])
    }

    @Test
    fun `road 模式取驾车距离与耗时（需 Key 的 HTTP 路径）`() {
        val j = run(
            "geo_distance",
            linkedMapOf(
                "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
                "mode" to "road",
            ),
        )
        assertEquals(true, j["success"])
        assertEquals(12345.0, j["meters"])
        assertEquals(1500.0, j["durationSec"])
        assertEquals("road", j["mode"])
    }

    @Test
    fun `未知 mode INVALID_ARGUMENT（不静默兜底 straight）`() {
        val err = errorOf(
            tool.call(
                "geo_distance",
                linkedMapOf(
                    "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                    "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
                    "mode" to "fly",
                ),
            ),
        )
        assertTrue(err["code"].toString().contains("INVALID_ARGUMENT"))
    }

    @Test
    fun `缺 from to MISSING_ARGUMENT`() {
        val err = errorOf(tool.call("geo_distance", linkedMapOf("mode" to "straight")))
        assertTrue(err["code"].toString().contains("MISSING_ARGUMENT"))
    }

    // ---------------- geo_geocode ----------------

    @Test
    fun `地址 坐标 加行政区划`() {
        val j = run("geo_geocode", linkedMapOf("address" to "北京市朝阳区xxx大厦"))
        assertEquals(true, j["success"])
        assertEquals(1L, j["count"])
        val results = j["results"] as List<*>
        val first = firstMapOf(results)
        assertEquals(39.9042, first["lat"] as Double, 1e-6)
        assertEquals(116.4074, first["lng"] as Double, 1e-6)
        assertEquals("北京市", first["city"])
    }

    @Test
    fun `city 附加进查询串提升命中率`() {
        run("geo_geocode", linkedMapOf("address" to "xxx大厦", "city" to "北京"))
        assertEquals("北京", http.calls.last().query["city"])
        assertEquals("/v3/geocode/geo", http.calls.last().path)
    }

    @Test
    fun `缺 address MISSING_ARGUMENT`() {
        val err = errorOf(tool.call("geo_geocode", linkedMapOf()))
        assertTrue(err["code"].toString().contains("MISSING_ARGUMENT"))
    }

    @Test
    fun `高德返回失败状态 infocode 透出为 machine code`() {
        val failing = buildGeoTool(MockSensor(), MockHttp(linkedMapOf("/v3/geocode/geo" to amapFailResponse)))
        val err = errorOf(failing.call("geo_geocode", linkedMapOf("address" to "x")))
        assertTrue(err["code"].toString().contains("10001"))
        assertEquals("INVALID_USER_SCODE", err["message"])
    }

    // ---------------- geo_reverse ----------------

    @Test
    fun `坐标 格式化地址与省市区镇`() {
        val j = run("geo_reverse", linkedMapOf("lat" to beijingWgs.lat, "lng" to beijingWgs.lng))
        assertEquals(true, j["success"])
        assertTrue(j["formattedAddress"] is String)
        assertEquals("北京市", j["city"])
        assertEquals("朝阳区", j["district"])
        assertEquals("xx街道", j["town"])
        assertEquals("腾讯大厦", j["poiName"])
    }

    @Test
    fun `入参按 WGS84 解释 请求前归一化到 GCJ02`() {
        run("geo_reverse", linkedMapOf("lat" to beijingWgs.lat, "lng" to beijingWgs.lng, "coordSystem" to "WGS84"))
        val g = CoordConvert.wgs84ToGcj02(beijingWgs)
        assertEquals("%.6f".format(g.lng) + "," + "%.6f".format(g.lat), http.calls.last().query["location"])
        // WGS-84 坐标已被纠偏（≠ 原样透传）
        assertTrue(
            http.calls.last().query["location"] !=
                "%.6f".format(beijingWgs.lng) + "," + "%.6f".format(beijingWgs.lat),
        )
    }

    @Test
    fun `geo_reverse 缺 lat lng MISSING_ARGUMENT`() {
        val err = errorOf(tool.call("geo_reverse", linkedMapOf("lat" to 39.9)))
        assertTrue(err["code"].toString().contains("MISSING_ARGUMENT"))
    }

    // ---------------- geo_search_poi ----------------

    @Test
    fun `关键字检索返回 POI 列表`() {
        val j = run("geo_search_poi", linkedMapOf("keywords" to "腾讯大厦"))
        assertEquals(true, j["success"])
        assertEquals(1L, j["count"])
        val poi = firstMapOf(j["pois"] as List<*>)
        assertEquals("腾讯大厦", poi["name"])
        assertEquals(39.9042, poi["lat"] as Double, 1e-6)
        assertEquals(120.0, poi["distance"])
    }

    @Test
    fun `near 周边检索 坐标归一化后写入 location`() {
        run(
            "geo_search_poi",
            linkedMapOf(
                "keywords" to "咖啡",
                "near" to linkedMapOf("lat" to beijingWgs.lat, "lng" to beijingWgs.lng),
                "radius" to 1000,
            ),
        )
        val g = CoordConvert.wgs84ToGcj02(beijingWgs)
        assertEquals("%.6f".format(g.lng) + "," + "%.6f".format(g.lat), http.calls.last().query["location"])
        assertEquals("1000", http.calls.last().query["radius"])
    }

    @Test
    fun `geo_search_poi 缺 keywords MISSING_ARGUMENT`() {
        val err = errorOf(tool.call("geo_search_poi", linkedMapOf()))
        assertTrue(err["code"].toString().contains("MISSING_ARGUMENT"))
    }

    // ---------------- geo_route ----------------

    @Test
    fun `驾车 距离 耗时 步骤 打车费全链路`() {
        val j = run(
            "geo_route",
            linkedMapOf(
                "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
                "mode" to "driving",
            ),
        )
        assertEquals(true, j["success"])
        assertEquals(12345.0, j["distanceMeters"])
        assertEquals(1500.0, j["durationSec"])
        assertEquals(38.5, j["taxiCost"])
        val steps = j["steps"] as List<*>
        assertEquals(1, steps.size)
        assertEquals("沿深南大道向东行驶", firstMapOf(steps)["instruction"])
        assertEquals("driving", j["mode"])
        assertEquals("/v3/direction/driving", http.calls.last().path)
    }

    @Test
    fun `步行 骑行 公交各自映射到对应高德端点`() {
        val walkingHttp = MockHttp(
            linkedMapOf(
                "/v3/direction/walking" to drivingResponse,
                "/v3/direction/bicycling" to drivingResponse,
                "/v3/direction/transit/integrated" to drivingResponse,
            ),
        )
        val t = buildGeoTool(MockSensor(), walkingHttp)
        val base = linkedMapOf<String, Any?>(
            "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
            "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
        )
        t.call("geo_route", base + linkedMapOf("mode" to "walking"))
        assertEquals("/v3/direction/walking", walkingHttp.calls.last().path)
        t.call("geo_route", base + linkedMapOf("mode" to "bicycling"))
        assertEquals("/v3/direction/bicycling", walkingHttp.calls.last().path)
        t.call("geo_route", base + linkedMapOf("mode" to "transit", "city" to "北京"))
        assertEquals("/v3/direction/transit/integrated", walkingHttp.calls.last().path)
        assertEquals("北京", walkingHttp.calls.last().query["city"])
    }

    @Test
    fun `transit 缺 city 由起点自动逆推注入城市`() {
        val derivedHttp = MockHttp(
            linkedMapOf(
                "/v3/geocode/regeo" to regeoResponse,
                "/v3/direction/transit/integrated" to drivingResponse,
            ),
        )
        val t = buildGeoTool(MockSensor(), derivedHttp)
        val r = t.call(
            "geo_route",
            linkedMapOf(
                "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
                "mode" to "transit",
            ),
        )
        assertTrue(!r.isError) { "expected success, got: ${r.errorMessage}" }
        assertEquals("北京市", derivedHttp.calls.last { it.path == "/v3/direction/transit/integrated" }.query["city"])
    }

    @Test
    fun `transit 缺 city 逆推未果 MISSING_ARGUMENT（含自愈指引）`() {
        // regeo 返回空数组（高德对无法识别城市的口径）→ 逆推失败 → 显式缺参不静默兜底。
        val emptyCityHttp = MockHttp(
            linkedMapOf(
                "/v3/geocode/regeo" to linkedMapOf<String, Any?>(
                    "status" to "1",
                    "regeocode" to linkedMapOf<String, Any?>(
                        "addressComponent" to linkedMapOf<String, Any?>("city" to emptyList<Any?>()),
                    ),
                ),
            ),
        )
        val t = buildGeoTool(MockSensor(), emptyCityHttp)
        val err = errorOf(
            t.call(
                "geo_route",
                linkedMapOf(
                    "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                    "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
                    "mode" to "transit",
                ),
            ),
        )
        assertTrue(err["code"].toString().contains("MISSING_ARGUMENT"))
        assertTrue(err["message"].toString().contains("geo_reverse"))
    }

    @Test
    fun `非法 mode INVALID_ARGUMENT`() {
        val err = errorOf(
            tool.call(
                "geo_route",
                linkedMapOf(
                    "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                    "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
                    "mode" to "teleport",
                ),
            ),
        )
        assertTrue(err["code"].toString().contains("INVALID_ARGUMENT"))
    }

    // ---------------- geo_static_map ----------------

    private fun queryOf(url: String): Map<String, String> {
        val q = url.substringAfter('?')
        return q.split("&").associate {
            val kv = it.split("=", limit = 2)
            kv[0] to java.net.URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
        }
    }

    @Test
    fun `产出 HTTPS 静态图 URL（真 Render 免 SDK）`() {
        val j = run(
            "geo_static_map",
            linkedMapOf(
                "center" to linkedMapOf("lat" to 39.9042, "lng" to 116.4074),
                "zoom" to 12,
                "size" to "750*400",
            ),
        )
        assertEquals(true, j["success"])
        val url = j["url"] as String
        assertTrue(url.startsWith("https://restapi.amap.com/v3/staticmap?"))
        val q = queryOf(url)
        assertEquals("TESTKEY", q["key"])
        assertEquals("12", q["zoom"])
        assertEquals("750*400", q["size"])
    }

    @Test
    fun `markers 与 paths 编码进 URL 且路径自动 RDP 抽稀`() {
        val longPath = (0 until 300).map {
            linkedMapOf("lat" to 39.9 + it * 0.0001, "lng" to 116.4 + it * 0.0001)
        }
        val j = run(
            "geo_static_map",
            linkedMapOf(
                "markers" to listOf(linkedMapOf("lat" to 39.9042, "lng" to 116.4074, "label" to "A")),
                "paths" to listOf(linkedMapOf("points" to longPath, "weight" to 4)),
                "autoFit" to true,
            ),
        )
        val q = queryOf(j["url"] as String)
        assertTrue(q["markers"]!!.contains("A"))
        assertTrue(q["paths"]!!.contains(";"))
        // 抽稀后 URL 远低于触发 414 的 2048 上限
        assertTrue((j["url"] as String).length < 2048)
        assertTrue(q["zoom"]!!.toInt() in 3..17)
    }

    @Test
    fun `未配 Web Key ERR_AMAP_KEY_MISSING`() {
        val noKey = buildGeoTool(MockSensor(), http)
        val err = errorOf(noKey.call("geo_static_map", linkedMapOf()))
        assertTrue(err["code"].toString().contains("ERR_AMAP_KEY_MISSING"))
    }

    @Test
    fun `secret 触发数字签名（防 INVALID_USER_SCODE）`() {
        val signed = buildGeoTool(
            MockSensor(),
            http,
            webKeyReader = { "TESTKEY" },
            secretReader = { "SECRET" },
        )
        val j = parse(
            signed.call("geo_static_map", linkedMapOf("center" to linkedMapOf("lat" to 39.9042, "lng" to 116.4074))),
        )
        val sig = queryOf(j["url"] as String)["sig"]!!
        assertTrue(Regex("^[0-9a-f]{32}$").containsMatchIn(sig))
    }

    // ---------------- 派发门禁与错误口径 ----------------

    @Test
    fun `未知 action UNKNOWN_ACTION 带 geo 前缀文本`() {
        val r = tool.call("nope", linkedMapOf())
        assertTrue(r.isError)
        val text = r.content.first()["text"] as String
        assertTrue(text.startsWith("[geo.nope:"))
        assertTrue(text.contains("UNKNOWN_ACTION"))
    }

    @Test
    fun `错误码统一带 geo action 前缀 isError 与 success 同源派生`() {
        val r = tool.call("geo_geocode", linkedMapOf())
        assertTrue(r.isError)
        assertFalse(r.success)
        assertTrue(errorOf(r)["code"].toString().startsWith("geo.geo_geocode:"))
        assertEquals(true, r.toMcpResult()["isError"])
    }
}

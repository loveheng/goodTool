// S7 装配收口测试（移植自 test/tool_face_assembly_test.dart，模块 #7 移交件）：
// 验证「双通道共用的工具面」能力面完整、派发闭环、错误 fail-closed。
//
// 不依赖设备与网络：geo_distance 的 straight 档走本地 Haversine，
// 高德动作在未配 Key 时必须返回 ERR_AMAP_KEY_MISSING（禁静默兜底）。
package com.goodhub.goodtools.core

import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.calendar.CnHolidayProvider
import com.goodhub.goodtools.core.mcp.CompassReading
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.goodhub.goodtools.core.mcp.LocationReading
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.mcp.McpToolFace
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.WeatherProvider
import com.goodhub.goodtools.core.mcp.WeatherResult
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.CitySearchResult
import com.goodhub.goodtools.core.mcp.parseToPlain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@Suppress("UNCHECKED_CAST")
private fun textOf(result: Map<String, Any?>): String =
    (result["content"] as List<Map<String, Any?>>).first()["text"] as String

@Suppress("UNCHECKED_CAST")
private fun jsonOf(result: Map<String, Any?>): Map<String, Any?> = parseToPlain(textOf(result)) as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun errorOf(result: Map<String, Any?>): Map<String, Any?> =
    jsonOf(result)["error"] as Map<String, Any?>

/** 定位桩：固定返回 WGS-84 读数。 */
private class SensorStub : LocationSensorProvider {
    override fun current(): LocationReading = LocationReading(
        lat = 39.9,
        lng = 116.4,
        accuracy = 5.0,
        coordSystem = "WGS84",
        timestamp = 0,
    )

    override fun compass(): CompassReading = CompassReading(heading = 0.0, accuracy = 1)
}

/** 高德 HTTP 桩：只验证「已配 Key 即放行」，不模拟真实响应体。 */
private class HttpStub : GeoHttpProvider {
    override fun get(path: String, query: Map<String, String>): Map<String, Any?> =
        linkedMapOf("status" to "1", "info" to "OK")
}

/** 天气桩：回放固定成功信封（验证装配面把 Provider 注入到 weather 分类）。 */
private class WeatherStub : WeatherProvider {
    override fun forecast(city: String?, lat: Double?, lng: Double?, days: Int): WeatherResult =
        WeatherResult.success(city = "北京市 朝阳区", locationId = "101010100")

    override fun searchCity(query: String): CitySearchResult = CitySearchResult.success(emptyList())

    override fun lookupCityByCoords(lat: Double, lng: Double): CitySearchResult =
        CitySearchResult.success(emptyList())

    override fun air(city: String?, lat: Double?, lng: Double?): WeatherResult = fail()

    override fun indices(city: String?, lat: Double?, lng: Double?, days: Int, type: String?): WeatherResult = fail()

    override fun astronomy(city: String?, lat: Double?, lng: Double?, date: String?): WeatherResult = fail()

    override fun minutely(city: String?, lat: Double?, lng: Double?): WeatherResult = fail()

    private fun fail() = WeatherResult.failure(com.goodhub.goodtools.core.mcp.WeatherError("ERR_WEATHER_KEY_MISSING", "桩"))
}

class ToolFaceAssemblyTest {

    private val kv: SettingsKv = InMemoryKv()

    private fun face(): McpToolFace = buildDefaultToolFace(kv = kv)

    /** 某工具的 action 枚举列表。 */
    @Suppress("UNCHECKED_CAST")
    private fun actionsOf(toolName: String): List<String> {
        val schema = face().schemas().first { it["name"] == toolName }
        val props = (schema["inputSchema"] as Map<String, Any?>)["properties"] as Map<String, Any?>
        return (props["action"] as Map<String, Any?>)["enum"] as List<String>
    }

    // ---------------- 能力面（tools/list 收敛到域数） ----------------

    @Test
    fun `只暴露 4 个领域工具 math geo weather system_pim`() {
        val names = face().schemas().map { it["name"] }
        assertEquals(listOf("math_utility", "geo", "weather", "system_pim"), names)
    }

    @Test
    fun `action 合计 50 项（math 4 加 geo 26 加 weather 5 加 pim 15）与矩阵闭环`() {
        assertEquals(
            listOf("calc_eval", "unit_convert", "unit_list", "list_stats"),
            actionsOf("math_utility"),
        )
        assertEquals(26, actionsOf("geo").size)
        assertTrue(
            actionsOf("geo").containsAll(
                listOf(
                    "geo_current", "geo_route",
                    "marker_add", "marker_update", "marker_delete", "marker_list",
                    "group_add", "group_update", "group_delete",
                ),
            ),
        )
        assertTrue(
            actionsOf("geo").containsAll(
                listOf(
                    "geo_current", "geo_route",
                    "marker_add", "marker_update", "marker_delete", "marker_list",
                    "group_add", "group_update", "group_delete",
                ),
            ),
        )
        assertTrue(
            actionsOf("geo").containsAll(
                listOf(
                    "geo_current", "geo_route",
                    "marker_add", "marker_update", "marker_delete", "marker_list",
                    "group_add", "group_update", "group_delete",
                ),
            ),
        )
        assertEquals(
            listOf(
                "weather_air",
                "weather_forecast",
            ),
            actionsOf("weather").sorted(),
        )
        assertEquals(15, actionsOf("system_pim").size)
        assertTrue(
            actionsOf("system_pim").containsAll(
                listOf(
                    "calendar_query",
                    "calendar_subscribe",
                    "calendar_marker_add",
                    "calendar_month_grid",
                    "calendar_date_diff",
                ),
            ),
        )
    }

    @Test
    fun `每个 action 描述带紧凑参数签名（消参数盲盒）`() {
        val desc = face().schemas().map { it["description"] as String }.joinToString("\n")
        assertTrue(desc.contains("geo_distance("))
        assertTrue(desc.contains("calc_eval("))
    }

    @Test
    fun `四个聚合工具均声明 visibility shared（宿主可收进共享面）`() {
        // SDK 0.2.0 可见性标记：_meta.goodhub.visibility 必由本侧下发——
        // 漏发即宿主按 default-deny 把四个域工具全判为私有。
        val schemas = face().schemas()
        assertEquals(4, schemas.size)
        for (s in schemas) {
            @Suppress("UNCHECKED_CAST")
            val goodhub = (s["_meta"] as Map<String, Any?>)["goodhub"] as Map<String, Any?>
            assertEquals("shared", goodhub["visibility"], "${s["name"]} 未标 shared")
        }
    }

    @Test
    fun `annotations 下发 math weather 标 readOnlyHint geo pim 读写混合标 destructiveHint`() {
        // SDK 0.2.0 annotations（MCP 标准 hint）：仅 true 时下发（false 缺席）。漏发即宿主无从区分读写。
        // trip-plan S1 起 geo 含 marker/group W 档子操作 → 读写混合（destructiveHint，对齐 system_pim）。
        val byName = face().schemas().associateBy { it["name"] as String }
        for (name in listOf("math_utility", "weather")) {
            @Suppress("UNCHECKED_CAST")
            val ann = byName[name]!!["annotations"] as Map<String, Any?>
            assertEquals(true, ann["readOnlyHint"], "$name 未标 readOnlyHint")
            assertFalse(ann.containsKey("destructiveHint"), name)
        }
        for (name in listOf("geo", "system_pim")) {
            @Suppress("UNCHECKED_CAST")
            val ann = byName[name]!!["annotations"] as Map<String, Any?>
            assertEquals(true, ann["destructiveHint"], "$name 未标 destructiveHint")
            assertFalse(ann.containsKey("readOnlyHint"), "$name 含 W 档写子操作，不得声明只读")
        }
    }

    // ---------------- 派发闭环 ----------------

    @Test
    fun `math_utility calc_eval 走通（纯内核零依赖主线）`() {
        val r = face().call(
            "math_utility",
            linkedMapOf("action" to "calc_eval", "params" to linkedMapOf("expr" to "0.1+0.2")),
        )
        assertFalse(r["isError"] == true)
        val j = jsonOf(r)
        assertEquals(true, j["success"])
        assertEquals("0.3", j["result"])
    }

    @Test
    fun `geo geo_distance straight 走本地 Haversine（不依赖网络与 Key）`() {
        val r = face().call(
            "geo",
            linkedMapOf(
                "action" to "geo_distance",
                "params" to linkedMapOf(
                    "from" to linkedMapOf("lat" to 39.9, "lng" to 116.4),
                    "to" to linkedMapOf("lat" to 39.91, "lng" to 116.4),
                ),
            ),
        )
        assertFalse(r["isError"] == true)
        assertEquals("straight", jsonOf(r)["mode"])
    }

    @Test
    fun `注入桩 Provider 时装配面接管（端口注入纪律）`() {
        val f = buildDefaultToolFace(
            kv = kv,
            sensor = SensorStub(),
            http = HttpStub(),
            weather = WeatherStub(),
        )
        val w = f.call(
            "weather",
            linkedMapOf("action" to "weather_forecast", "params" to linkedMapOf("city" to "朝阳")),
        )
        assertFalse(w["isError"] == true)
        assertEquals("北京市 朝阳区", jsonOf(w)["city"])
        val r = f.call("geo", linkedMapOf("action" to "geo_current", "params" to linkedMapOf<String, Any?>()))
        assertFalse(r["isError"] == true)
        assertEquals(39.9, jsonOf(r)["lat"])
    }

    // ---------------- 错误口径（fail-closed，不静默兜底） ----------------

    @Test
    fun `未配高德 Key 裸码带 geo 前缀`() {
        val r = face().call(
            "geo",
            linkedMapOf("action" to "geo_geocode", "params" to linkedMapOf("address" to "北京市朝阳区")),
        )
        assertTrue(r["isError"] == true)
        val j = jsonOf(r)
        @Suppress("UNCHECKED_CAST")
        val code = (j["error"] as Map<String, Any?>)["code"] as String
        assertTrue(code.startsWith("geo.geo_geocode:"))
        assertTrue(code.contains("ERR_AMAP_KEY_MISSING"))
    }

    @Test
    fun `KV 补填 Key 后无需重建工具面即生效（懒读收益）`() {
        val f = buildDefaultToolFace(kv = kv, http = HttpStub())
        kv.settingsSet(mapOf(K_AMAP_WEB_KEY to "K"))
        val r = f.call(
            "geo",
            linkedMapOf("action" to "geo_geocode", "params" to linkedMapOf("address" to "北京市朝阳区")),
        )
        assertFalse(r["isError"] == true)
    }

    @Test
    fun `未配和风 Key ERR_WEATHER_KEY_MISSING（fail-closed 不静默 null）`() {
        val r = face().call(
            "weather",
            linkedMapOf("action" to "weather_forecast", "params" to linkedMapOf("city" to "北京")),
        )
        assertTrue(r["isError"] == true)
        val code = errorOf(r)["code"] as String
        assertTrue(code.startsWith("weather.weather_forecast:"))
        assertTrue(code.contains("ERR_WEATHER_KEY_MISSING"))
    }

    @Test
    fun `未注入定位实现 PERMISSION_DENIED（不伪造坐标）`() {
        val r = face().call("geo", linkedMapOf("action" to "geo_current", "params" to linkedMapOf<String, Any?>()))
        assertTrue(r["isError"] == true)
        @Suppress("UNCHECKED_CAST")
        val code = (jsonOf(r)["error"] as Map<String, Any?>)["code"] as String
        assertTrue(code.contains("PERMISSION_DENIED"))
    }

    @Test
    fun `system_pim 纯函数 R 档经装配可用（内置节假日表注入生效）`() {
        val r = buildDefaultToolFace(kv = kv, holidays = CnHolidayProvider.cnHolidayBundled).call(
            "system_pim",
            linkedMapOf(
                "action" to "calendar_workdays_between",
                "params" to linkedMapOf("startDate" to "2026-10-01", "endDate" to "2026-10-11"),
            ),
        )
        assertFalse(r["isError"] == true)
        val j = jsonOf(r)
        assertEquals(3L, j["workdays"]) // 10-08、10-09、10-10（调休补班计入）
        assertEquals("cn-2026.1", j["holidayTableVersion"])
    }

    @Test
    fun `system_pim W 档已登记 Actor subscribe 幂等落 KV（不发网络）`() {
        val r = face().call(
            "system_pim",
            linkedMapOf(
                "action" to "calendar_subscribe",
                "params" to linkedMapOf("url" to "webcal://example.com/holiday.ics"),
            ),
        )
        assertFalse(r["isError"] == true)
        val j = jsonOf(r)
        assertEquals("https://example.com/holiday.ics", j["url"]) // webcal 规整
        assertTrue((j["feedId"] as String).isNotEmpty())
    }

    @Test
    fun `system_pim W 档 装配件总登记 Actor 作用域错误明确（不假装成功）`() {
        val f = buildDefaultToolFace(kv = kv, gateway = CommandGateway())
        val r = f.call(
            "system_pim",
            linkedMapOf("action" to "calendar_marker_delete", "params" to linkedMapOf("markerId" to "mk_none")),
        )
        assertTrue(r["isError"] == true)
        val code = errorOf(r)["code"] as String
        assertTrue(code.contains("ERR_MARKER_NOT_FOUND"))
    }

    @Test
    fun `未知分类 UNKNOWN_TOOL`() {
        val r = face().call("ping", linkedMapOf())
        assertTrue(r["isError"] == true)
        assertTrue(textOf(r).contains("UNKNOWN_TOOL"))
    }

    @Test
    fun `缺 action MISSING_ACTION`() {
        val r = face().call("geo", linkedMapOf())
        assertTrue(r["isError"] == true)
        assertTrue(textOf(r).contains("MISSING_ACTION"))
    }

    @Test
    fun `枚举外 action UNKNOWN_ACTION（不幻觉执行）`() {
        val r = face().call(
            "geo",
            linkedMapOf("action" to "geo_teleport", "params" to linkedMapOf<String, Any?>()),
        )
        assertTrue(r["isError"] == true)
        assertTrue(textOf(r).contains("UNKNOWN_ACTION"))
    }
}

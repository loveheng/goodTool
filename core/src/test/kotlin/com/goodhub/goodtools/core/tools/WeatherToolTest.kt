// S5b weather 领域网关适配层测试（移植自 test/weather_tool_test.dart）：
// Mock WeatherProvider 走通派发闭环与错误口径。
//
// 断言对齐 product/weather.md：出参双轨信封、错误恒带 code/message/suggestion、
// 预警恒为空数组（弱依赖）、days 越界与经纬度不成对一律带码返回（不静默兜底）。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.mcp.CitySearchResult
import com.goodhub.goodtools.core.mcp.NullWeatherProvider
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.WeatherError
import com.goodhub.goodtools.core.mcp.WeatherErr
import com.goodhub.goodtools.core.mcp.WeatherProvider
import com.goodhub.goodtools.core.mcp.WeatherResult
import com.goodhub.goodtools.core.mcp.parseToPlain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@Suppress("UNCHECKED_CAST")
private fun jsonOf(r: SubActionResult): Map<String, Any?> =
    parseToPlain(r.content.first()["text"] as String) as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun errOf(r: SubActionResult): Map<String, Any?> = jsonOf(r)["error"] as Map<String, Any?>

/** 调用参数快照（供断言透传是否保真）。 */
private class ForecastParams(
    val city: String?,
    val lat: Double?,
    val lng: Double?,
    val days: Int,
)

/** 天气端口桩：回放固定信封并记录入参。 */
private class MockWeather(
    private val result: WeatherResult,
    private val onCall: ((ForecastParams) -> Unit)? = null,
) : WeatherProvider {
    override fun forecast(city: String?, lat: Double?, lng: Double?, days: Int): WeatherResult {
        onCall?.invoke(ForecastParams(city, lat, lng, days))
        return result
    }

    override fun searchCity(query: String): CitySearchResult = CitySearchResult.success(emptyList())

    override fun lookupCityByCoords(lat: Double, lng: Double): CitySearchResult =
        CitySearchResult.success(emptyList())

    override fun air(city: String?, lat: Double?, lng: Double?): WeatherResult = result

    override fun indices(city: String?, lat: Double?, lng: Double?, days: Int, type: String?): WeatherResult = result

    override fun astronomy(city: String?, lat: Double?, lng: Double?, date: String?): WeatherResult = result

    override fun minutely(city: String?, lat: Double?, lng: Double?): WeatherResult = result
}

class WeatherToolTest {

    private val okNow = linkedMapOf<String, Any?>(
        "temp" to "18",
        "text" to "多云",
        "windDir" to "东北风",
        "windScale" to "2",
        "humidity" to "45",
        "precip" to "0.0",
    )
    private val okForecast = listOf(
        linkedMapOf<String, Any?>(
            "date" to "2026-10-20",
            "tempMin" to "10",
            "tempMax" to "20",
            "textDay" to "晴",
            "textNight" to "多云",
            "precip" to "0.0",
        ),
    )

    private fun okResult(
        city: String = "北京市 朝阳区",
        locationId: String = "101010100",
        isCached: Boolean = false,
    ): WeatherResult = WeatherResult.success(
        city = city,
        locationId = locationId,
        updateTime = "2026-10-20T12:00+08:00",
        now = okNow,
        forecast = okForecast,
        alerts = emptyList(),
        isCached = isCached,
    )

    // ---------------- 能力面对账 ----------------

    @Test
    fun `weather 分类恰好 5 个 action（forecast 加域深化四件）`() {
        @Suppress("UNCHECKED_CAST")
        val props = (buildWeatherTool(NullWeatherProvider()).toSchema()["inputSchema"]
            as Map<String, Any?>)["properties"] as Map<String, Any?>
        val actions = ((props["action"] as Map<String, Any?>)["enum"] as List<String>).sorted()
        assertEquals(
            listOf(
                "weather_air",
                "weather_astronomy",
                "weather_forecast",
                "weather_indices",
                "weather_minutely",
            ),
            actions,
        )
    }

    @Test
    fun `描述带紧凑参数签名（消参数盲盒）`() {
        val desc = buildWeatherTool(NullWeatherProvider()).toSchema()["description"] as String
        assertTrue(desc.contains("weather_forecast("))
        assertTrue(desc.contains("days?: int"))
    }

    // ---------------- 派发闭环 ----------------

    @Test
    fun `成功：出参为完整双轨信封（含 now forecast alerts isCached）`() {
        val cat = buildWeatherTool(MockWeather(okResult()))
        val r = cat.call("weather_forecast", linkedMapOf("city" to "北京"))
        assertFalse(r.isError)
        val j = jsonOf(r)
        assertEquals(true, j["success"])
        assertEquals("北京市 朝阳区", j["city"])
        assertEquals("101010100", j["locationId"])
        assertEquals(okNow, j["now"])
        assertEquals(okForecast, j["forecast"])
        assertTrue((j["alerts"] as List<*>).isEmpty()) // 弱依赖：无预警恒 []
        assertEquals(false, j["isCached"])
        assertEquals(3L, j["days"]) // 缺省 3
    }

    @Test
    fun `days 缺省 3 显式 7 均原样透传给 Provider`() {
        val calls = mutableListOf<Int>()
        val cat = buildWeatherTool(
            MockWeather(okResult(), onCall = { calls.add(it.days) }),
        )
        cat.call("weather_forecast", linkedMapOf("city" to "北京"))
        cat.call("weather_forecast", linkedMapOf("city" to "北京", "days" to 7))
        assertEquals(listOf(3, 7), calls)
    }

    @Test
    fun `G5 宽容解析：days 数字串等价于数值`() {
        val calls = mutableListOf<Int>()
        val cat = buildWeatherTool(
            MockWeather(okResult(), onCall = { calls.add(it.days) }),
        )
        val r = cat.call("weather_forecast", linkedMapOf("city" to "北京", "days" to "7"))
        assertFalse(r.isError)
        assertEquals(listOf(7), calls)
    }

    @Test
    fun `经纬度入参透传（成对）`() {
        var gotLat: Double? = null
        var gotLng: Double? = null
        val cat = buildWeatherTool(
            MockWeather(okResult(), onCall = { gotLat = it.lat; gotLng = it.lng }),
        )
        val r = cat.call("weather_forecast", linkedMapOf("lat" to 39.9042, "lng" to 116.4074))
        assertFalse(r.isError)
        assertEquals(39.9042, gotLat)
        assertEquals(116.4074, gotLng)
    }

    @Test
    fun `缓存命中：isCached 原样透出`() {
        val cat = buildWeatherTool(MockWeather(okResult(isCached = true)))
        val j = jsonOf(cat.call("weather_forecast", linkedMapOf("city" to "北京")))
        assertEquals(true, j["isCached"])
    }

    @Test
    fun `出参省略空字段（city locationId updateTime 缺失时不吐 null）`() {
        val cat = buildWeatherTool(MockWeather(WeatherResult.success()))
        val j = jsonOf(cat.call("weather_forecast", linkedMapOf()))
        assertFalse(j.containsKey("city"))
        assertFalse(j.containsKey("now"))
        assertTrue((j["forecast"] as List<*>).isEmpty())
        assertTrue((j["alerts"] as List<*>).isEmpty())
    }

    // ---------------- 错误口径（永不静默 null，前缀由派发层注入） ----------------

    @Test
    fun `未注入真实源 ERR_WEATHER_KEY_MISSING 加 suggestion`() {
        val cat = buildWeatherTool(NullWeatherProvider())
        val r = cat.call("weather_forecast", linkedMapOf("city" to "北京"))
        assertTrue(r.isError)
        assertTrue(errOf(r)["code"].toString().startsWith("weather.weather_forecast:"))
        assertTrue(errOf(r)["code"].toString().contains("ERR_WEATHER_KEY_MISSING"))
        assertNotNull(errOf(r)["suggestion"])
    }

    @Test
    fun `城市查无 ERR_CITY_NOT_FOUND 透传（带 suggestion）`() {
        val cat = buildWeatherTool(
            MockWeather(
                WeatherResult.failure(
                    WeatherError(WeatherErr.cityNotFound, "查无此城：火星", suggestion = "检查城市名写法，或改用经纬度查询"),
                ),
            ),
        )
        val e = errOf(cat.call("weather_forecast", linkedMapOf("city" to "火星")))
        assertTrue(e["code"].toString().contains("ERR_CITY_NOT_FOUND"))
        assertTrue(e["suggestion"].toString().contains("经纬度"))
    }

    @Test
    fun `回退链全空 ERR_LOCATION_UNAVAILABLE`() {
        val cat = buildWeatherTool(
            MockWeather(
                WeatherResult.failure(
                    WeatherError(WeatherErr.locationUnavailable, "无法确定位置", suggestion = "在设置页预设城市，或授予定位权限"),
                ),
            ),
        )
        val e = errOf(cat.call("weather_forecast", linkedMapOf()))
        assertTrue(e["code"].toString().contains("ERR_LOCATION_UNAVAILABLE"))
    }

    @Test
    fun `days 越界 INVALID_ARGUMENT（不静默兜底为 3）`() {
        val cat = buildWeatherTool(MockWeather(okResult()))
        for (bad in listOf(0, 8, -1)) {
            val e = errOf(cat.call("weather_forecast", linkedMapOf("city" to "北京", "days" to bad)))
            assertTrue(e["code"].toString().contains("INVALID_ARGUMENT"), "$bad")
        }
    }

    @Test
    fun `days 非整数 INVALID_ARGUMENT`() {
        val cat = buildWeatherTool(MockWeather(okResult()))
        val e = errOf(cat.call("weather_forecast", linkedMapOf("city" to "北京", "days" to "三天")))
        assertTrue(e["code"].toString().contains("INVALID_ARGUMENT"))
    }

    @Test
    fun `lat lng 不成对 MISSING_ARGUMENT`() {
        val cat = buildWeatherTool(MockWeather(okResult()))
        val e = errOf(cat.call("weather_forecast", linkedMapOf("lat" to 39.9)))
        assertTrue(e["code"].toString().contains("MISSING_ARGUMENT"))
    }

    @Test
    fun `lat 非数值 INVALID_ARGUMENT`() {
        val cat = buildWeatherTool(MockWeather(okResult()))
        val e = errOf(cat.call("weather_forecast", linkedMapOf("lat" to "abc", "lng" to 116.4)))
        assertTrue(e["code"].toString().contains("INVALID_ARGUMENT"))
    }

    @Test
    fun `枚举外 action UNKNOWN_ACTION（不幻觉执行）`() {
        val cat = buildWeatherTool(NullWeatherProvider())
        val r = cat.call("weather_time_machine", linkedMapOf())
        assertTrue(r.isError)
        assertTrue(r.content.first()["text"].toString().contains("UNKNOWN_ACTION"))
    }

    // ---------------- 域深化四件派发冒烟（air / indices / astronomy / minutely） ----------------

    @Test
    fun `weather_air：now 投影到 air 键 加 失败信封透传`() {
        val cat = buildWeatherTool(
            MockWeather(
                WeatherResult.success(
                    city = "北京市 朝阳区",
                    updateTime = "2026-10-20T12:00+08:00",
                    now = linkedMapOf("aqi" to "55", "category" to "良"),
                ),
            ),
        )
        val j = jsonOf(cat.call("weather_air", linkedMapOf("city" to "北京")))
        assertEquals(true, j["success"])
        assertEquals("55", (j["air"] as Map<*, *>)["aqi"])
        assertEquals(false, j["isCached"])

        val bad = buildWeatherTool(
            MockWeather(WeatherResult.failure(WeatherError(WeatherErr.keyMissing, "Key 未配置"))),
        )
        @Suppress("UNCHECKED_CAST")
        val e = jsonOf(bad.call("weather_air", linkedMapOf()))["error"] as Map<String, Any?>
        assertTrue(e["code"].toString().contains("KEY_MISSING"))
    }

    @Test
    fun `weather_indices：列表投影 加 days=2 拒绝 加 type 非数字拒绝`() {
        val cat = buildWeatherTool(
            MockWeather(
                WeatherResult.success(
                    forecast = listOf(linkedMapOf("date" to "2026-10-20", "name" to "穿衣指数", "level" to "5")),
                ),
            ),
        )
        val j = jsonOf(cat.call("weather_indices", linkedMapOf("days" to 3)))
        assertEquals(1, (j["indices"] as List<*>).size)
        assertEquals(3L, j["days"])

        for (bad in listOf(
            linkedMapOf<String, Any?>("days" to 2),
            linkedMapOf<String, Any?>("type" to "abc"),
            linkedMapOf<String, Any?>("days" to "x"),
        )) {
            @Suppress("UNCHECKED_CAST")
            val e = jsonOf(cat.call("weather_indices", bad))["error"] as Map<String, Any?>
            assertTrue(e["code"].toString().contains("INVALID_ARGUMENT"), "$bad 应被拒")
        }
        @Suppress("UNCHECKED_CAST")
        val miss = jsonOf(cat.call("weather_indices", linkedMapOf("lat" to 39.9)))["error"] as Map<String, Any?>
        assertTrue(miss["code"].toString().contains("MISSING_ARGUMENT"))
    }

    @Test
    fun `weather_astronomy：now 投影到 solar 键 加 date 格式校验`() {
        val cat = buildWeatherTool(
            MockWeather(
                WeatherResult.success(now = linkedMapOf("sunrise" to "06:15", "sunset" to "17:35")),
            ),
        )
        val j = jsonOf(cat.call("weather_astronomy", linkedMapOf("date" to "2026-10-25")))
        assertEquals("06:15", (j["solar"] as Map<*, *>)["sunrise"])
        @Suppress("UNCHECKED_CAST")
        val e = jsonOf(cat.call("weather_astronomy", linkedMapOf("date" to "10-25")))["error"] as Map<String, Any?>
        assertTrue(e["code"].toString().contains("INVALID_ARGUMENT"))
    }

    @Test
    fun `weather_minutely：summary 加序列投影`() {
        val cat = buildWeatherTool(
            MockWeather(
                WeatherResult.success(
                    now = linkedMapOf("summary" to "未来两小时不会下雨"),
                    forecast = listOf(linkedMapOf("fxTime" to "2026-10-20T12:05+08:00", "precip" to "0.0")),
                ),
            ),
        )
        val j = jsonOf(cat.call("weather_minutely", linkedMapOf()))
        assertEquals("未来两小时不会下雨", j["summary"])
        assertEquals(1, (j["minutely"] as List<*>).size)
    }
}

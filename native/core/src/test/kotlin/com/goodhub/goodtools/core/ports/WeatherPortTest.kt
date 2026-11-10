// WeatherPort 单测，移植自 test/weather_port_test.dart：
// 类型化映射 + 失败信封 + 入参校验（UI 拿类型化对象，不碰 MCP 文本信封，R2）。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.mcp.CitySearchResult
import com.goodhub.goodtools.core.mcp.QCityOption
import com.goodhub.goodtools.core.mcp.WeatherErr
import com.goodhub.goodtools.core.mcp.WeatherError
import com.goodhub.goodtools.core.mcp.WeatherProvider
import com.goodhub.goodtools.core.mcp.WeatherResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class FakeProvider(var result: WeatherResult) : WeatherProvider {
    var lookupResult: CitySearchResult = CitySearchResult.success(emptyList())
    var callCount = 0
    var lastArgs: Map<String, Any?> = emptyMap()

    override fun forecast(city: String?, lat: Double?, lng: Double?, days: Int): WeatherResult {
        callCount++
        lastArgs = mapOf("city" to city, "lat" to lat, "lng" to lng, "days" to days)
        return result
    }

    override fun searchCity(query: String): CitySearchResult =
        CitySearchResult.success(emptyList())

    override fun lookupCityByCoords(lat: Double, lng: Double): CitySearchResult {
        callCount++
        lastArgs = mapOf("lat" to lat, "lng" to lng)
        return lookupResult
    }

    override fun air(city: String?, lat: Double?, lng: Double?): WeatherResult = stub()
    override fun indices(city: String?, lat: Double?, lng: Double?, days: Int, type: String?): WeatherResult = stub()
    override fun astronomy(city: String?, lat: Double?, lng: Double?, date: String?): WeatherResult = stub()
    override fun minutely(city: String?, lat: Double?, lng: Double?): WeatherResult = stub()

    private fun stub() = WeatherResult.failure(WeatherError(WeatherErr.keyMissing, "桩"))
}

class WeatherPortTest {

    @Test
    fun `成功信封类型化映射 - now 逐日 预警字段保真`() {
        val provider = FakeProvider(
            WeatherResult.success(
                city = "北京市 朝阳区",
                locationId = "101010100",
                updateTime = "2026-10-20T08:00+08:00",
                now = mapOf<String, Any?>(
                    "text" to "晴", "temp" to "12", "feelsLike" to "10",
                    "humidity" to "45", "windDir" to "北风", "windScale" to "3",
                ),
                forecast = listOf(
                    mapOf<String, Any?>(
                        "fxDate" to "2026-10-20", "textDay" to "晴",
                        "tempMax" to "18", "tempMin" to "8", "humidity" to "40",
                        "windDirDay" to "北风", "windScaleDay" to "3", "precip" to "0.0",
                    ),
                    mapOf<String, Any?>(
                        "fxDate" to "2026-10-21", "textDay" to "多云",
                        "tempMax" to "16", "tempMin" to "9",
                    ),
                ),
                alerts = listOf(
                    mapOf<String, Any?>(
                        "title" to "大风蓝色预警", "severity" to "蓝色", "text" to "阵风 7 级",
                    ),
                ),
            ),
        )
        val v = WeatherPort(provider).forecast(city = "北京", days = 3)

        assertTrue(v.ok)
        assertEquals("北京市 朝阳区", v.city)
        assertEquals("2026-10-20T08:00+08:00", v.updateTime)
        assertEquals("晴", v.now!!.text)
        assertEquals("12", v.now!!.temp)
        assertEquals("10", v.now!!.feelsLike)
        assertEquals(2, v.days.size)
        assertEquals("2026-10-20", v.days.first().date)
        assertEquals("8 ~ 18℃", v.days.first().tempRange)
        assertEquals("9 ~ 16℃", v.days.last().tempRange)
        assertEquals("0.0", v.days.first().precip)
        assertEquals(1, v.alerts.size)
        assertEquals("大风蓝色预警", v.alerts.first().title)
        assertEquals("蓝色", v.alerts.first().severity)
        // 参数透传：city 原样、days 缺省 3。
        assertEquals("北京", provider.lastArgs["city"])
        assertEquals(3, provider.lastArgs["days"])
    }

    @Test
    fun `空城市名 = 不传（交由 Provider 回退链处理）`() {
        val provider = FakeProvider(WeatherResult.success())
        WeatherPort(provider).forecast(city = "   ")
        assertNull(provider.lastArgs["city"])
    }

    @Test
    fun `缓存回放标记透传 isCached`() {
        val provider = FakeProvider(WeatherResult.success(city = "郑州市", isCached = true))
        val v = WeatherPort(provider).forecast(city = "郑州")
        assertTrue(v.ok)
        assertTrue(v.isCached)
    }

    @Test
    fun `Key 缺失 - ERR_WEATHER_KEY_MISSING 带建议`() {
        val provider = FakeProvider(
            WeatherResult.failure(
                WeatherError(
                    WeatherErr.keyMissing,
                    "和风天气 API Key 未配置",
                    suggestion = "请在 App 设置页填入 QWeather API Key",
                ),
            ),
        )
        val v = WeatherPort(provider).forecast(city = "北京")
        assertFalse(v.ok)
        assertEquals(WeatherErr.keyMissing, v.errorCode)
        assertTrue(v.suggestion!!.contains("设置页"))
        assertTrue(v.days.isEmpty())
        assertTrue(v.alerts.isEmpty())
    }

    @Test
    fun `未知错误码兜底为 ERR_WEATHER_UNKNOWN`() {
        // Dart 侧 failure(null)：error 缺失 → 端口兜 ERR_WEATHER_UNKNOWN（不透传 null）。
        val provider = FakeProvider(WeatherResult(success = false, error = null))
        val v = WeatherPort(provider).forecast(city = "x")
        assertFalse(v.ok)
        assertEquals("ERR_WEATHER_UNKNOWN", v.errorCode)
    }

    @Test
    fun `days 越界 - INVALID_ARGUMENT 不打到 Provider`() {
        val provider = FakeProvider(WeatherResult.success())
        val port = WeatherPort(provider)
        for (d in listOf(0, 8, -1)) {
            val v = port.forecast(days = d)
            assertFalse(v.ok, "days=$d 应被拒")
            assertEquals("INVALID_ARGUMENT", v.errorCode)
        }
        assertEquals(0, provider.callCount)
    }

    @Test
    fun `lat-lng 只给一个 - MISSING_ARGUMENT 不猜另一半`() {
        val provider = FakeProvider(WeatherResult.success())
        val v = WeatherPort(provider).forecast(lat = 39.9)
        assertFalse(v.ok)
        assertEquals("MISSING_ARGUMENT", v.errorCode)
        assertEquals(0, provider.callCount)
    }

    @Test
    fun `lat-lng 成对 - 透传 Provider`() {
        val provider = FakeProvider(WeatherResult.success())
        val v = WeatherPort(provider).forecast(lat = 39.9, lng = 116.4)
        assertTrue(v.ok)
        assertEquals(39.9, provider.lastArgs["lat"])
        assertEquals(116.4, provider.lastArgs["lng"])
    }

    @Test
    fun `坐标反查城市 - 候选类型化投影保真`() {
        val provider = FakeProvider(WeatherResult.success()).apply {
            lookupResult = CitySearchResult.success(
                listOf(
                    QCityOption(name = "北京市 朝阳区", lat = 39.92, lng = 116.43, locationId = "101010100"),
                ),
            )
        }
        val v = WeatherPort(provider).lookupCityByCoords(lat = 39.9215, lng = 116.4345)
        assertTrue(v.ok)
        assertEquals(1, v.options.size)
        val o = v.options.single()
        assertEquals("北京市 朝阳区", o.name)
        assertEquals(39.92, o.lat)
        assertEquals(116.43, o.lng)
        assertEquals("101010100", o.locationId)
        assertEquals(39.9215, provider.lastArgs["lat"])
        assertEquals(116.4345, provider.lastArgs["lng"])
    }

    @Test
    fun `坐标反查失败信封带机器码透传（不静默空列表）`() {
        val provider = FakeProvider(WeatherResult.success()).apply {
            lookupResult = CitySearchResult.failure(
                WeatherError(
                    WeatherErr.keyMissing,
                    "和风天气 API Key 未配置",
                    suggestion = "请在 App 设置页填入 QWeather API Key",
                ),
            )
        }
        val v = WeatherPort(provider).lookupCityByCoords(lat = 39.9, lng = 116.4)
        assertFalse(v.ok)
        assertEquals(WeatherErr.keyMissing, v.errorCode)
        assertTrue(v.suggestion!!.contains("设置页"))
    }
}

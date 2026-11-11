// S5c 和风真实源测试（移植自 test/qweather_provider_test.dart，核心断言子集）：
// 起本地 HttpServer 走通**真实请求链路**，逐条断言 product/weather.md 硬性约束：
// 两阶段查询、五级回退链、200 内业务码拦截、unit=m、lng,lat 顺序、预警弱依赖、
// TTL 缓存、429 频控回退、Host 归一化与真因透传、singleflight / 429 冷却。
package com.goodhub.goodtools.core.mcp

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.time.Instant
import java.util.concurrent.Executors

class QWeatherProviderTest {

    private lateinit var server: HttpServer
    private val kv = InMemoryKv()
    private val seen = mutableListOf<URI>()
    private var clockNow: Instant = Instant.parse("2026-10-20T04:00:00Z")

    // 可控故障注入
    private var forcedBodyCode: String? = null
    private var forcedStatus: Int? = null
    private var warningBroken = false
    private var lookupCount = 0
    private var nowCount = 0
    private var dailyCount = 0
    private var forcedErrorBody: Map<String, Any?>? = null
    private var forcedOkBody: Map<String, Any?>? = null

    private fun startStub() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newSingleThreadExecutor()
        server.createContext("/") { exchange ->
            val uri = exchange.requestURI
            synchronized(this@QWeatherProviderTest) {
                seen.add(uri)
                val p = uri.path
                fun send(status: Int, body: String) {
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    exchange.sendResponseHeaders(status, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
                fun sendMap(status: Int, body: Map<String, Any?>) =
                    send(status, encode(body))
                if (forcedStatus != null) {
                    send(forcedStatus!!, encode(forcedErrorBody ?: emptyMap<String, Any?>()))
                    exchange.close()
                    return@createContext
                }
                when (p) {
                    "/geo/v2/city/lookup", "/v2/city/lookup" -> {
                        lookupCount++
                        val q = queryOf(uri)["location"]
                        sendMap(
                            200,
                            if (q == "未知之城" || q == "-160.00,0.00") EMPTY_LOOKUP_BODY else LOOKUP_BODY,
                        )
                    }
                    "/v7/weather/now" -> {
                        nowCount++
                        if (forcedOkBody != null) sendMap(200, forcedOkBody!!)
                        else sendMap(200, if (forcedBodyCode == null) NOW_BODY else codeBody(forcedBodyCode!!))
                    }
                    "/v7/weather/3d", "/v7/weather/7d" -> {
                        dailyCount++
                        sendMap(200, if (forcedBodyCode == null) DAILY_BODY else codeBody(forcedBodyCode!!))
                    }
                    "/v7/warning/now" -> {
                        if (warningBroken) sendMap(500, mapOf("code" to "500"))
                        else sendMap(200, WARNING_BODY)
                    }
                    "/v7/air/now" -> sendMap(200, AIR_BODY)
                    "/v7/indices/1d", "/v7/indices/3d" -> sendMap(200, INDICES_BODY)
                    "/v7/astronomy/solar" -> sendMap(200, SOLAR_BODY)
                    "/v7/minutely/5m" -> sendMap(200, MINUTELY_BODY)
                    else -> sendMap(404, codeBody("404"))
                }
            }
            exchange.close()
        }
        server.start()
    }

    private fun resetStub() {
        synchronized(this) {
            seen.clear()
            clockNow = Instant.parse("2026-10-20T04:00:00Z")
            forcedBodyCode = null
            forcedStatus = null
            warningBroken = false
            lookupCount = 0
            nowCount = 0
            dailyCount = 0
            forcedErrorBody = null
            forcedOkBody = null
        }
    }

    private fun provider(
        sensor: LocationSensorProvider = NullLocationSensorProvider(),
        ttlMs: Long = QWEATHER_CACHE_TTL_MS,
        pacingMs: Long = 0,
    ): QWeatherProvider = QWeatherProvider(
        kv = kv,
        sensor = sensor,
        apiHostOverride = server.address.hostName,
        port = server.address.port,
        scheme = "http",
        ttlMs = ttlMs,
        pacingMs = pacingMs,
        clock = { clockNow },
    )

    // ------------------------------------------------------------------
    // 两阶段查询与出参
    // ------------------------------------------------------------------

    @Test
    fun `城市名 GeoAPI 换 LocationID 出参用完整行政链`() {
        setup()
        val r = provider().forecast(city = "朝阳")
        assertEquals(true, r.success)
        assertEquals("101010100", r.locationId)
        assertEquals("北京市 朝阳区", r.city) // 非用户输入原词，消重名歧义
        assertEquals("18", r.now!!["temp"])
        assertEquals(1, r.forecast.size)
        assertEquals(1, r.alerts.size)
        assertEquals(false, r.isCached)
        assertEquals(1, lookupCount)
    }

    @Test
    fun `同名城市第二次命中映射缓存`() {
        setup()
        val p = provider()
        p.forecast(city = "朝阳")
        p.forecast(city = "朝阳")
        assertEquals(1, lookupCount)
        assertEquals(1, nowCount) // 第二次走天气 TTL 缓存，连数据端点也不打
    }

    @Test
    fun `所有天气请求显式带 unit m 公制`() {
        setup()
        provider().forecast(city = "朝阳")
        for (u in seen.filter { it.path.startsWith("/v7/") }) {
            assertEquals("m", queryOf(u)["unit"])
            assertEquals("TESTKEY", queryOf(u)["key"])
        }
    }

    @Test
    fun `days 大于 3 走 7d 端点`() {
        setup()
        provider().forecast(city = "朝阳", days = 7)
        assertTrue(seen.any { it.path == "/v7/weather/7d" })
    }

    // ------------------------------------------------------------------
    // 坐标与回退链
    // ------------------------------------------------------------------

    @Test
    fun `显式经纬度经度在前保留两位小数`() {
        setup()
        val r = provider().forecast(lat = 39.9042, lng = 116.4074)
        assertEquals(true, r.success)
        val loc = seen.first { it.path == "/v7/weather/now" }
        assertEquals("116.41,39.90", queryOf(loc)["location"])
        assertEquals(0, lookupCount) // 坐标模式跳过 GeoAPI
    }

    @Test
    fun `无入参回退到设置项 weather_location`() {
        setup()
        kv.settingsSet(mapOf(SettingsKeys.weatherLocation to "朝阳"))
        val r = provider().forecast()
        assertEquals(true, r.success)
        assertEquals("北京市 朝阳区", r.city)
        assertEquals(1, lookupCount)
    }

    @Test
    fun `设置项为空回退到设备定位`() {
        setup()
        val r = provider(sensor = SensorStub()).forecast()
        assertEquals(true, r.success)
        val loc = seen.first { it.path == "/v7/weather/now" }
        assertEquals("116.41,39.90", queryOf(loc)["location"])
    }

    @Test
    fun `五级皆空 ERR_LOCATION_UNAVAILABLE 不再静默 null`() {
        setup()
        val r = provider().forecast()
        assertEquals(false, r.success)
        assertEquals(WeatherErr.locationUnavailable, r.error!!.code)
        assertTrue(r.error!!.suggestion != null)
        assertTrue(seen.isEmpty()) // 位置都解不出，不该打任何网络请求
    }

    // ------------------------------------------------------------------
    // 错误模型（HTTP 200 内仍有业务失败）
    // ------------------------------------------------------------------

    @Test
    fun `Key 缺失 ERR_WEATHER_KEY_MISSING 且零请求`() {
        setup()
        kv.settingsSet(mapOf(SettingsKeys.qweatherKey to ""))
        val r = provider().forecast(city = "朝阳")
        assertEquals(WeatherErr.keyMissing, r.error!!.code)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `未配置 Host ERR_WEATHER_HOST_MISSING`() {
        setup()
        val r = QWeatherProvider(kv).forecast(lat = 39.9042, lng = 116.4074)
        assertEquals(false, r.success)
        assertEquals(WeatherErr.hostMissing, r.error!!.code)
        assertTrue(r.error!!.suggestion!!.contains("qweatherapi"))
    }

    @Test
    fun `Body code 401 ERR_WEATHER_UNAUTHORIZED HTTP 仍是 200`() {
        setup()
        forcedBodyCode = "401"
        val r = provider().forecast(city = "朝阳")
        assertEquals(WeatherErr.unauthorized, r.error!!.code)
        assertTrue(r.error!!.suggestion!!.contains("Host"))
    }

    @Test
    fun `Body code 404 ERR_CITY_NOT_FOUND`() {
        setup()
        forcedBodyCode = "404"
        val r = provider().forecast(city = "火星")
        assertEquals(WeatherErr.cityNotFound, r.error!!.code)
    }

    @Test
    fun `HTTP 429 ERR_RATE_LIMITED 无缓存时`() {
        setup()
        forcedStatus = 429
        val r = provider().forecast(city = "朝阳")
        assertEquals(WeatherErr.rateLimited, r.error!!.code)
    }

    @Test
    fun `GeoAPI 查无此城 ERR_CITY_NOT_FOUND`() {
        setup()
        val r = provider().forecast(city = "未知之城")
        assertEquals(false, r.success)
        assertEquals(WeatherErr.cityNotFound, r.error!!.code)
        assertTrue(r.error!!.suggestion!!.contains("经纬度"))
    }

    // ------------------------------------------------------------------
    // 缓存与频控自愈
    // ------------------------------------------------------------------

    @Test
    fun `TTL 内命中缓存不再发起请求且标 isCached`() {
        setup()
        val p = provider()
        assertEquals(false, p.forecast(city = "朝阳").isCached)
        assertEquals(true, p.forecast(city = "朝阳").isCached)
        assertEquals(1, nowCount)
    }

    @Test
    fun `TTL 过期后重新取数`() {
        setup()
        val p = provider()
        p.forecast(city = "朝阳")
        clockNow = clockNow.plusSeconds(31 * 60)
        val again = p.forecast(city = "朝阳")
        assertEquals(false, again.isCached)
        assertEquals(2, nowCount)
    }

    @Test
    fun `429 且有未过期缓存自动回放并标 isCached 不报错`() {
        setup()
        val p = provider()
        p.forecast(city = "朝阳")
        forcedStatus = 429
        clockNow = clockNow.plusSeconds(10 * 60)
        val r = p.forecast(city = "朝阳")
        assertEquals(true, r.success)
        assertEquals(true, r.isCached)
    }

    @Test
    fun `取数失败且有旧缓存降级回放 DEGRADE 路径`() {
        setup()
        val p = provider()
        p.forecast(city = "朝阳")
        clockNow = clockNow.plusSeconds(31 * 60) // 缓存过期但仍在表内
        forcedBodyCode = "401"
        val r = p.forecast(city = "朝阳")
        assertEquals(true, r.success)
        assertEquals(true, r.isCached)
    }

    // ------------------------------------------------------------------
    // 弱依赖
    // ------------------------------------------------------------------

    @Test
    fun `预警端点 500 alerts 恒空 主数据照常返回`() {
        setup()
        warningBroken = true
        val r = provider().forecast(city = "朝阳")
        assertEquals(true, r.success)
        assertEquals(0, r.alerts.size)
        assertTrue(r.now != null)
        assertTrue(r.forecast.isNotEmpty())
    }

    // ------------------------------------------------------------------
    // Host 配置与错误体真因
    // ------------------------------------------------------------------

    @Test
    fun `Host 归一化去协议尾部斜杠路径段统一小写`() {
        assertEquals("acct.re.qweatherapi.com", normalizeQweatherHost("https://ACCT.re.qweatherapi.com/"))
        assertEquals("acct.re.qweatherapi.com", normalizeQweatherHost("  acct.re.qweatherapi.com  "))
        assertEquals("acct.re.qweatherapi.com", normalizeQweatherHost("http://acct.re.qweatherapi.com/v7"))
        assertEquals("", normalizeQweatherHost(""))
    }

    @Test
    fun `KV 里的 Host 带协议斜杠也能正常出网`() {
        setup()
        kv.settingsSet(mapOf(SettingsKeys.qweatherHost to "https://${server.address.hostName}/"))
        val p = QWeatherProvider(kv, port = server.address.port, scheme = "http")
        val r = p.forecast(city = "朝阳")
        assertEquals(true, r.success)
        assertTrue(seen.any { it.path == "/geo/v2/city/lookup" })
        assertTrue(seen.any { it.path == "/v7/weather/now" })
    }

    @Test
    fun `账号专属 Host GeoAPI 与天气走同一 Host`() {
        setup()
        kv.settingsSet(mapOf(SettingsKeys.qweatherHost to server.address.hostName))
        val p = QWeatherProvider(kv, port = server.address.port, scheme = "http")
        val r = p.forecast(city = "朝阳")
        assertEquals(true, r.success)
        assertTrue(seen.any { it.path == "/geo/v2/city/lookup" })
        assertTrue(seen.any { it.path == "/v7/weather/now" })
    }

    @Test
    fun `未配置 Host 时城市解析不打公共 GeoAPI`() {
        setup()
        val r = QWeatherProvider(kv).forecast(city = "朝阳")
        assertEquals(WeatherErr.hostMissing, r.error!!.code)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `403 Invalid Host ERR_WEATHER_HOST_INVALID 错误体透传真因`() {
        setup()
        forcedStatus = 403
        forcedErrorBody = mapOf(
            "error" to mapOf(
                "status" to 403L,
                "type" to "https://dev.qweather.com/docs/resource/error-code/#invalid-host",
                "title" to "Invalid Host",
                "detail" to "An invalid or unauthorized API Host.",
            ),
        )
        val r = provider().forecast(city = "朝阳")
        assertEquals(WeatherErr.hostInvalid, r.error!!.code)
        assertTrue(r.error!!.message.contains("Invalid Host"))
        assertTrue(r.error!!.suggestion!!.contains("qweatherapi"))
    }

    @Test
    fun `403 Security Restriction 安全限制文案区别于鉴权失败`() {
        setup()
        forcedStatus = 403
        forcedErrorBody = mapOf(
            "error" to mapOf(
                "status" to 403L,
                "type" to "https://dev.qweather.com/docs/resource/error-code/#security-restriction",
                "title" to "Security Restriction",
                "detail" to "Request is denied by security restriction settings.",
            ),
        )
        val r = provider().forecast(city = "朝阳")
        assertEquals(WeatherErr.unauthorized, r.error!!.code)
        assertTrue(r.error!!.message.contains("安全限制"))
        assertTrue(!r.error!!.message.contains("鉴权失败"))
        assertTrue(r.error!!.suggestion!!.contains("控制台"))
    }

    @Test
    fun `404 服务不可访问 ERR_WEATHER_HOST_INVALID`() {
        setup()
        forcedStatus = 404
        forcedErrorBody = mapOf(
            "error" to mapOf(
                "status" to 404L,
                "title" to "Not Found",
                "detail" to "服务不可访问",
            ),
        )
        val r = provider().forecast(city = "朝阳")
        assertEquals(WeatherErr.hostInvalid, r.error!!.code)
        assertTrue(r.error!!.message.contains("服务不可访问"))
    }

    @Test
    fun `HTTP 200 加 JSON_API 错误体不返回成功但 now 为空`() {
        setup()
        forcedOkBody = mapOf(
            "error" to mapOf(
                "status" to 403L,
                "title" to "Invalid Host",
                "detail" to "An invalid or unauthorized API Host.",
            ),
        )
        val r = provider().forecast(city = "朝阳")
        assertEquals(false, r.success)
        assertEquals(WeatherErr.hostInvalid, r.error!!.code)
        assertNull(r.now)
    }

    // ------------------------------------------------------------------
    // 城市搜索（UI 搜索条）
    // ------------------------------------------------------------------

    @Test
    fun `多候选类型化行政链折叠`() {
        setup()
        val r = provider().searchCity("朝阳")
        assertEquals(true, r.success)
        assertEquals(1, r.options.size)
        val o = r.options.single()
        assertEquals("北京市 朝阳区", o.name)
        assertEquals(39.92, o.lat, 1e-6)
        assertEquals(116.43, o.lng, 1e-6)
        assertEquals("101010100", o.locationId)
    }

    @Test
    fun `查无此城成功但空列表非错误`() {
        setup()
        val r = provider().searchCity("未知之城")
        assertEquals(true, r.success)
        assertEquals(0, r.options.size)
    }

    @Test
    fun `空查询不打网络`() {
        setup()
        val r = provider().searchCity("  ")
        assertEquals(true, r.success)
        assertEquals(0, r.options.size)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `未配 Key 搜索 ERR_WEATHER_KEY_MISSING 不静默空列表`() {
        setup()
        kv.settingsSet(mapOf(SettingsKeys.qweatherKey to ""))
        val r = provider().searchCity("北京")
        assertEquals(false, r.success)
        assertEquals(WeatherErr.keyMissing, r.error!!.code)
    }

    @Test
    fun `坐标反查城市经度在前两位小数`() {
        setup()
        val r = provider().lookupCityByCoords(lat = 39.921534, lng = 116.434527)
        assertEquals(true, r.success)
        assertEquals(1, r.options.size)
        assertEquals("北京市 朝阳区", r.options.single().name)
        assertEquals("101010100", r.options.single().locationId)
        assertEquals("116.43,39.92", queryOf(seen.single())["location"])
        assertEquals("/geo/v2/city/lookup", seen.single().path)
    }

    @Test
    fun `海域坐标查无成功但空列表`() {
        setup()
        val r = provider().lookupCityByCoords(lat = 0.0, lng = -160.0)
        assertEquals(true, r.success)
        assertEquals(0, r.options.size)
    }

    // ------------------------------------------------------------------
    // 配额护栏（singleflight / 429 冷却）
    // ------------------------------------------------------------------

    @Test
    fun `护栏一 同 key 并发合并并发两查同一坐标只出一次网`() {
        setup()
        val p = provider()
        val t1 = Thread { results[0] = p.forecast(lat = 39.92, lng = 116.43) }
        val t2 = Thread { results[1] = p.forecast(lat = 39.92, lng = 116.43) }
        t1.start(); t2.start(); t1.join(); t2.join()
        assertEquals(true, results[0]!!.success)
        assertEquals(true, results[1]!!.success)
        // 共享在途取数：第二个等待者拿同一份结果，非缓存回放。
        assertEquals(false, results[1]!!.isCached)
        assertEquals(1, nowCount)
        assertEquals(1, dailyCount)
    }

    @Test
    fun `护栏三 429 冷却期内零出网有缓存回放无缓存带冷却指引期满恢复`() {
        setup()
        val p = provider()
        val r1 = p.forecast(lat = 39.92, lng = 116.43)
        assertEquals(true, r1.success)
        forcedStatus = 429
        // 无缓存城市：429 → 开启冷却窗，带码失败。
        val r2 = p.forecast(lat = 31.23, lng = 121.47)
        assertEquals(false, r2.success)
        assertEquals(WeatherErr.rateLimited, r2.error!!.code)
        val seenAtCooldown = seen.size
        // 已缓存城市：冷却期内回放缓存（标 isCached），零出网。
        val r3 = p.forecast(lat = 39.92, lng = 116.43)
        assertEquals(true, r3.success)
        assertEquals(true, r3.isCached)
        assertEquals(seenAtCooldown, seen.size)
        // 无缓存城市：冷却期内仍失败，指引带冷却语义，依旧零出网。
        val r4 = p.forecast(lat = 31.23, lng = 121.47)
        assertEquals(false, r4.success)
        assertTrue(r4.error!!.suggestion!!.contains("冷却"))
        assertEquals(seenAtCooldown, seen.size)
        // 冷却期满（推进注入时钟）→ 恢复出网（仍 429，再次进入冷却）。
        clockNow = clockNow.plusSeconds(61)
        val r5 = p.forecast(lat = 31.23, lng = 121.47)
        assertEquals(false, r5.success)
        assertTrue(seen.size > seenAtCooldown)
    }

    // ------------------------------------------------------------------
    // 域深化四件
    // ------------------------------------------------------------------

    @Test
    fun `air 投影与独立缓存键位`() {
        setup()
        val p = provider()
        val r = p.air(lat = 39.92, lng = 116.43)
        assertEquals(true, r.success)
        assertEquals("55", r.now!!["aqi"])
        assertEquals("良", r.now!!["category"])
        assertEquals("/v7/air/now", seen.single().path)
        // 键位隔离：随后同坐标 forecast 不吃 air 缓存，仍发真实请求。
        val f = p.forecast(lat = 39.92, lng = 116.43)
        assertEquals(true, f.success)
        assertEquals(1, nowCount)
    }

    @Test
    fun `indices 3d 端点 type 透传列表投影`() {
        setup()
        val r = provider().indices(lat = 39.92, lng = 116.43, days = 3, type = "1,3")
        assertEquals(true, r.success)
        assertEquals(1, r.forecast.size)
        assertEquals("穿衣指数", r.forecast.single()["name"])
        assertNull(r.now)
        val uri = seen.single()
        assertEquals("/v7/indices/3d", uri.path)
        assertEquals("1,3", queryOf(uri)["type"])
        assertEquals("m", queryOf(uri)["unit"])
    }

    @Test
    fun `astronomy 缺省注入设备今日 date`() {
        setup()
        val r = provider().astronomy(lat = 39.92, lng = 116.43)
        assertEquals(true, r.success)
        assertEquals("06:15", r.now!!["sunrise"])
        assertEquals("/v7/astronomy/solar", seen.single().path)
        assertTrue(Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(queryOf(seen.single())["date"] ?: ""))
    }

    @Test
    fun `minutely summary 进 now 序列进 forecast`() {
        setup()
        val r = provider().minutely(lat = 39.92, lng = 116.43)
        assertEquals(true, r.success)
        assertEquals("未来两小时不会下雨", r.now!!["summary"])
        assertEquals(1, r.forecast.size)
        assertEquals("0.0", r.forecast.single()["precip"])
        assertEquals("/v7/minutely/5m", seen.single().path)
    }

    @Test
    fun `共享护栏 429 冷却对四件同样生效`() {
        setup()
        val p = provider()
        val ok = p.air(lat = 39.92, lng = 116.43)
        assertEquals(true, ok.success)
        forcedStatus = 429
        val other = p.minutely(lat = 31.23, lng = 121.47)
        assertEquals(false, other.success)
        val seenAt = seen.size
        val cached = p.air(lat = 39.92, lng = 116.43)
        assertEquals(true, cached.success)
        assertEquals(true, cached.isCached)
        assertEquals(seenAt, seen.size)
    }

    // ------------------------------------------------------------------
    // 基建
    // ------------------------------------------------------------------

    private val results = arrayOfNulls<WeatherResult>(2)

    private fun setup() {
        startStub()
        resetStub()
        kv.settingsSet(mapOf(SettingsKeys.qweatherKey to "TESTKEY"))
    }
}

/** 定位桩：固定 WGS-84 读数（与 geo 同范式）。 */
private class SensorStub : LocationSensorProvider {
    override fun current(): LocationReading? = LocationReading(
        lat = 39.9042, lng = 116.4074, accuracy = 5.0,
        coordSystem = "WGS84", timestamp = 0,
    )

    override fun compass(): CompassReading? = null
}

private fun queryOf(uri: URI): Map<String, String> =
    uri.rawQuery.split("&").filter { it.contains("=") }.associate {
        val i = it.indexOf('=')
        java.net.URLDecoder.decode(it.substring(0, i), Charsets.UTF_8) to
            java.net.URLDecoder.decode(it.substring(i + 1), Charsets.UTF_8)
    }

private fun codeBody(code: String): Map<String, Any?> =
    mapOf("code" to code, "message" to "forced")

private val LOOKUP_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "location" to listOf(
        mapOf(
            "id" to "101010100",
            "name" to "朝阳区",
            "adm1" to "北京市",
            "adm2" to "北京市",
            "lat" to "39.92000",
            "lon" to "116.43000",
        ),
    ),
)

private val EMPTY_LOOKUP_BODY: Map<String, Any?> = mapOf("code" to "200", "location" to emptyList<Any?>())

private val NOW_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "updateTime" to "2026-10-20T12:00+08:00",
    "now" to mapOf(
        "temp" to "18", "text" to "多云", "windDir" to "东北风",
        "windScale" to "2", "humidity" to "45", "precip" to "0.0",
    ),
)

private val DAILY_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "updateTime" to "2026-10-20T12:00+08:00",
    "daily" to listOf(
        mapOf(
            "fxDate" to "2026-10-20", "tempMin" to "10", "tempMax" to "20",
            "textDay" to "晴", "textNight" to "多云", "precip" to "0.0",
        ),
    ),
)

private val WARNING_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "warning" to listOf(
        mapOf(
            "id" to "11000041600000_20261020",
            "title" to "北京市发布雷电蓝色预警",
            "type" to "雷电", "level" to "蓝色",
            "text" to "预计未来6小时内有分散性雷阵雨",
        ),
    ),
)

private val AIR_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "updateTime" to "2026-10-20T12:00+08:00",
    "airNow" to mapOf(
        "aqi" to "55", "category" to "良", "primary" to "PM10",
        "pm10" to "60", "pm2p5" to "35",
    ),
)

private val INDICES_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "updateTime" to "2026-10-20T12:00+08:00",
    "daily" to listOf(
        mapOf(
            "date" to "2026-10-20", "type" to "3", "name" to "穿衣指数",
            "level" to "5", "category" to "较冷", "text" to "建议着厚外套",
        ),
    ),
)

private val SOLAR_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "updateTime" to "2026-10-20T12:00+08:00",
    "solar" to mapOf("sunrise" to "06:15", "sunset" to "17:35"),
)

private val MINUTELY_BODY: Map<String, Any?> = mapOf(
    "code" to "200",
    "updateTime" to "2026-10-20T12:00+08:00",
    "summary" to "未来两小时不会下雨",
    "minutely" to listOf(mapOf("fxTime" to "2026-10-20T12:05+08:00", "precip" to "0.0")),
)

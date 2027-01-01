// 和风天气（QWeather）真实源（移植自 lib/service/weather.dart）：
// `WeatherProvider` 端口的实现。逐条落实 docs/product/weather.md 硬性约束：
// ① 两阶段查询（city → GeoAPI 换 LocationID）；② 五级回退链（lat/lng > city >
// 设置项 weather_location > 设备定位 > ERR_LOCATION_UNAVAILABLE）；③ 和风 HTTP 200
// 内仍可能业务失败，必须拦 Body `code`；④ 响应强制 gzip；⑤ 坐标拼接**经度在前**
// （lng,lat，两位小数）；⑥ 所有请求显式 `unit=m`；⑦ now/forecast 聚合、alerts
// 弱依赖（失败仅降级为空数组）；⑧ TTL 缓存 + 429 频控缓存回退。
//
// 错误一律翻译为带机器码的失败信封，**永不返回 null**。
//
// **JVM 同步化**（模块 #6 裁决）：Dart Future 链 → 同步阻塞调用。配额护栏①
// singleflight 改为「在途 future 共享」（并发线程共享同一 CompletableFuture）；
// 护栏② 串行队列改为全局队列锁 + pacing（真实时间，与注入 clock 分离，同 Dart）。
package com.goodhub.goodtools.core.mcp

import com.goodhub.goodtools.core.http.SimpleHttp
import com.goodhub.goodtools.core.http.SimpleResp
import com.goodhub.goodtools.core.http.buildUri
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException

/** GeoAPI 公共域名。**已失效（2026-10-23 实测）**：公共域名全线不可用，
 *  GeoAPI 与天气端点都必须走账号专属 Host（形如 `xxxx.re.qweatherapi.com`，
 *  它同时承载两者，GeoAPI 路径前缀 `/geo`）。 */
const val QWEATHER_GEO_HOST = "geoapi.qweather.com"

/** Host 归一化：去协议/尾部斜杠/路径段，统一小写（对齐 Dart normalizeQweatherHost）。 */
fun normalizeQweatherHost(raw: String): String {
    var h = raw.trim()
    if (h.isEmpty()) return ""
    val lower = h.lowercase()
    h = when {
        lower.startsWith("https://") -> h.substring("https://".length)
        lower.startsWith("http://") -> h.substring("http://".length)
        else -> h
    }
    val slash = h.indexOf('/')
    if (slash >= 0) h = h.substring(0, slash)
    return h.trim().lowercase()
}

/** 天气数据缓存 TTL（毫秒；开发版配额极低，命中即返回不发起新请求）。 */
const val QWEATHER_CACHE_TTL_MS: Long = 30 * 60 * 1000L

/** 单次请求超时（毫秒）。 */
const val QWEATHER_REQUEST_TIMEOUT_MS: Long = 8_000L

/** 配额护栏②：出网取数的最小起跑间隔（毫秒；300ms ≈ 3 QPS 上限留足余量）。
 *  pacing 走**真实时间**（与 TTL/冷却的逻辑时钟注入分离，互不干扰）。 */
const val QWEATHER_FETCH_PACING_MS: Long = 300L

/** 配额护栏③：命中 429 后的冷却窗（毫秒），冷却期内不再出网。 */
const val QWEATHER_RATE_LIMIT_COOLDOWN_MS: Long = 60_000L

/** 内部失败信号（携带机器码，向上翻译为 [WeatherError]，不向 Agent 抛堆栈）。
 *  [detail] 用独立字段保住非空 message 语义（Throwable.detail 平台类型为 String?）。 */
class WeatherFail(
    val code: String,
    val detail: String,
    val suggestion: String? = null,
) : Exception(detail)

/** 和风真实源：聚合 GeoAPI 解析、Host 路由、Body 业务码拦截、TTL 缓存与频控回退。
 *
 * 单测注入 host/port/scheme 即可走通真实请求链路（生产恒 HTTPS + KV 配置）。 */
class QWeatherProvider(
    private val kv: SettingsKv,
    private val sensor: LocationSensorProvider = NullLocationSensorProvider(),
    /** 注入口：覆盖账号专属 Host（单测注入本地 HttpServer 用；生产恒走 KV 配置）。 */
    private val apiHostOverride: String? = null,
    private val port: Int? = null,
    private val scheme: String = "https",
    private val ttlMs: Long = QWEATHER_CACHE_TTL_MS,
    /** 配额护栏②注入口：出网取数最小起跑间隔（0 关闭）。 */
    private val pacingMs: Long = QWEATHER_FETCH_PACING_MS,
    /** 配额护栏③注入口：429 冷却窗时长（毫秒）。 */
    private val rateLimitCooldownMs: Long = QWEATHER_RATE_LIMIT_COOLDOWN_MS,
    private val clock: () -> Instant = { Instant.now() },
) : WeatherProvider {

    /** `location#days` / `prefix:location` → 缓存条目（now 与 forecast 共享同一生命周期）。 */
    private data class CacheEntry(val result: WeatherResult, val at: Instant)

    /** 位置解析结果：[location] 为和风查询串（LocationID 或 `lng,lat`）。 */
    private data class Loc(val location: String, val city: String?, val locationId: String?)

    private val cache = HashMap<String, CacheEntry>()

    /** 城市名 → LocationID 映射缓存（免 GeoAPI 往返，降频控压力）。 */
    private val cityCache = HashMap<String, Loc>()

    // ---- 配额护栏（防 UI 逐城聚合 + Agent 并发调用叠加时打爆配额） ----

    /** 护栏②：串行取数队列锁——不同 key 的并发取数排队出网，杜绝并发风暴。 */
    private val fetchQueueLock = Any()

    /** 护栏② pacing 基准：上次取数起跑时刻（真实时间）。 */
    private var lastFetchStartMs = 0L

    /** 护栏③：429 冷却截止时刻（注入 clock 驱动；null = 无冷却）。 */
    @Volatile
    private var cooldownUntil: Instant? = null

    /** 护栏①：同 cacheKey 的在途取数共享（并发线程拿同一份结果，isCached=false）。 */
    private val inflight = ConcurrentHashMap<String, CompletableFuture<WeatherResult>>()

    // ------------------------------------------------------------------
    // 对外 API
    // ------------------------------------------------------------------

    override fun forecast(city: String?, lat: Double?, lng: Double?, days: Int): WeatherResult =
        try {
            ensureKey()
            val loc = resolve(city, lat, lng)
            guardedFetch("${loc.location}#$days") { fetchAll(loc, days) }
        } catch (e: WeatherFail) {
            WeatherResult.failure(WeatherError(e.code, e.detail, e.suggestion))
        }

    override fun air(city: String?, lat: Double?, lng: Double?): WeatherResult =
        projection(
            city = city, lat = lat, lng = lng,
            cachePrefix = "air", path = "/v7/air/now", objectKey = "airNow",
        )

    override fun indices(
        city: String?,
        lat: Double?,
        lng: Double?,
        days: Int,
        type: String?,
    ): WeatherResult {
        val path = if (days <= 1) "/v7/indices/1d" else "/v7/indices/3d"
        val typeTrim = type?.trim()
        return projection(
            city = city, lat = lat, lng = lng,
            cachePrefix = "idx#${if (days <= 1) 1 else 3}" +
                (if (typeTrim.isNullOrEmpty()) "" else "#$typeTrim"),
            path = path,
            listKey = "daily",
            extraQuery = if (typeTrim.isNullOrEmpty()) null else mapOf("type" to typeTrim),
        )
    }

    override fun astronomy(
        city: String?,
        lat: Double?,
        lng: Double?,
        date: String?,
    ): WeatherResult {
        val d = if (date.isNullOrBlank()) deviceToday() else date.trim()
        return projection(
            city = city, lat = lat, lng = lng,
            cachePrefix = "solar#$d",
            path = "/v7/astronomy/solar",
            objectKey = "solar",
            extraQuery = mapOf("date" to d),
        )
    }

    override fun minutely(city: String?, lat: Double?, lng: Double?): WeatherResult =
        projection(
            city = city, lat = lat, lng = lng,
            cachePrefix = "min",
            path = "/v7/minutely/5m",
            summaryOf = { it["summary"]?.toString() },
            listKey = "minutely",
        )

    override fun searchCity(query: String): CitySearchResult {
        val q = query.trim()
        if (q.isEmpty()) return CitySearchResult.success(emptyList())
        return try {
            ensureKey()
            val ep = geoEndpoint()
            val body = get(ep.host, ep.path, mapOf("location" to q))
            CitySearchResult.success(parseCityOptions(body, fallbackName = q))
        } catch (e: WeatherFail) {
            if (e.code == WeatherErr.cityNotFound) {
                CitySearchResult.success(emptyList())
            } else {
                CitySearchResult.failure(WeatherError(e.code, e.detail, e.suggestion))
            }
        }
    }

    override fun lookupCityByCoords(lat: Double, lng: Double): CitySearchResult =
        try {
            ensureKey()
            val ep = geoEndpoint()
            val body = get(ep.host, ep.path, mapOf("location" to lngLat(lng, lat)))
            CitySearchResult.success(parseCityOptions(body, fallbackName = "所选位置"))
        } catch (e: WeatherFail) {
            if (e.code == WeatherErr.cityNotFound) {
                CitySearchResult.success(emptyList())
            } else {
                CitySearchResult.failure(WeatherError(e.code, e.detail, e.suggestion))
            }
        }

    // ------------------------------------------------------------------
    // 共享护栏通道
    // ------------------------------------------------------------------

    /** 共享取数通道（forecast 与域深化四件共用）：TTL 命中回放 → 429 冷却拦截 →
     *  同 key singleflight 合并 → 串行队列 + pacing 出网。失败折叠在队列任务内
     *  （并发等待者拿到同一份，不再各自重试放大风暴）。 */
    private fun guardedFetch(cacheKey: String, doFetch: () -> WeatherResult): WeatherResult {
        synchronized(cache) {
            cache[cacheKey]?.let { cached ->
                if (isFresh(cached)) return markCached(cached.result)
            }
        }
        // 护栏③：429 冷却期内不出网——有任何缓存（含过期）即回放并标 isCached，
        // 否则带冷却指引失败（fail-closed，不硬闯频控白烧配额）。
        cooldownUntil?.let { cooldown ->
            if (clock().isBefore(cooldown)) {
                synchronized(cache) {
                    cache[cacheKey]?.let { cached ->
                        // DEGRADE: [2026-11-10] [weather_cooldown] 429 冷却期内回放缓存
                        return markCached(cached.result)
                    }
                }
                throw WeatherFail(
                    WeatherErr.rateLimited,
                    "和风频控冷却中（约 ${Duration.between(clock(), cooldown).seconds}s 后恢复出网）",
                    "降低调用频率；冷却结束后重试，期间已有缓存会自动回放",
                )
            }
        }
        // 护栏①：同 key 并发合并——在途取数直接共享，不重复出网。
        val future = synchronized(inflight) {
            inflight[cacheKey]?.let { existing -> return joinShared(existing) }
            val f = CompletableFuture<WeatherResult>()
            inflight[cacheKey] = f
            f
        }
        try {
            val r = runInQueue(cacheKey, doFetch)
            future.complete(r)
            return r
        } catch (e: Throwable) {
            future.completeExceptionally(e)
            throw e
        } finally {
            inflight.remove(cacheKey)
        }
    }

    /** 等待共享在途结果；异常解包还原 [WeatherFail]（保持机器码语义）。 */
    private fun joinShared(f: CompletableFuture<WeatherResult>): WeatherResult =
        try {
            f.get()
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        }

    /** 护栏②：串行队列中的单次取数——pacing 补足间隔 → 出网 → 写缓存；
     *  失败折叠为失败信封（429 额外开启冷却窗；有缓存一律回放标 isCached）。 */
    private fun runInQueue(cacheKey: String, doFetch: () -> WeatherResult): WeatherResult {
        synchronized(fetchQueueLock) {
            if (pacingMs > 0) {
                val since = System.currentTimeMillis() - lastFetchStartMs
                if (since < pacingMs) Thread.sleep(pacingMs - since)
            }
            lastFetchStartMs = System.currentTimeMillis()
            val result = try {
                retryOnce(doFetch)
            } catch (e: WeatherFail) {
                if (e.code == WeatherErr.rateLimited) {
                    // 护栏③：命中频控 → 开启冷却窗（防连环 429 白烧配额）。
                    cooldownUntil = clock().plusMillis(rateLimitCooldownMs)
                }
                // 频控自愈 / 取数失败：有缓存一律回放（标 isCached），不静默编造数据。
                synchronized(cache) {
                    cache[cacheKey]?.let { cached ->
                        // DEGRADE: [2026-11-10] [weather_${e.code}] 回放缓存（陈旧数据，不混充实时）
                        return markCached(cached.result)
                    }
                }
                return WeatherResult.failure(WeatherError(e.code, e.detail, e.suggestion))
            }
            synchronized(cache) {
                cache[cacheKey] = CacheEntry(result, clock())
            }
            return result
        }
    }

    /** 主数据失败先重试一次（weather.md：任一路失败先重试，仍失败转缓存/错误）。 */
    private inline fun retryOnce(run: () -> WeatherResult): WeatherResult =
        try {
            run()
        } catch (e: WeatherFail) {
            run()
        }

    // ------------------------------------------------------------------
    // 域深化四件公共骨架：Key 前置 → 回退链解析 → 共享护栏通道 → 单端点投影
    // ------------------------------------------------------------------

    private fun projection(
        city: String?,
        lat: Double?,
        lng: Double?,
        cachePrefix: String,
        path: String,
        objectKey: String? = null,
        listKey: String? = null,
        summaryOf: ((Map<String, Any?>) -> String?)? = null,
        extraQuery: Map<String, String>? = null,
    ): WeatherResult =
        try {
            ensureKey()
            val loc = resolve(city, lat, lng)
            guardedFetch("$cachePrefix:${loc.location}") {
                val host = apiHost()
                retryOnce {
                    fetchOne(
                        host, path,
                        weatherQuery(loc) + (extraQuery ?: emptyMap()),
                        loc, objectKey = objectKey, listKey = listKey, summaryOf = summaryOf,
                    )
                }
            }
        } catch (e: WeatherFail) {
            WeatherResult.failure(WeatherError(e.code, e.detail, e.suggestion))
        }

    /** 单端点取数投影：[objectKey] 单对象段 → `now`；[listKey] 列表段 → `forecast`；
     *  [summaryOf]（分钟级降水总结）→ `now.summary`。空段不出键（不吐 null）。 */
    private fun fetchOne(
        host: String,
        path: String,
        query: Map<String, String>,
        loc: Loc,
        objectKey: String?,
        listKey: String?,
        summaryOf: ((Map<String, Any?>) -> String?)?,
    ): WeatherResult {
        val body = get(host, path, query)
        val now = (objectKey?.let { body[it] } as? Map<*, *>)
            ?.entries?.associate { it.key.toString() to it.value }
        val list = (listKey?.let { body[it] } as? List<*>)
            ?.filterIsInstance<Map<*, *>>()
            ?.map { m -> m.entries.associate { it.key.toString() to it.value } }
            ?: emptyList()
        val summary = if (now == null && summaryOf != null) summaryOf(body) else null
        return WeatherResult.success(
            city = loc.city,
            locationId = loc.locationId,
            updateTime = body["updateTime"]?.toString(),
            now = now ?: summary?.let { mapOf<String, Any?>("summary" to it) },
            forecast = list,
        )
    }

    /** Key 校验（每次 forecast 前置一次）：缺失即带机器码失败，不静默兜底。 */
    private fun ensureKey() {
        val key = kv.settingsGet(SettingsKeys.qweatherKey)
        if (key.isNullOrBlank()) {
            throw WeatherFail(
                WeatherErr.keyMissing, "和风天气 API Key 未配置",
                "请在 App 设置页填入 QWeather API Key",
            )
        }
    }

    // ------------------------------------------------------------------
    // 位置解析：五级回退链（weather.md「缺省回退链」）
    // ------------------------------------------------------------------

    private fun resolve(city: String?, lat: Double?, lng: Double?): Loc {
        // 1) 显式经纬度（优先级最高，精确到点）
        if (lat != null && lng != null) return Loc(lngLat(lng, lat), null, null)
        // 2) 显式城市名
        if (!city.isNullOrBlank()) return lookupCity(city.trim())
        // 3) 设置项 weather_location（避免「设了城市却无定位权限」死锁）
        val preset = kv.settingsGet(SettingsKeys.weatherLocation)
        if (!preset.isNullOrBlank()) return lookupCity(preset.trim())
        // 4) 设备定位
        val reading = sensor.current()
        if (reading != null) return Loc(lngLat(reading.lng, reading.lat), null, null)
        // 5) 全部缺失
        throw WeatherFail(
            WeatherErr.locationUnavailable,
            "无法确定位置：未传入经纬度/城市，设置未预设城市，且设备无可用定位",
            "在 App 设置页预设城市，或授予定位权限",
        )
    }

    /** 和风坐标串规范：**经度在前、纬度在后**，保留两位小数。 */
    private fun lngLat(lng: Double, lat: Double): String =
        String.format(java.util.Locale.ROOT, "%.2f,%.2f", lng, lat)

    /** GeoAPI 端点解析：**只用账号专属 Host**（公共 GeoAPI 域名已全量失效，
     *  再兜底只会拿到 404 空体被翻译成误导性的「查无此城」——直接给真实原因）。 */
    private fun geoEndpoint(): HostedPath {
        val h = normalizeQweatherHost(kv.settingsGet(SettingsKeys.qweatherHost) ?: "")
        if (h.isNotEmpty()) return HostedPath(h, "/geo/v2/city/lookup")
        apiHostOverride?.let { return HostedPath(it, "/geo/v2/city/lookup") }
        throw WeatherFail(
            WeatherErr.hostMissing,
            "未配置和风天气 API Host（城市解析亦需要）",
            "和风公共域名（devapi/api/geoapi）自 2024 年起已停用。请在 App 设置页填入" +
                "账号专属 API Host（控制台「项目管理」复制，形如 xxxx.re.qweatherapi.com）；" +
                "该 Host 同时服务天气与 GeoAPI 城市解析。",
        )
    }

    private data class HostedPath(val host: String, val path: String)

    /** 两阶段查询首段：城市中文名 → LocationID（命中映射缓存则免往返）。 */
    private fun lookupCity(city: String): Loc {
        cityCache[city]?.let { return it }
        val ep = geoEndpoint()
        val body = get(ep.host, ep.path, mapOf("location" to city))
        val options = parseCityOptions(body, fallbackName = city)
        if (options.isEmpty()) {
            throw WeatherFail(
                WeatherErr.cityNotFound, "查无此城：$city",
                "检查城市名/行政区写法，或改用经纬度查询",
            )
        }
        val first = options.first()
        val lid = first.locationId
        if (lid.isNullOrEmpty()) {
            throw WeatherFail(
                WeatherErr.cityNotFound, "城市解析未返回 LocationID：$city",
                "改用经纬度查询",
            )
        }
        val loc = Loc(lid, first.name, lid)
        cityCache[city] = loc
        return loc
    }

    /** GeoAPI `location` 列表 → 类型化候选（行政链折叠与 [lookupCity] 同口径）。 */
    private fun parseCityOptions(
        body: Map<String, Any?>,
        fallbackName: String,
    ): List<QCityOption> {
        val raw = body["location"] as? List<*> ?: return emptyList()
        return raw.filterIsInstance<Map<*, *>>().map { m ->
            val e: Map<String, Any?> = m.entries.associate { it.key.toString() to it.value }
            val adm1 = e["adm1"]?.toString() ?: ""
            val adm2 = e["adm2"]?.toString() ?: ""
            val name = e["name"]?.toString() ?: fallbackName
            // 相邻重复段折叠：和风在直辖市常把 adm1/adm2 都填「北京市」（文档出参
            // 示例为「北京市 朝阳区」，消重名歧义）。
            val acc = mutableListOf<String>()
            for (seg in listOf(adm1, adm2, name)) {
                if (seg.isEmpty()) continue
                if (acc.isEmpty() || acc.last() != seg) acc.add(seg)
            }
            QCityOption(
                name = acc.joinToString(" "),
                lat = e["lat"]?.toString()?.toDoubleOrNull() ?: 0.0,
                lng = e["lon"]?.toString()?.toDoubleOrNull() ?: 0.0,
                locationId = e["id"]?.toString(),
            )
        }
    }

    // ------------------------------------------------------------------
    // 取数：聚合 + 预警弱依赖
    // ------------------------------------------------------------------

    private fun fetchAll(loc: Loc, days: Int): WeatherResult {
        val dailyPath = if (days <= 3) "/v7/weather/3d" else "/v7/weather/7d"
        val host = apiHost()
        val nowBody = get(host, "/v7/weather/now", weatherQuery(loc))
        val dailyBody = get(host, dailyPath, weatherQuery(loc))

        val now = (nowBody["now"] as? Map<*, *>)
            ?.entries?.associate { it.key.toString() to it.value }
        val daily = (dailyBody["daily"] as? List<*>)
            ?.filterIsInstance<Map<*, *>>()
            ?.map { m -> m.entries.associate { it.key.toString() to it.value } }
            ?: emptyList()

        // 预警为**弱依赖**：失败仅 [DEGRADE] 置空，不阻断主数据。
        val alerts = fetchAlerts(loc)

        return WeatherResult.success(
            city = loc.city,
            locationId = loc.locationId,
            updateTime = (nowBody["updateTime"] ?: dailyBody["updateTime"])?.toString(),
            now = now,
            forecast = daily,
            alerts = alerts,
        )
    }

    /** 所有天气请求显式带 `unit=m`（公制），避免环境差异返回华氏度。 */
    private fun weatherQuery(loc: Loc): Map<String, String> =
        mapOf("location" to loc.location, "unit" to "m")

    private fun fetchAlerts(loc: Loc): List<Map<String, Any?>> =
        try {
            val body = get(apiHost(), "/v7/warning/now", weatherQuery(loc))
            (body["warning"] as? List<*>)
                ?.filterIsInstance<Map<*, *>>()
                ?.map { m -> m.entries.associate { it.key.toString() to it.value } }
                ?: emptyList()
        } catch (e: Exception) {
            // DEGRADE: [2026-11-10] [weather_alerts_unavailable] 预警弱依赖失败——仅降级为空数组，
            // 不阻断 now/forecast 主数据（weather.md「并发聚合与部分降级」）。
            emptyList()
        }

    // ------------------------------------------------------------------
    // 传输层：Key/Host 懒读 + gzip + 状态码与业务码双层拦截
    // ------------------------------------------------------------------

    private fun apiHost(): String {
        apiHostOverride?.let { return it }
        val h = normalizeQweatherHost(kv.settingsGet(SettingsKeys.qweatherHost) ?: "")
        // 2024 起公共 devapi/api 域名停用返回 403——不再 fallback 到已死域名，
        // 改为明确引导用户配置账号专属 Host。
        if (h.isEmpty()) {
            throw WeatherFail(
                WeatherErr.hostMissing,
                "未配置和风天气 API Host",
                "自 2024 年起和风天气已停用公共 devapi/api 域名（返回 403）。请在 App 设置页" +
                    "填入账号专属 API Host（控制台「项目管理」复制，形如 xxxx.re.qweatherapi.com）；" +
                    "该 Host 同时用于天气与 GeoAPI 城市解析。",
            )
        }
        return h
    }

    /** 单条 GET：Key 注入 + 超时 + 状态码拦截 + JSON 解析 + Body 业务码拦截。
     *
     *  **错误体必须读出来**：和风把真实原因放在响应体里——403 时给 JSON:API 形态
     *  `{"error":{"title":"Invalid Host",...}}`，未开通的场景给中文「服务不可访问」。
     *  丢掉响应体只会给笼统「鉴权失败」，拿不到可自愈真因。 */
    private fun get(host: String, path: String, query: Map<String, String>): Map<String, Any?> {
        val key = kv.settingsGet(SettingsKeys.qweatherKey)
        if (key.isNullOrBlank()) {
            throw WeatherFail(
                WeatherErr.keyMissing, "和风天气 API Key 未配置",
                "请在 App 设置页填入 QWeather API Key",
            )
        }
        val url = buildUri(scheme, host, port, path, query + mapOf("key" to key))
        val resp: SimpleResp = try {
            SimpleHttp.get(url, QWEATHER_REQUEST_TIMEOUT_MS)
        } catch (e: com.goodhub.goodtools.core.http.HttpTimeoutException) {
            throw WeatherFail(WeatherErr.network, "和风请求超时", "检查网络连接后重试")
        } catch (e: Exception) {
            throw WeatherFail(
                WeatherErr.network, "网络不可达：${e.message ?: e::class.java.simpleName}",
                "检查网络连接后重试",
            )
        }

        val decoded = decodeObject(resp.text)
        if (resp.status == 429) {
            throw WeatherFail(
                WeatherErr.rateLimited, "和风频控：请求过于频繁",
                "降低调用频率；已有缓存时会自动回放",
            )
        }
        if (resp.status != 200) {
            throw failFromHttp(resp.status, decoded)
        }
        if (decoded == null) {
            throw WeatherFail(
                WeatherErr.network, "和风响应不是合法 JSON 对象（疑似未解压的 gzip 流）",
                "检查网络代理是否篡改响应",
            )
        }
        return checkBody(decoded)
    }

    /** 响应体解码：JSON 对象 → Map；非 JSON / 非对象 → null（由调用方归类）。 */
    private fun decodeObject(text: String): Map<String, Any?>? {
        if (text.isBlank()) return null
        val decoded = try {
            parseToPlain(text)
        } catch (e: Exception) {
            return null
        }
        if (decoded is Map<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return decoded as? Map<String, Any?> ?: decoded.entries.associate {
                it.key.toString() to it.value
            }
        }
        return null
    }

    /** 非 200 响应 → 内部失败信号（**读错误体求真因**，不丢信息）。 */
    private fun failFromHttp(status: Int, body: Map<String, Any?>?): WeatherFail {
        val detail = body?.let { errorDetailOf(it) } ?: ""
        val suffix = if (detail.isEmpty()) "" else "：$detail"
        return when (status) {
            401 -> WeatherFail(
                WeatherErr.unauthorized, "和风鉴权失败（HTTP 401）$suffix",
                "核对 API Key 是否有效、且已绑定该 Host 所属账号",
            )
            403, 402 -> when {
                isSecurityRestriction(detail) -> WeatherFail(
                    WeatherErr.unauthorized,
                    "和风安全限制拦截（HTTP $status）$suffix",
                    "Key 与 Host 本身有效；请求被账号控制台的安全设置拦下" +
                        "（IP 白名单/访问限制）。请到和风控制台检查安全设置，" +
                        "或改用经纬度/预设城市绕开被拦的接口",
                )
                isHostProblem(detail) -> hostInvalid(detail)
                else -> WeatherFail(
                    WeatherErr.unauthorized,
                    "和风鉴权失败（HTTP $status）$suffix",
                    "核对 Key 绑定与额度、接口权限；若提示 Invalid Host，须改用账号专属 Host",
                )
            }
            404 ->
                if (isHostProblem(detail)) {
                    hostInvalid(detail)
                } else {
                    WeatherFail(
                        WeatherErr.cityNotFound,
                        "该地点无天气数据（HTTP 404）$suffix",
                        "检查城市名写法，或改用经纬度查询",
                    )
                }
            else -> WeatherFail(
                WeatherErr.network, "和风返回 HTTP $status$suffix", "稍后重试，或检查网络连接",
            )
        }
    }

    /** Host / 服务不通类真因：和风文案含 `Invalid Host`、「服务不可访问」等特征。 */
    private fun isHostProblem(detail: String): Boolean {
        val d = detail.lowercase()
        return d.contains("invalid host") ||
            d.contains("服务不可访问") ||
            d.contains("not accessible") ||
            d.contains("service not found") ||
            d.contains("host not")
    }

    /** 安全限制类真因：控制台安全设置（IP 白名单/访问限制）拦截，Key 本身有效。 */
    private fun isSecurityRestriction(detail: String): Boolean {
        val d = detail.lowercase()
        return d.contains("security restriction") || d.contains("安全限制")
    }

    /** Host 无效 / 服务未开通：独立错误码，便于 Agent 走「去设置改 Host」自愈。 */
    private fun hostInvalid(detail: String): WeatherFail = WeatherFail(
        WeatherErr.hostInvalid,
        "和风 API Host 无效或未开通该服务${if (detail.isEmpty()) "" else "：$detail"}",
        "在 App 设置页核对账号专属 API Host（控制台「项目管理」复制，形如 " +
            "xxxx.re.qweatherapi.com）；Key 须与该 Host 属同一账号绑定，" +
            "且该账号已开通对应 API 权限。",
    )

    /** 错误体里的可读原因：JSON:API 形态 `error.title/detail`，或旧版 `message`。 */
    private fun errorDetailOf(body: Map<String, Any?>): String {
        val err = body["error"]
        if (err is Map<*, *>) {
            val title = err["title"]?.toString() ?: ""
            val detail = err["detail"]?.toString() ?: ""
            val joined = listOf(title, detail)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (joined.isNotEmpty()) return joined
        }
        val msg = body["message"]?.toString() ?: ""
        if (msg.isNotBlank()) return msg
        val code = body["code"]?.toString() ?: ""
        return if (code.isEmpty()) "" else "code=$code"
    }

    /** **HTTP 200 内的业务码拦截**：和风鉴权失败/欠费/无数据时状态码常仍为 200，
     *  真实状态藏在 Body `code`——只信 HTTP 码会拿着 `code:"401"` 去取 now → 空指针。 */
    private fun checkBody(body: Map<String, Any?>): Map<String, Any?> {
        // JSON:API 错误体（HTTP 200 也可能带 `error` 段）：真因在 body 里，按同一张
        // 翻译表归并（HTTP 状态取 `error.status`）。
        val err = body["error"]
        if (err is Map<*, *>) {
            val status = err["status"]?.toString()?.toIntOrNull() ?: 400
            throw failFromHttp(status, body)
        }
        val code = body["code"]?.toString()
        if (code == null || code == "200") return body
        when (code) {
            "401", "402", "403" -> throw WeatherFail(
                WeatherErr.unauthorized,
                "和风鉴权失败：Key 无效、额度透支、Host 错配或无接口权限",
                "核对 Key 绑定与额度；若为 403 Invalid Host，自 2024 起须改用账号专属" +
                    "API Host（设置页 qweather_host，形如 xxxx.re.qweatherapi.com）",
            )
            "404" -> throw WeatherFail(
                WeatherErr.cityNotFound,
                "该地点无天气数据", "检查城市名/行政区写法，或改用经纬度查询",
            )
            "429" -> throw WeatherFail(
                WeatherErr.rateLimited,
                "和风频控：配额已耗尽", "降低调用频率；已有缓存时会自动回放",
            )
            else -> throw WeatherFail(
                WeatherErr.network, "和风返回未知业务码 $code", "稍后重试，或核对接口权限",
            )
        }
    }

    // ------------------------------------------------------------------
    // 缓存
    // ------------------------------------------------------------------

    private fun isFresh(e: CacheEntry): Boolean =
        Duration.between(e.at, clock()).toMillis() < ttlMs

    /** 打上 `isCached: true`（缓存回放时对外可观察，Agent 不得当作实时数据）。 */
    private fun markCached(r: WeatherResult): WeatherResult = r.copy(isCached = true)

    /** 设备本地今日 `YYYY-MM-DD`（astronomy 缺省日期）。 */
    private fun deviceToday(): String =
        LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
}

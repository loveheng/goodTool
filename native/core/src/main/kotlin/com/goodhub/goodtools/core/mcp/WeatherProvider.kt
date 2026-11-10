// 天气能力端口（依赖反转接缝，移植自 lib/mcp/weather_provider.dart）。
//
// 内核（MCP 工具面 / 业务编排）只依赖以下抽象接口，不直接碰 HttpClient 或
// 定位；具体实现（和风 QWeather 联网、坐标回退）由上层注入，保证无设备、
// 无网络环境下可用 Mock 走通 100% 确定性单测。
// 契约正文见 `docs/product/weather.md`（错误模型 / 回退链 / 传输层硬性约束）。
//
// **JVM 同步化**（模块 #6/#7 同一裁决）。
package com.goodhub.goodtools.core.mcp

/** 天气错误码枚举（product/weather.md「错误模型」；命名对齐地理的 `ERR_AMAP_*`）。 */
object WeatherErr {
    /** `qweather_key` 未配置（SettingsKv 读取为空）。 */
    const val keyMissing = "ERR_WEATHER_KEY_MISSING"

    /** HTTP/Body `401`/`402`/`403`：Key 无效、额度透支、Host 错配、无接口权限。 */
    const val unauthorized = "ERR_WEATHER_UNAUTHORIZED"

    /** 未配置和风账号专属 API Host（2024 起公共 devapi/api 域名已停用返回 403）。 */
    const val hostMissing = "ERR_WEATHER_HOST_MISSING"

    /** 账号专属 Host 无效或该 Host 未开通目标 API——与「Key 无效」区分开，便于走「去改 Host」自愈。 */
    const val hostInvalid = "ERR_WEATHER_HOST_INVALID"

    /** GeoAPI 查无此城，或天气 Body `code:"404"` 无该地点数据。 */
    const val cityNotFound = "ERR_CITY_NOT_FOUND"

    /** 回退链五級皆空（无 lat/lng、无 city、无设置城市、无定位权限）。 */
    const val locationUnavailable = "ERR_LOCATION_UNAVAILABLE"

    /** 网络异常 / 超时 / DNS 失败（HTTP 层）。 */
    const val network = "ERR_NETWORK"

    /** HTTP 429 或 Body `code:"429"`，且无可用缓存可回退。 */
    const val rateLimited = "ERR_RATE_LIMITED"
}

/** 结构化天气错误（自愈三件套：机器码 + 人话 + 指引）。
 *
 * [suggestion] 面向 Agent 给出「下一步怎么做」，不透传原始业务码与堆栈。
 */
data class WeatherError(
    val code: String,
    val message: String,
    val suggestion: String? = null,
)

/**
 * 天气结果信封：**永不 null**。
 *
 * 原设计「失败返回 null」是反模式——Key 缺失/配额耗尽时返回 null，Agent 会
 * 编造天气或给出无因失败（weather.md「错误模型」）。故统一为结构化信封。
 */
data class WeatherResult(
    val success: Boolean,
    val error: WeatherError? = null,
    /** 和风返回的**完整行政链**（如「北京市 朝阳区」），消除重名歧义。 */
    val city: String? = null,
    /** 和风 LocationID（如 `101010100`）。 */
    val locationId: String? = null,
    /** 数据更新时间（ISO 8601 带偏移，原样保真透传）。 */
    val updateTime: String? = null,
    /** 实时天气投影（`now` 端点）。 */
    val now: Map<String, Any?>? = null,
    /** 逐日预报；弱依赖失败时为空列表（非空、不 null）。 */
    val forecast: List<Map<String, Any?>> = emptyList(),
    /** 气象预警；**弱依赖**——无预警或请求失败恒为空列表，不阻断主数据。 */
    val alerts: List<Map<String, Any?>> = emptyList(),
    /** 是否回放缓存（TTL 命中或 429 缓存回退）。 */
    val isCached: Boolean = false,
) {
    companion object {
        fun success(
            city: String? = null,
            locationId: String? = null,
            updateTime: String? = null,
            now: Map<String, Any?>? = null,
            forecast: List<Map<String, Any?>> = emptyList(),
            alerts: List<Map<String, Any?>> = emptyList(),
            isCached: Boolean = false,
        ) = WeatherResult(
            success = true,
            city = city,
            locationId = locationId,
            updateTime = updateTime,
            now = now,
            forecast = forecast,
            alerts = alerts,
            isCached = isCached,
        )

        fun failure(error: WeatherError) = WeatherResult(success = false, error = error)
    }
}

/** 城市搜索候选（GeoAPI lookup 投影；UI 搜索条与「添加城市」用）。 */
data class QCityOption(
    /** 和风完整行政链（如「北京市 朝阳区」，消重名歧义）。 */
    val name: String,
    val lat: Double,
    val lng: Double,
    /** 和风 LocationID（如 `101010100`；留档用，取数按坐标直查）。 */
    val locationId: String? = null,
)

/** 城市搜索结果信封：**永不 null**（对齐 [WeatherResult] 反模式口径）。 */
data class CitySearchResult(
    val success: Boolean,
    val error: WeatherError? = null,
    /** 候选列表；「查无此城」为**成功但空列表**（非错误）。 */
    val options: List<QCityOption> = emptyList(),
) {
    companion object {
        fun success(options: List<QCityOption>) = CitySearchResult(success = true, options = options)
        fun failure(error: WeatherError) = CitySearchResult(success = false, error = error)
    }
}

/** 天气投影提供方抽象：内核（工具面）仅依赖本接口，不碰 I/O。
 * 具体实现 `QWeatherProvider`（HTTP）随模块 #9 注入。
 */
interface WeatherProvider {
    /** 实时 + [days] 天预报 + 预警；**永不返回 null**（失败走 [WeatherResult.failure]）。
     *
     * 位置优先级由实现按 weather.md「缺省回退链」处理：显式 `lat/lng` > `city` >
     * 设置项 `weather_location` > `LocationSensorProvider.current()`。
     */
    fun forecast(city: String? = null, lat: Double? = null, lng: Double? = null, days: Int = 3): WeatherResult

    /** 城市名模糊搜索（GeoAPI lookup，多候选）；**永不返回 null**。
     * 未配 Key/Host 时走 [CitySearchResult.failure] 结构化报错，不静默空列表。
     */
    fun searchCity(query: String): CitySearchResult

    /** 坐标反查城市（GeoAPI lookup `location=lng,lat`）；地图选点加城市用。
     * 与 [searchCity] 同信封同口径：「查无此城」= 成功空列表，失败带机器码。
     */
    fun lookupCityByCoords(lat: Double, lng: Double): CitySearchResult

    /** 实时空气质量 AQI（`/v7/air/now`，投影进 [WeatherResult.now]）；永不 null。 */
    fun air(city: String? = null, lat: Double? = null, lng: Double? = null): WeatherResult

    /** 生活指数（`/v7/indices/1d|3d`，投影进 [WeatherResult.forecast]）；永不 null。
     * [type] 数字或逗号分隔多值；缺省省略由和风默认。
     */
    fun indices(city: String? = null, lat: Double? = null, lng: Double? = null, days: Int = 1, type: String? = null): WeatherResult

    /** 日出日落（`/v7/astronomy/solar`，投影进 [WeatherResult.now]）；永不 null。
     * [date] `YYYY-MM-DD`，null = 设备今日。
     */
    fun astronomy(city: String? = null, lat: Double? = null, lng: Double? = null, date: String? = null): WeatherResult

    /** 分钟级降水（`/v7/minutely/5m`，summary 投影进 [WeatherResult.now]、
     *  序列投影进 [WeatherResult.forecast]）；永不 null。
     */
    fun minutely(city: String? = null, lat: Double? = null, lng: Double? = null): WeatherResult
}

/**
 * 默认空实现：未注入真实源时返回 `ERR_WEATHER_KEY_MISSING` 信封（引导配置），
 * **不是 null**——静默 null 会让 Agent 编造天气。
 */
class NullWeatherProvider : WeatherProvider {
    override fun forecast(city: String?, lat: Double?, lng: Double?, days: Int): WeatherResult = keyMissing()

    override fun searchCity(query: String): CitySearchResult = keyMissingCity()

    override fun lookupCityByCoords(lat: Double, lng: Double): CitySearchResult = keyMissingCity()

    override fun air(city: String?, lat: Double?, lng: Double?): WeatherResult = keyMissing()

    override fun indices(city: String?, lat: Double?, lng: Double?, days: Int, type: String?): WeatherResult = keyMissing()

    override fun astronomy(city: String?, lat: Double?, lng: Double?, date: String?): WeatherResult = keyMissing()

    override fun minutely(city: String?, lat: Double?, lng: Double?): WeatherResult = keyMissing()

    companion object {
        private fun keyMissing() = WeatherResult.failure(
            WeatherError(
                WeatherErr.keyMissing,
                "和风天气 API Key 未配置",
                suggestion = "请在 App 设置页填入 QWeather API Key",
            ),
        )

        private fun keyMissingCity() = CitySearchResult.failure(
            WeatherError(
                WeatherErr.keyMissing,
                "和风天气 API Key 未配置",
                suggestion = "请在 App 设置页填入 QWeather API Key",
            ),
        )
    }
}

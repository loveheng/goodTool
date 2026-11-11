// 天气 UI 适配层，移植自 lib/ui_ports/weather_port.dart。
// WeatherProvider → 类型化视图；与 MCP 工具面并列共享同一内核（UI 与 Agent
// 同源，频控/缓存不分裂）；UI 不消费文本信封（R2）。JVM 同步化。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.mcp.CitySearchResult
import com.goodhub.goodtools.core.mcp.WeatherProvider
import com.goodhub.goodtools.core.mcp.WeatherResult

/** 实时天气视图（类型化；和风 `now` 投影）。 */
data class WeatherNowView(
    /** 天气现象（人话中文，和风原样）。 */
    val text: String,
    /** 温度（原始串，遥测轨渲染；单位 ℃）。 */
    val temp: String? = null,
    /** 体感温度。 */
    val feelsLike: String? = null,
    /** 相对湿度（%）。 */
    val humidity: String? = null,
    val windDir: String? = null,
    val windScale: String? = null,
)

/** 逐日预报视图（类型化；和风 `daily` 投影）。 */
data class WeatherDayView(
    /** 日期（`YYYY-MM-DD`）。 */
    val date: String,
    /** 白天天气现象。 */
    val textDay: String,
    val tempMax: String? = null,
    val tempMin: String? = null,
    val humidity: String? = null,
    val windDirDay: String? = null,
    val windScaleDay: String? = null,
    /** 降水量（mm）。 */
    val precip: String? = null,
) {
    /** 温度区间展示串（`12 ~ 20℃`；缺段不脑补）。 */
    val tempRange: String
        get() {
            val lo = tempMin
            val hi = tempMax
            if (lo == null && hi == null) return ""
            if (lo == null) return "$hi℃"
            if (hi == null) return "$lo℃"
            return "$lo ~ $hi℃"
        }
}

/** 气象预警视图（弱依赖：无预警恒空列表）。 */
data class WeatherAlertView(
    val title: String,
    /** 等级（和风原样，如「橙色」）。 */
    val severity: String? = null,
    val description: String? = null,
)

/** 天气查询结果视图（永不 null 的类型化信封）。 */
data class WeatherView(
    val ok: Boolean,
    /** 和风完整行政链（消重名歧义）。 */
    val city: String? = null,
    /** 数据更新时间（ISO 8601 原样保真）。 */
    val updateTime: String? = null,
    val now: WeatherNowView? = null,
    val days: List<WeatherDayView> = emptyList(),
    val alerts: List<WeatherAlertView> = emptyList(),
    /** 是否回放缓存（TTL 命中或 429 回退）。 */
    val isCached: Boolean = false,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

/** 城市搜索候选视图（GeoAPI lookup 投影；搜索条与「添加城市」用）。 */
data class WeatherCityOptionView(
    /** 和风完整行政链（消重名歧义）。 */
    val name: String,
    val lat: Double,
    val lng: Double,
    /** 和风 LocationID（留档用；取数按坐标直查）。 */
    val locationId: String? = null,
)

/** 城市搜索结果视图（永不 null 的类型化信封；「查无此城」= ok 且空列表）。 */
data class CitySearchView(
    val ok: Boolean,
    val options: List<WeatherCityOptionView> = emptyList(),
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

/** 天气 UI 端口：WeatherProvider → 类型化视图。 */
class WeatherPort(private val provider: WeatherProvider) {

    fun forecast(
        city: String? = null,
        lat: Double? = null,
        lng: Double? = null,
        days: Int = DEFAULT_DAYS,
    ): WeatherView {
        if (days < MIN_DAYS || days > MAX_DAYS) {
            return WeatherView(
                ok = false,
                errorCode = "INVALID_ARGUMENT",
                message = "days 超出范围：$days",
                suggestion = "days 取 $MIN_DAYS~$MAX_DAYS",
            )
        }
        if ((lat == null) != (lng == null)) {
            return WeatherView(
                ok = false,
                errorCode = "MISSING_ARGUMENT",
                message = "lat 与 lng 须成对传入（或改用城市名）",
                suggestion = "经纬度必须成对；只给一个无法定位",
            )
        }

        val trimmedCity = city?.trim()?.takeIf { it.isNotEmpty() }
        val r = provider.forecast(city = trimmedCity, lat = lat, lng = lng, days = days)

        if (!r.success) {
            val e = r.error
            return WeatherView(
                ok = false,
                errorCode = e?.code ?: "ERR_WEATHER_UNKNOWN",
                message = e?.message ?: "天气取数失败",
                suggestion = e?.suggestion,
            )
        }
        return WeatherView(
            ok = true,
            city = r.city,
            updateTime = r.updateTime,
            now = toNow(r.now),
            days = r.forecast.map { toDay(it) },
            alerts = r.alerts.map { toAlert(it) },
            isCached = r.isCached,
        )
    }

    /** 城市搜索（搜索条）：多候选类型化投影；「查无此城」= 成功空列表。 */
    fun searchCity(query: String): CitySearchView =
        toSearchView(provider.searchCity(query))

    /** 坐标反查城市（地图页选点加城市）：投影同 [searchCity]。 */
    fun lookupCityByCoords(lat: Double, lng: Double): CitySearchView =
        toSearchView(provider.lookupCityByCoords(lat, lng))

    companion object {
        const val MIN_DAYS = 1
        const val MAX_DAYS = 7
        const val DEFAULT_DAYS = 3

        /** `CitySearchResult` → `CitySearchView`（搜索与坐标反查共用同一投影）。 */
        fun toSearchView(r: CitySearchResult): CitySearchView {
            if (!r.success) {
                val e = r.error
                return CitySearchView(
                    ok = false,
                    errorCode = e?.code ?: "ERR_WEATHER_UNKNOWN",
                    message = e?.message ?: "城市搜索失败",
                    suggestion = e?.suggestion,
                )
            }
            return CitySearchView(
                ok = true,
                options = r.options.map { o ->
                    WeatherCityOptionView(
                        name = o.name,
                        lat = o.lat,
                        lng = o.lng,
                        locationId = o.locationId,
                    )
                },
            )
        }

        fun toNow(raw: Map<String, Any?>?): WeatherNowView? {
            if (raw == null) return null
            fun s(k: String): String? {
                val v = raw[k]
                return when {
                    v is String && v.isNotEmpty() -> v
                    v != null -> v.toString()
                    else -> null
                }
            }
            return WeatherNowView(
                text = s("text") ?: "未知",
                temp = s("temp"),
                feelsLike = s("feelsLike"),
                humidity = s("humidity"),
                windDir = s("windDir"),
                windScale = s("windScale"),
            )
        }

        fun toDay(raw: Map<String, Any?>): WeatherDayView {
            fun s(k: String): String? {
                val v = raw[k]
                return when {
                    v is String && v.isNotEmpty() -> v
                    v != null -> v.toString()
                    else -> null
                }
            }
            return WeatherDayView(
                date = s("fxDate") ?: "",
                textDay = s("textDay") ?: "未知",
                tempMax = s("tempMax"),
                tempMin = s("tempMin"),
                humidity = s("humidity"),
                windDirDay = s("windDirDay"),
                windScaleDay = s("windScaleDay"),
                precip = s("precip"),
            )
        }

        fun toAlert(raw: Map<String, Any?>): WeatherAlertView {
            fun s(k: String): String? {
                val v = raw[k]
                return when {
                    v is String && v.isNotEmpty() -> v
                    v != null -> v.toString()
                    else -> null
                }
            }
            return WeatherAlertView(
                title = s("title") ?: "气象预警",
                severity = s("severity"),
                description = s("text"),
            )
        }
    }
}

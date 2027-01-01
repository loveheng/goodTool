// weather 领域网关适配层（S5b + 域深化四件，移植自 lib/tools/weather_tool.dart）：
// 把 WeatherProvider 端口包成 1 个 MCP 工具，注册 2 个原子动作（全 R 档：
// weather_forecast / weather_air；indices/astronomy/minutely 已按「AI 用不到即淘汰」裁撤）
//
// 可见性（§3.3 G2）：仅公开 buildWeatherTool()；具体子操作为 internal。
// 依赖性（无头红线）：weather.md「档位：R」⇒ 本文件不 import CommandGateway、
// 不出现 dispatch / admits 调用；取数全经 WeatherProvider 注入。
// 错误口径：一律结构化信封（code + message + suggestion），裸码由派发层加 `weather.` 前缀。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.mcp.CategoryTool
import com.goodhub.goodtools.core.mcp.SubAction
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.ToolVisibility
import com.goodhub.goodtools.core.mcp.WeatherProvider
import com.goodhub.goodtools.core.action.parseDouble
import com.goodhub.goodtools.core.action.parseInt
import com.goodhub.goodtools.core.mcp.WeatherResult

/** 合法预报天数（weather.md：1~3 走 /v7/weather/3d，>3 走 /v7/weather/7d）。 */
private const val MIN_DAYS = 1
private const val MAX_DAYS = 7
private const val DEFAULT_DAYS = 3

/** 公开入口：构建 `weather` 领域网关，注册 2 个子操作。
 *
 * R 档-only（weather.md 档位表为 R），commandGateway 传 null——call 仅 W 档才
 * 触达网关，R 档物理不可穿透（fail-closed）。
 *
 * [ToolVisibility.SHARED]：本域属四大聚合工具之一，声明允许宿主收进共享面。
 */
fun buildWeatherTool(provider: WeatherProvider): CategoryTool {
    val cat = CategoryTool(
        categoryName = "weather",
        categoryDescription = "天气：实时天气与 3~7 天结构化预报、气象灾害预警、实时空气质量 AQI、生活指数、" +
            "日出日落、分钟级降水（和风 QWeather 后端）。" +
            "位置解析优先级 = 显式经纬度 > city 城市名 > 设置项 weather_location > 设备当前定位；" +
            "全部缺失返回 ERR_LOCATION_UNAVAILABLE。与日历联动做出行建议时常用 days=7。",
        commandGateway = null,
        visibility = ToolVisibility.SHARED,
        // SDK 0.2.0 annotations：全部子操作（预报/空气）均为只读查询。
        readOnlyHint = true,
    )
    cat.register(WeatherForecastSub(provider))
    cat.register(WeatherAirSub(provider))
    return cat
}

private fun weatherErr(code: String, message: String, suggestion: String? = null): SubActionResult {
    val d = LinkedHashMap<String, Any?>()
    d["code"] = code
    d["message"] = message
    if (suggestion != null) d["suggestion"] = suggestion
    return SubActionResult.structuredError(code, message, d)
}

private fun optString(raw: Any?): String? = (raw as? String)?.trim()?.ifEmpty { null }

/** weather_forecast：实时 + 多日预报 + 预警（R 档）。 */
internal class WeatherForecastSub(private val provider: WeatherProvider) : SubAction {
    override val name = "weather_forecast"

    override val description =
        "查询指定城市的实时天气与 3~7 天预报（温度/天气现象/降水/风向），并搭载气象灾害预警。" +
            "城市名经 GeoAPI 解析为 LocationID，出参 city 返回和风完整行政链（消重名歧义）；" +
            "预警为弱依赖，失败不影响主数据（恒返回空数组）。" +
            "入参全空时按「设置城市 → 设备定位」回退，全部缺失报 ERR_LOCATION_UNAVAILABLE。"

    override val paramSignature = "weather_forecast(city?: string, lat?: number, lng?: number, days?: int) [全可选]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        // days 缺省 3；解析失败/越界一律带码返回，**不静默兜底为默认值**。
        val rawDays = params["days"]
        val dayCount: Int = if (rawDays == null) {
            DEFAULT_DAYS
        } else {
            val d = parseInt(rawDays)
            if (d == null) {
                return weatherErr(
                    "INVALID_ARGUMENT", "days 不是合法整数：$rawDays",
                    suggestion = "days 取 $MIN_DAYS~$MAX_DAYS（默认 $DEFAULT_DAYS）",
                )
            }
            if (d < MIN_DAYS || d > MAX_DAYS) {
                return weatherErr(
                    "INVALID_ARGUMENT", "days 超出范围：$d",
                    suggestion = "days 取 $MIN_DAYS~$MAX_DAYS：≤3 走三日预报，>3 走七日预报",
                )
            }
            d
        }

        val loc = parseLocArgs(params)
        loc.error?.let { return it }
        val locArgs = loc.args!!

        val r = provider.forecast(city = locArgs.city, lat = locArgs.lat, lng = locArgs.lng, days = dayCount)
        if (!r.success) return failOf(r)

        return jsonSuccess(
            buildMap<String, Any?> {
                put("success", true)
                if (r.city != null) put("city", r.city)
                if (r.locationId != null) put("locationId", r.locationId)
                if (r.updateTime != null) put("updateTime", r.updateTime)
                if (r.now != null) put("now", r.now)
                put("forecast", r.forecast)
                put("alerts", r.alerts)
                put("isCached", r.isCached)
                put("days", dayCount)
            },
        )
    }
}

/** 位置入参（city / lat / lng，五动作共用同一宽容解析口径，G5）。 */
internal class LocArgs(
    val city: String?,
    val lat: Double?,
    val lng: Double?,
)

/** city/lat/lng 宽容解析：lat/lng 须成对，不可解析一律产出带码错误，**禁兜底**。
 *  [error] 非 null = 失败（已是终态结果）。
 */
internal class LocParse(val args: LocArgs?, val error: SubActionResult?)

internal fun parseLocArgs(params: Map<String, Any?>): LocParse {
    val city = params["city"]
    val latRaw = params["lat"]
    val lngRaw = params["lng"]
    val lat = if (latRaw == null) null else parseDouble(latRaw)
    val lng = if (lngRaw == null) null else parseDouble(lngRaw)
    if (latRaw != null && lat == null) {
        return LocParse(null, weatherErr("INVALID_ARGUMENT", "lat 不是合法数值：$latRaw"))
    }
    if (lngRaw != null && lng == null) {
        return LocParse(null, weatherErr("INVALID_ARGUMENT", "lng 不是合法数值：$lngRaw"))
    }
    if ((lat == null) != (lng == null)) {
        return LocParse(
            null,
            weatherErr(
                "MISSING_ARGUMENT", "lat 与 lng 须成对传入（或改用 city）",
                suggestion = "经纬度按 WGS-84/GCJ-02 均可，但必须成对；只给一个无法定位",
            ),
        )
    }
    return LocParse(LocArgs(optString(city), lat, lng), null)
}

/** 失败信封 → 结构化错误结果（五动作共用）。 */
internal fun failOf(r: WeatherResult): SubActionResult {
    val e = r.error
    return weatherErr(
        e?.code ?: "ERR_WEATHER_UNKNOWN",
        e?.message ?: "天气取数失败",
        suggestion = e?.suggestion,
    )
}

/** weather_air：实时空气质量 AQI（R 档）。 */
internal class WeatherAirSub(private val provider: WeatherProvider) : SubAction {
    override val name = "weather_air"

    override val description =
        "查询实时空气质量（AQI 指数、等级、首要污染物与 pm2.5/pm10 等分项）。" +
            "位置解析与 weather_forecast 同回退链；「出门要不要戴口罩/开净化器」类问题的数据源。"

    override val paramSignature = "weather_air(city?: string, lat?: number, lng?: number) [全可选]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val loc = parseLocArgs(params)
        loc.error?.let { return it }
        val args = loc.args!!
        val r = provider.air(city = args.city, lat = args.lat, lng = args.lng)
        if (!r.success) return failOf(r)
        return jsonSuccess(
            buildMap<String, Any?> {
                put("success", true)
                if (r.city != null) put("city", r.city)
                if (r.locationId != null) put("locationId", r.locationId)
                if (r.updateTime != null) put("updateTime", r.updateTime)
                if (r.now != null) put("air", r.now)
                put("isCached", r.isCached)
            },
        )
    }
}



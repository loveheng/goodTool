// 天气城市存储：WeatherCityStore（读）+ WeatherCityWriter（写）端口的双实现
// （移植自 lib/service/weather_city_store.dart）。多城市列表是用户私有数据
// （product/weather.md「用户侧城市管理」），写操作不进 MCP 工具面（对齐收藏地点范式）。
//
// - [InMemoryWeatherCityStore]：单测 / 无头——无存储依赖。
// - [KvWeatherCityStore]：持久化（SettingsKv 端口承载，JSON 字符串列表；
//   Dart 侧对应 SharedPreferences 实现）。非凭证数据，不走 SecretStore 分流。
//
// 纪律：写端口**只给用户侧 Actor 持有**（经装配件注入）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.encode
import com.goodhub.goodtools.core.mcp.parseToPlain
import java.security.SecureRandom

/** SettingsKv 键（WeatherCity JSON 字符串列表，Dart 侧同名 SharedPreferences 键）。 */
const val K_WEATHER_CITIES_PREF_KEY = "weather_cities"

/** 城市条数硬上限（配额护栏：开发版和风配额极低，多城市取数放大频控压力）。 */
const val WEATHER_CITY_LIMIT = 10

/** 城市名长度上限（Actor 校验）。 */
const val WEATHER_CITY_NAME_MAX_LENGTH = 40

/** 已添加城市（用户侧数据）。 */
data class WeatherCity(
    /** `wx_city_` + 8 位十六进制。 */
    val id: String,
    /** 展示名（和风完整行政链，如「北京市 朝阳区」；Actor 校验 1~40 字符）。 */
    val name: String,
    /** 纬度（WGS-84/GCJ-02 差异在天气精度下可忽略，和风按坐标直查）。 */
    val lat: Double,
    val lng: Double,
    /** 和风 LocationID（搜索时解析所得，留档；取数按坐标直查不经 GeoAPI）。 */
    val locationId: String? = null,
) {
    fun toJson(): Map<String, Any?> = buildMap {
        put("id", id)
        put("name", name)
        put("lat", lat)
        put("lng", lng)
        if (locationId != null) put("locationId", locationId)
    }

    companion object {
        /** 解码失败抛 [Exception]，由调用方转结构化错误——不静默跳过坏行。 */
        @Suppress("UNCHECKED_CAST")
        fun fromJson(m: Map<String, Any?>): WeatherCity = WeatherCity(
            id = m["id"] as String,
            name = m["name"] as String,
            lat = (m["lat"] as Number).toDouble(),
            lng = (m["lng"] as Number).toDouble(),
            locationId = m["locationId"] as? String,
        )
    }
}

private val idRandom = SecureRandom()

/** id 生成（对齐 favorite_place_store 口径）。 */
fun newWeatherCityId(): String {
    val n = idRandom.nextLong() and 0xFFFFFFFFL
    return "wx_city_${n.toString(16).padStart(8, '0')}"
}

/** 读端口。 */
interface WeatherCityStore {
    fun list(): List<WeatherCity>
}

/** 写端口（只给用户侧 Actor 持有）。 */
interface WeatherCityWriter {
    /** 新增一条，返回 id；超出 [WEATHER_CITY_LIMIT] 抛 [WeatherCityLimitExceeded]；
     *  重名（trim 后全等）抛 [WeatherCityDuplicate]——不静默去重覆盖。
     */
    fun addCity(city: WeatherCity): String

    /** 按 id 删除；无匹配返回 false（Actor 转 NOT_FOUND）。 */
    fun deleteCity(id: String): Boolean
}

/** 超出城市上限（Actor 转 `WEATHER_CITY_LIMIT_EXCEEDED`，不静默挤掉旧条目）。 */
class WeatherCityLimitExceeded(val limit: Int) : Exception()

/** 重名城市（Actor 转 `WEATHER_CITY_DUPLICATE`）。 */
class WeatherCityDuplicate(val name: String) : Exception()

/** 内存实现：进程重启即失。 */
open class InMemoryWeatherCityStore : WeatherCityStore, WeatherCityWriter {
    private val items = mutableListOf<WeatherCity>()

    override fun list(): List<WeatherCity> = items.toList()

    override fun addCity(city: WeatherCity): String {
        if (items.any { it.name.trim() == city.name.trim() }) {
            throw WeatherCityDuplicate(city.name)
        }
        if (items.size >= WEATHER_CITY_LIMIT) {
            throw WeatherCityLimitExceeded(WEATHER_CITY_LIMIT)
        }
        items.add(city)
        return city.id
    }

    override fun deleteCity(id: String): Boolean {
        val n = items.size
        items.removeAll { it.id == id }
        return items.size != n
    }
}

/** SettingsKv 承载的持久化实现（Dart 侧对应 SharedPrefsWeatherCityStore）。 */
class KvWeatherCityStore(
    private val kv: SettingsKv,
) : WeatherCityStore, WeatherCityWriter {

    constructor() : this(InMemoryKv()) // 便捷构造：进程内持久化

    override fun list(): List<WeatherCity> = decode()

    override fun addCity(city: WeatherCity): String {
        val all = decode()
        if (all.any { it.name.trim() == city.name.trim() }) {
            throw WeatherCityDuplicate(city.name)
        }
        if (all.size >= WEATHER_CITY_LIMIT) {
            throw WeatherCityLimitExceeded(WEATHER_CITY_LIMIT)
        }
        save(all + city)
        return city.id
    }

    override fun deleteCity(id: String): Boolean {
        val all = decode()
        val next = all.filter { it.id != id }
        if (next.size == all.size) return false
        save(next)
        return true
    }

    private fun decode(): List<WeatherCity> {
        val raw = kv.settingsGet(K_WEATHER_CITIES_PREF_KEY) ?: return emptyList()
        // JSON 字符串列表编码（与 Dart setStringList 同形）：单串存 JSON 数组。
        val arr = parseToPlain(raw) as? List<*> ?: return emptyList()
        return arr.mapNotNull { e ->
            @Suppress("UNCHECKED_CAST")
            (e as? Map<String, Any?>)?.let { WeatherCity.fromJson(it) }
        }
    }

    private fun save(cities: List<WeatherCity>) {
        kv.settingsSet(
            mapOf(K_WEATHER_CITIES_PREF_KEY to encode(cities.map { it.toJson() })),
        )
    }
}

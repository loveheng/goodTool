// 天气城市列表类型化端口：读走 WeatherCityStore，写组装用户命令交
// CommandGateway.dispatchUser（唯一写入口，AI 侧注册表物理分离）。
// 纯 Kotlin，可 headless 单测；UI 不碰 KV / Command / JSON。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.service.WeatherCity
import com.goodhub.goodtools.core.service.WeatherCityStore

/** 写结果：结构化失败 + 写后最新城市列表（standards §5.2）。 */
data class CityWriteResult(
    val ok: Boolean,
    val cities: List<WeatherCity>,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

class WeatherCityPort(
    private val store: WeatherCityStore,
    private val gateway: CommandGateway,
) {
    fun cities(): List<WeatherCity> = store.list()

    fun add(
        name: String,
        lat: Double,
        lng: Double,
        locationId: String? = null,
    ): CityWriteResult = write(
        "user_weather_city_add",
        mapOf("name" to name, "lat" to lat, "lng" to lng, "locationId" to locationId),
    )

    fun delete(id: String): CityWriteResult = write(
        "user_weather_city_delete",
        mapOf("id" to id),
    )

    private fun write(name: String, payload: Map<String, Any?>): CityWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        return CityWriteResult(
            ok = result.ok,
            cities = store.list(),
            errorCode = result.errorCode,
            message = result.message,
            suggestion = result.suggestion,
        )
    }
}

// 天气城市用户侧 Actor（移植自 lib/service/weather_city_actors.dart）+ 命令族
// （lib/action/weather_commands.dart）：把**用户本人**的城市增删落到 store。
//
// 纪律同收藏地点 Actor：
// - 校验在 Actor 内（必填 / 取值域 / 超长），失败回**结构化机器码 + suggestion**；
// - 写后回**写入确认**（id + 当前条数）；
// - 写端口只在此持有。
//
// 多城市列表是**用户本人自决**的写，命令名**不进 MCP 工具面**（weather 的 action
// 枚举内无 `user_*`），故 AI **不可触达**——信任模型对齐 user_save_draft。
// 命令**只承载载荷**，校验与落盘在本 Actor——UI 层不自行鉴权、不自行写存储。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult

/** 天气域用户侧命令族（`user_weather_*` 前缀）。 */
class UserWeatherCityAddCommand(payload: Map<String, Any?>) :
    Command("user_weather_city_add", payload)

/** 删除一条已添加城市。 */
class UserWeatherCityDeleteCommand(payload: Map<String, Any?>) :
    Command("user_weather_city_delete", payload)

class WeatherCityActors(
    private val store: WeatherCityStore,
    private val writer: WeatherCityWriter,
) {
    /** 登记进用户侧注册表（AI 不可触达）。 */
    fun register(gateway: CommandGateway) {
        gateway.registerUser("user_weather_city_add", ::addCity)
        gateway.registerUser("user_weather_city_delete", ::deleteCity)
    }

    /** 新增城市。载荷 `{name, lat, lng, locationId?}`。
     *
     * `name` 取和风完整行政链（消重名歧义，1~40 字符）；重名 trim 后全等判
     * [WeatherCityDuplicate]；`locationId` 可选留档（取数按坐标直查不经 GeoAPI）。
     */
    fun addCity(cmd: Command): UserCommandResult {
        val p = cmd.payload

        val name = p["name"]
        if (name !is String || name.trim().isEmpty()) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少必填参数 name（非空字符串）",
                suggestion = "name 取和风行政链（如「北京市 朝阳区」），1~40 字符",
            )
        }
        val trimmedName = name.trim()
        if (trimmedName.length > WEATHER_CITY_NAME_MAX_LENGTH) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "name 超长（${trimmedName.length} > $WEATHER_CITY_NAME_MAX_LENGTH 字符）",
                suggestion = "name 压缩到 $WEATHER_CITY_NAME_MAX_LENGTH 字符以内",
            )
        }

        val lat = asDouble(p["lat"])
        val lng = asDouble(p["lng"])
        if (lat == null || lng == null) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少必填参数 lat / lng（数值）",
                suggestion = "lat/lng 为 double；来自搜索结果坐标",
            )
        }
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "经纬度越界（lat=$lat, lng=$lng）",
                suggestion = "纬度 -90~90，经度 -180~180",
            )
        }

        val locationId = p["locationId"]
        val trimmedLocationId = (locationId as? String)?.trim()?.ifEmpty { null }

        val city = WeatherCity(
            id = newWeatherCityId(),
            name = trimmedName,
            lat = lat,
            lng = lng,
            locationId = trimmedLocationId,
        )
        return try {
            val id = writer.addCity(city)
            UserCommandResult.success(
                linkedMapOf("id" to id, "name" to trimmedName, "count" to listCount()),
            )
        } catch (e: WeatherCityDuplicate) {
            UserCommandResult.failure(
                "WEATHER_CITY_DUPLICATE",
                "城市已存在：$trimmedName",
                suggestion = "同一城市只需添加一次",
            )
        } catch (e: WeatherCityLimitExceeded) {
            UserCommandResult.failure(
                "WEATHER_CITY_LIMIT_EXCEEDED",
                "城市已达上限 ${e.limit} 个",
                suggestion = "开发版和风配额有限，删除不再需要的城市后再添加",
            )
        }
    }

    /** 删除城市。载荷 `{id}`。 */
    fun deleteCity(cmd: Command): UserCommandResult {
        val id = cmd.payload["id"]
        if (id !is String || id.trim().isEmpty()) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少必填参数 id（城市条目 id）",
            )
        }
        val deleted = writer.deleteCity(id.trim())
        if (!deleted) {
            return UserCommandResult.failure(
                "NOT_FOUND",
                "城市 id 不存在：${id.trim()}",
                suggestion = "先读城市列表取有效 id",
            )
        }
        return UserCommandResult.success(
            linkedMapOf("deleted" to true, "count" to listCount()),
        )
    }

    private fun listCount(): Int = store.list().size

    private fun asDouble(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }
}

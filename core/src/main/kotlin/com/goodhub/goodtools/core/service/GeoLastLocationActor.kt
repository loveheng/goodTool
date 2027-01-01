// 地图页「上次定位点」用户侧 Actor，移植自 lib/service/geo_last_location_actor.dart。
// 纪律同设置 Actor：校验在 Actor 内，失败回结构化机器码；写端口（KV）只在此持有，
// UI 经 Port → 网关（R1）。geo_last_location 是会话态键：不进 userWritable / 回显枚举，
// AI 不可经 MCP 工具面触达。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import com.goodhub.goodtools.core.action.parseDouble
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.SettingsKeys

class GeoLastLocationActor(val kv: SettingsKv) {

    /** 登记进用户侧注册表（AI 不可触达）。 */
    fun register(gateway: CommandGateway) {
        gateway.registerUser("user_geo_save_last_location", ::save)
    }

    /** 记住上次定位点。载荷 `{lat, lng}`（GCJ-02 显示坐标）。 */
    fun save(cmd: Command): UserCommandResult {
        val p = cmd.payload
        val lat = parseDouble(p["lat"])
        val lng = parseDouble(p["lng"])
        if (lat == null || lng == null) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少必填参数 lat / lng（数值）",
                suggestion = "lat/lng 为 GCJ-02 double 坐标",
            )
        }
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "经纬度越界（lat=$lat, lng=$lng）",
                suggestion = "纬度 -90~90，经度 -180~180",
            )
        }
        kv.settingsSet(mapOf(SettingsKeys.geoLastLocation to "$lat,$lng"))
        return UserCommandResult.success(linkedMapOf<String, Any?>("saved" to true))
    }
}

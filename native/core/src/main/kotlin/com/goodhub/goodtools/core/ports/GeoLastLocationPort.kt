// 地图页「上次定位点」UI 适配层，移植自 lib/ui_ports/geo_last_location_port.dart。
// 读经 Repository（R5），写经 CommandGateway（R1）。
// 坐标口径 = GCJ-02 显示坐标（与地图瓦片同系，进场恢复即用，无需再纠偏）。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.GeoLastLocationActor
import com.goodhub.goodtools.core.service.SettingsRepository

data class LastLocation(val lat: Double, val lng: Double)

class GeoLastLocationPort(
    private val repository: SettingsRepository,
    private val gateway: CommandGateway,
) {
    /** 读上次定位点；从未定位过返回 null（调用方保持占位中心并等刷新定位）。 */
    fun read(): LastLocation? {
        val raw = repository.read(SettingsKeys.geoLastLocation) ?: return null
        val parts = raw.split(",")
        if (parts.size != 2) return null
        val lat = parts[0].trim().toDoubleOrNull() ?: return null
        val lng = parts[1].trim().toDoubleOrNull() ?: return null
        return LastLocation(lat, lng)
    }

    /** 记住定位点（GCJ-02）。 */
    fun save(lat: Double, lng: Double) =
        gateway.dispatchUser(Command("user_geo_save_last_location", mapOf("lat" to lat, "lng" to lng)))

    companion object {
        /** 装配入口：Actor + Port 一并登记。 */
        fun bind(repository: SettingsRepository, gateway: CommandGateway, kv: com.goodhub.goodtools.core.mcp.SettingsKv) =
            GeoLastLocationActor(kv).also { it.register(gateway) }
    }
}

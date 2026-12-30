// 地理能力端口（依赖反转接缝，移植自 lib/mcp/geo_provider.dart）。
//
// 内核（MCP 工具面 / 业务编排）只依赖以下抽象接口，不直接碰 HttpClient、
// GPS 或磁力计；具体实现（真实高德 REST 调用、平台传感器）由上层注入，
// 保证无设备、无网络环境下可用 Mock 走通 100% 确定性单测。
//
// **JVM 同步化**（模块 #6/#7 同一裁决）：get/current/compass 返回 Future → 同步签名。
package com.goodhub.goodtools.core.mcp

/** 高德 Web 服务 HTTP 端口：内核经此发起高德 REST 请求，不直连网络。 */
interface GeoHttpProvider {
    /**
     * GET 高德 REST 资源；[path] 形如 `/v3/geocode/geo`，[query] 不含 `key`
     * （key 由实现从设置读取后注入）。解码失败或 key 缺失抛 [GeoHttpException]。
     */
    fun get(path: String, query: Map<String, String>): Map<String, Any?>
}

/** 地理 HTTP 异常（机器可读 code，引导 UI 弹配置卡）。 */
class GeoHttpException(
    /** 错误码，如 `ERR_AMAP_KEY_MISSING` / `ERR_AMAP_API`。 */
    val code: String,
    message: String,
) : Exception(message) {
    override fun toString(): String = "GeoHttpException($code): $message"
}

/**
 * 默认空实现：未注入真实源时抛 [GeoHttpException]（code=ERR_AMAP_KEY_MISSING），
 * 引导提示用户在设置中配置高德 Key。**fail-closed 而非兜底**。
 */
class NullGeoHttpProvider : GeoHttpProvider {
    override fun get(path: String, query: Map<String, String>): Map<String, Any?> =
        throw GeoHttpException("ERR_AMAP_KEY_MISSING", "高德 Web 服务 Key 未配置")
}

/** 设备当前定位读数。 */
data class LocationReading(
    val lat: Double,
    val lng: Double,
    /** 水平精度（米）。 */
    val accuracy: Double,
    /** 坐标系：`WGS84` | `GCJ02`。 */
    val coordSystem: String,
    /** Unix 毫秒时间戳。 */
    val timestamp: Long,
    /** 海拔（米），缺测为 null。 */
    val altitude: Double? = null,
)

/** 磁力计方位读数。 */
data class CompassReading(
    /** 航向角（0°~360°，正北为 0，顺时针）。 */
    val heading: Double,
    /** 精度（度），越小越准。 */
    val accuracy: Int,
)

/** 定位失败原因分级（ui-rewrite #9）：UI 分档文案的判定键，machine 可解析。 */
enum class LocationFailureReason {
    /** 未授予定位权限（应用层可自愈：授权页）。 */
    NO_PERMISSION,
    /** 系统定位开关关闭（快捷设置可自愈）。 */
    SWITCH_OFF,
    /** 有权限且开关开启，但取不到新鲜读数（超时/读数过旧/弱信号）。 */
    NO_FIX,
    /** 定位源不可用（服务缺失/客户端构造失败/未接线）。 */
    UNAVAILABLE,
}

/** 最近一次定位失败的分级与明细；明细为原始诊断（异常消息/错误码），仅供遥测。 */
data class LocationFailure(
    val reason: LocationFailureReason,
    val detail: String? = null,
)

/** 位置与传感器端口：GPS 当前坐标、磁力计航向，经平台实现注入。 */
interface LocationSensorProvider {
    /** 当前定位；无权限/无硬件返回 null（不抛）。 */
    fun current(): LocationReading?

    /** 最近一次 [current] 失败的分级原因；null = 上次成功或尚未调用。
     *  默认 null（既有实现免覆盖）；平台实现应记录，UI 据此分档提示（ui-rewrite #9）。 */
    fun lastFailure(): LocationFailure? = null

    /** 磁力计航向；无硬件返回 null（不抛）。 */
    fun compass(): CompassReading?

    /** 释放磁力计监听（与 [compass] 的惰性接线成对）：宿主页面离场时调用，
     *  防止常驻进程下旋转矢量传感器流式回调持续耗电。默认空实现（无接线的实现免覆盖）。 */
    fun releaseCompass() {}
}

/** 默认空实现：无传感器时返回 null（UI 展示授权引导卡，不闪退）。 */
class NullLocationSensorProvider : LocationSensorProvider {
    override fun current(): LocationReading? = null
    override fun compass(): CompassReading? = null
    override fun lastFailure(): LocationFailure? = LocationFailure(LocationFailureReason.UNAVAILABLE, "未注入定位源")
}

private val compassNames = listOf("正北", "东北", "正东", "东南", "正南", "西南", "正西", "西北")

/** 八方位判定（纯算法，无平台依赖）：航向角 → 中文方位名。
 *
 * 0°/360°=正北，顺时针每 45° 一档；归一化到 [0,360) 并偏移到中心档（正北居中）。
 */
fun compassDirection(heading: Double): String {
    val h = ((heading % 360) + 360) % 360
    val idx = ((h + 22.5) / 45).toInt() % 8
    return compassNames[idx]
}

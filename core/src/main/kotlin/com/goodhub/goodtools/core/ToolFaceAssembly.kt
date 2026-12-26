// 工具面装配收口（S7b，移植自 lib/tool_face_assembly.dart）：把各领域网关
// （`math_utility` / `geo` / `weather` / `system_pim`）收口为 1 个 McpToolFace，供
// **两条通道共用同一份装配**——HTTP 调试通道与 Binder 生产通道。
//
// 落点依据 standards §1：本文件是**装配件**（可跨域 import tools + service + mcp），
// 故 buildXxxTool() 不得在 controller 内收口。双通道共用同一工厂，避免
// 「HTTP 一套工具、Binder 另一套」的双写漂移。
//
// 配置与端口一律**懒读 / 可注入**：Key 与预设城市从 SettingsKv 读（装配是同步的，
// 读配置在请求发生时发生，顺带让用户改配置即时生效）；真实源缺位时走各端口的
// fail-closed 默认实现（NullXxx：返回机器码错误，不伪造数据——standards §1.2）。
//
// **JVM 同步化**（模块 #6/#7 同一裁决）：reader 闭包同步 `() -> String?`。
// 真实 HTTP 源（AmapHttpProvider / QWeatherProvider / IcsFeedProvider）随模块 #9
// 落地后经参数注入；缺省 Null 实现与 Dart 侧「未配 Key」路径同一 fail-closed 口径。
package com.goodhub.goodtools.core

import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CalendarMarkerStore
import com.goodhub.goodtools.core.calendar.CalendarMarkerWriter
import com.goodhub.goodtools.core.calendar.HolidayProvider
import com.goodhub.goodtools.core.calendar.IcsHolidayProvider
import com.goodhub.goodtools.core.calendar.NullCalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CompositeCalendarProvider
import com.goodhub.goodtools.core.calendar.SystemCalendarPort
import com.goodhub.goodtools.core.ics.piiMaskEnabledBy
import com.goodhub.goodtools.core.mcp.CategoryToolFace
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.mcp.McpToolFace
import com.goodhub.goodtools.core.mcp.NullGeoHttpProvider
import com.goodhub.goodtools.core.mcp.NullLocationSensorProvider
import com.goodhub.goodtools.core.mcp.NullWeatherProvider
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.mcp.WeatherProvider
import com.goodhub.goodtools.core.service.GeoMarkerActors
import com.goodhub.goodtools.core.service.GeoMarkerStore
import com.goodhub.goodtools.core.service.GeoMarkerWriter
import com.goodhub.goodtools.core.service.GeoTrackActors
import com.goodhub.goodtools.core.service.GeoTrackStore
import com.goodhub.goodtools.core.service.GeoTrackWriter
import com.goodhub.goodtools.core.service.KvGeoTrackStore
import com.goodhub.goodtools.core.service.InMemoryMarkerStore
import com.goodhub.goodtools.core.service.KvGeoMarkerStore
import com.goodhub.goodtools.core.service.FavoritePlaceStore
import com.goodhub.goodtools.core.service.InMemoryGeoMarkerStore
import com.goodhub.goodtools.core.service.migrateFavoritesInto
import com.goodhub.goodtools.core.service.registerCalendarActors
import com.goodhub.goodtools.core.tools.buildGeoTool
import com.goodhub.goodtools.core.tools.buildMathTool
import com.goodhub.goodtools.core.tools.buildSystemPimTool
import com.goodhub.goodtools.core.tools.buildWeatherTool

/** app_settings 内部键：高德 Web 服务 Key（经 KV 懒读，非构造期读死）。 */
const val K_AMAP_WEB_KEY = SettingsKeys.amapWebKey

/** app_settings 内部键：高德静态图数字签名密钥（可选，防 `INVALID_USER_SCODE`）。 */
const val K_AMAP_SECRET = SettingsKeys.amapSecret

/** 装配本 app 的 MCP 工具面：[kv] 供各后端 Key 懒读；[sensor]/[http]/[weather]/
 * [markers]/[feeds]/[holidays] 可注入桩（单测）；[gateway] 为写门禁端口（缺省新建
 * —— W 档工具需要，调用方也可传入既有网关复用）。
 *
 * **能力面（4 域 47 action，与 docs/project/contract-freeze.md 矩阵闭环）**：
 * `math_utility`(4) / `geo`(26) / `weather`(2) / `system_pim`(15，含 5 个 W 档)。
 * 前三者全 R 档；system_pim 的 W 档由本工厂登记 Actor 后经网关派发。
 * （2026-12-25 淘汰：weather_indices / weather_astronomy / weather_minutely——AI 低频不依赖。）
 *
 * **fail-closed 缺省链**：未注入 [sensor] → 定位类动作返 PERMISSION_DENIED（不伪造
 * 坐标）；未注入 [http]/[weather] → 返 ERR_AMAP_KEY_MISSING / ERR_WEATHER_KEY_MISSING；
 * 未注入 [feeds] → 日历查询返 ERR_CALENDAR_SOURCE_UNAVAILABLE。
 */
fun buildDefaultToolFace(
    kv: SettingsKv,
    sensor: LocationSensorProvider? = null,
    http: GeoHttpProvider? = null,
    weather: WeatherProvider? = null,
    markers: CalendarMarkerStore? = null,
    systemCalendar: SystemCalendarPort? = null,
    feeds: CalendarFeedProvider? = null,
    holidays: HolidayProvider? = null,
    gateway: CommandGateway? = null,
    /** 本机注入的默认高德 Web Key（仓库零明文）：KV 未显式配置时回落；null 保持 fail-closed。 */
    webKeyFallback: String? = null,
    /** 地图标记存储（trip-plan S1）：缺省 InMemory（进程内即失）。 */
    geoMarkers: GeoMarkerStore? = null,
    /** 轨迹存储（geo S2）：缺省 KV 持久化。 */
    geoTracks: GeoTrackStore? = null,
    /** 收藏源（trip-plan S1 迁移）：注入即执行一次幂等收藏→标记迁移；null 跳过。 */
    geoFavorites: FavoritePlaceStore? = null,

): McpToolFace {
    // 定位缺省走 Null 实现——它是 **fail-closed** 而非兜底：未注入时 `geo_current` /
    // `geo_compass` 返回 PERMISSION_DENIED 机器码并引导用户授权，不返回伪造坐标；
    // 天气回退链第 4 级同样止步于此，最终回 ERR_LOCATION_UNAVAILABLE。
    val sensors = sensor ?: NullLocationSensorProvider()
    val amap = http ?: NullGeoHttpProvider()
    val wx = weather ?: NullWeatherProvider()

    // 日历域：真实源（ICS 订阅 + 系统日历 + 标记存储）+ 写门禁 Actor 登记。
    // InMemoryMarkerStore 同时实现读端口与写端口，故可直接喂给两侧。
    // ICS 与系统日历经 CompositeCalendarProvider 合并（query 出 warnings）。
    // 真实 ICS HTTP 源（IcsFeedProvider）随模块 #9 注入；缺省 fail-closed 空源。
    val writeGateway = gateway ?: CommandGateway()

    // 地图标记（trip-plan S1）：KV 持久化存储 + W 档 Actor 登记 + 收藏幂等迁移。
    // 迁移幂等（源收藏 id 映射表），重入跳过已完成条目；收藏注入缺位时跳过迁移。
    val geoMarkerStore = geoMarkers ?: KvGeoMarkerStore(kv)
    val geoMarkerWriter = geoMarkerStore as GeoMarkerWriter
    val geoMarkerActors = GeoMarkerActors(geoMarkerStore, geoMarkerWriter)
    geoMarkerActors.register(writeGateway)
    if (geoFavorites != null && geoMarkerStore is KvGeoMarkerStore) {
        migrateFavoritesInto(geoMarkerStore, kv, geoFavorites.list())
    }
    // 轨迹（geo S2）：KV 持久化 + W 档 Actor 登记（状态机与落库在 core；采集服务在 :app）。
    val geoTrackStore = geoTracks ?: KvGeoTrackStore(kv)
    val geoTrackActors = GeoTrackActors(
        geoTrackStore, geoTrackStore as GeoTrackWriter, geoMarkerStore, geoMarkerWriter,
    )
    geoTrackActors.register(writeGateway)

    val markerStore = markers ?: InMemoryMarkerStore()
    val markerWriter = markers as? CalendarMarkerWriter
        ?: markerStore as CalendarMarkerWriter
    val ics = feeds ?: CompositeCalendarProvider(
        NullCalendarFeedProvider(),
        system = systemCalendar,
        // U12a：脱敏开关态（privacy_mask_pii）经 KV 懒读注入两路合并源——
        // 两条通道读同一份进程级设置，行为同源。
        maskPiiEnabled = { piiMaskEnabledBy(kv.settingsGet(SettingsKeys.privacyMaskPii)) },
    )
    registerCalendarActors(
        writeGateway,
        kv = kv,
        markers = markerWriter,
        feeds = ics,
    )

    // 节假日来源：优先用注入的 ICS 驱动源；未注入则内部 new 并预热。失败回落空表
    // （fail-closed，不编造官方放假/补班）。已注入时由调用方负责预热。
    val effectiveHolidays = holidays ?: IcsHolidayProvider(ics)
    if (holidays == null) {
        // 仅当未注入时预热内部实例；异常由 warm 内部 [DEGRADE] 处理，不向上抛。
        (effectiveHolidays as IcsHolidayProvider).warm()
    }

    return CategoryToolFace(
        listOf(
            buildMathTool(),
            buildGeoTool(
                sensors,
                amap,
                webKeyReader = {
                    kv.settingsGet(K_AMAP_WEB_KEY)?.takeIf { it.isNotBlank() } ?: webKeyFallback
                },
                secretReader = { kv.settingsGet(K_AMAP_SECRET) },
                writeGateway = writeGateway,
                markerStore = geoMarkerStore,
                trackActors = geoTrackActors,
            ),
            buildWeatherTool(wx),
            buildSystemPimTool(
                writeGateway,
                markers = markerStore,
                feeds = ics,
                holidays = effectiveHolidays,
            ),
        ),
    )
}

/** 日历 W 档命令（供宿主/UI 层引用命令名；门禁以 action 名查找）。 */
val CALENDAR_WRITE_ACTIONS: Set<String> = setOf(
    "calendar_subscribe",
    "calendar_unsubscribe",
    "calendar_refresh",
    "calendar_marker_add",
    "calendar_marker_delete",
)

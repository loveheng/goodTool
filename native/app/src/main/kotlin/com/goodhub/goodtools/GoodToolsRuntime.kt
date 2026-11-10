// :app 单点装配（对齐 lib/tool_face_assembly.dart 的「双通道共用一份装配」纪律）。
// HTTP 调试通道经 McpController 启 HttpTransport；Binder 生产通道经 McpBinderService
// 直连同一 toolFace，零 FlutterEngine / DartExecutor / MethodChannel。
package com.goodhub.goodtools

import android.content.Context
import com.goodhub.goodtools.core.K_AMAP_SECRET
import com.goodhub.goodtools.core.K_AMAP_WEB_KEY
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.buildDefaultToolFace
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CompositeCalendarProvider
import com.goodhub.goodtools.core.calendar.IcsFeedProvider
import com.goodhub.goodtools.core.calendar.IcsHolidayProvider
import com.goodhub.goodtools.core.calendar.SystemCalendarPort
import com.goodhub.goodtools.core.geo.AmapHttpProvider
import com.goodhub.goodtools.core.ics.piiMaskEnabledBy
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.mcp.McpController
import com.goodhub.goodtools.core.mcp.McpServer
import com.goodhub.goodtools.core.mcp.McpToolFace
import com.goodhub.goodtools.core.mcp.QWeatherProvider
import com.goodhub.goodtools.core.mcp.SecretAwareKv
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.WeatherProvider
import com.goodhub.goodtools.core.ports.CalculatorPort
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.GeoPort
import com.goodhub.goodtools.core.ports.WeatherPort
import com.goodhub.goodtools.core.service.GeoFavoriteActors
import com.goodhub.goodtools.core.service.GeoLastLocationActor
import com.goodhub.goodtools.core.service.KvFavoritePlaceStore
import com.goodhub.goodtools.core.service.KvMarkerStore
import com.goodhub.goodtools.core.service.KvWeatherCityStore
import com.goodhub.goodtools.core.service.SettingsActors
import com.goodhub.goodtools.core.service.SettingsRepository
import com.goodhub.goodtools.core.service.WeatherCityActors

class GoodToolsRuntime(private val context: Context) {

    /** 普通设置走 SharedPreferences，凭证键经 SecretAwareKv 分流到 Android Keystore。 */
    val kv: SettingsKv = SecretAwareKv(
        plain = AndroidSettingsKv(context),
        secrets = KeystoreSecretStore(context),
    )

    /** 唯一写入口：AI 侧注册表与用户侧注册表物理分离，同一实例供全 app 共用。 */
    val gateway: CommandGateway = CommandGateway()

    /** 设置读聚合层（R5）：UI 不直连 KV。 */
    val settingsRepository: SettingsRepository = SettingsRepository(kv)

    /** 设置页唯一写面（R1）：组装用户命令交 dispatchUser。 */
    val settingsPort: SettingsPort by lazy { SettingsPort(gateway, settingsRepository) }

    /** 计算器子页类型化读端口：纯内核投影，UI 不消费 MCP 文本信封。 */
    val calculatorPort: CalculatorPort by lazy { CalculatorPort() }

    /** 日历子页离线信息层：内置 2026 法定节假日表，零权限依赖。 */
    val calendarPort: CalendarPort by lazy { CalendarPort() }

    /** 定位平台源单点实例：MCP geo 工具面与天气回退链共用。 */
    val locationSensor: LocationSensorProvider by lazy { AndroidLocationSensor(context) }

    /** 系统日历平台源单点实例：注入日历合并源，缺权限 fail-closed 出 warnings。 */
    val systemCalendar: SystemCalendarPort by lazy { AndroidSystemCalendarPort(context) }

    /** 高德 REST 单点实例：MCP geo 工具面与地图页 LBS 共用（人机同源）。 */
    val amapHttp: GeoHttpProvider by lazy {
        AmapHttpProvider(keyReader = { kv.settingsGet(K_AMAP_WEB_KEY) })
    }

    /** 地图页静态图端口：Key / Secret 懒读，缺 Key fail-closed 出机器码。 */
    val geoMapPort: GeoMapPort by lazy {
        GeoMapPort(
            readKey = { kv.settingsGet(K_AMAP_WEB_KEY) },
            readSecret = { kv.settingsGet(K_AMAP_SECRET) },
        )
    }

    /** 地图页 LBS 端口：与 MCP 工具面共用同一份高德 REST 源。 */
    val geoLbsPort: GeoLbsPort by lazy { GeoLbsPort(amapHttp) }

    /** 纯内核坐标端口（纠偏 / 测距），零出网。 */
    val geoPort: GeoPort by lazy { GeoPort() }

    /** 日历合并源单点实例：MCP 工具面、节假日预热与当日快照共用。 */
    val calendarFeeds: CalendarFeedProvider by lazy {
        CompositeCalendarProvider(
            ics = IcsFeedProvider(kv = kv),
            system = systemCalendar,
            maskPiiEnabled = { piiMaskEnabledBy(kv.settingsGet(SettingsKeys.privacyMaskPii)) },
        )
    }

    /** 重要标记持久化（写仅由用户侧 Actor 持有；本实例供工具面与快照只读）。 */
    val calendarMarkerStore: KvMarkerStore by lazy { KvMarkerStore(kv) }

    /** 当日快照类型化端口：消费同一份 feeds 与 markers，避免双源漂移。 */
    val calendarSnapshotPort: CalendarSnapshotPort by lazy {
        CalendarSnapshotPort(calendarFeeds, calendarMarkerStore)
    }

    /** 天气真实源单点实例：MCP 工具面与天气子页共用，TTL 缓存与频控不分裂。 */
    val weatherProvider: WeatherProvider by lazy {
        QWeatherProvider(kv = kv, sensor = locationSensor)
    }

    /** 天气子页类型化读端口（:core projections）。 */
    val weatherPort: WeatherPort by lazy { WeatherPort(weatherProvider) }

    /** 城市列表持久化（同时实现读写端口，写仅由用户侧 Actor 持有）。 */
    val weatherCityStore: KvWeatherCityStore by lazy { KvWeatherCityStore(kv) }

    /** 城市增删唯一写面：经 dispatchUser，写后回最新列表。 */
    val weatherCityPort: WeatherCityPort by lazy { WeatherCityPort(weatherCityStore, gateway) }

    /** 两条通道共用的唯一工具面实例。 */
    val toolFace: McpToolFace by lazy { buildToolFace() }

    /** HTTP 调试通道：token/开关持久化 + 回环监听 + 前台保活宿主注入。 */
    val controller: McpController by lazy {
        McpController(
            kv = kv,
            toolFaceFactory = { toolFace },
            foregroundStarter = { McpForegroundService.start(context) },
        )
    }

    /** Binder 通道零鉴权（同 signature 权限护门，对齐 mcp_binder_entrypoint.dart），
     *  不启 HTTP、不拉前台服务——随宿主调起，仅持 MCP 内核。 */
    val binderServer: McpServer by lazy {
        McpServer(toolFace = toolFace, tokenProvider = { null })
    }

    init {
        // 用户侧命令族统一登记到同一 gateway：设置 / 收藏 / 天气城市 / 上次定位点。
        // 日历 W 档由 buildDefaultToolFace 内的 registerCalendarActors 登记（同一实例）。
        SettingsActors(settingsRepository).register(gateway)
        val favorites = KvFavoritePlaceStore(kv)
        GeoFavoriteActors(favorites, favorites).register(gateway)
        val cities = weatherCityStore
        WeatherCityActors(cities, cities).register(gateway)
        GeoLastLocationActor(kv).register(gateway)
    }

    /** 仅由前台 Activity 调用：恢复上次 HTTP 服务开关（Binder 通道不需要本控）。 */
    fun restoreIfNeeded() {
        controller.restoreIfNeeded()
    }

    private fun buildToolFace(): McpToolFace {
        val holidays = IcsHolidayProvider(calendarFeeds).also { it.warm() }
        return buildDefaultToolFace(
            kv = kv,
            sensor = locationSensor,
            http = amapHttp,
            weather = weatherProvider,
            feeds = calendarFeeds,
            holidays = holidays,
            markers = calendarMarkerStore,
            gateway = gateway,
        )
    }
}

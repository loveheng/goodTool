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
import com.goodhub.goodtools.core.calendar.CnHolidayProvider
import com.goodhub.goodtools.core.calendar.CompositeHolidayProvider
import com.goodhub.goodtools.core.calendar.HolidayProvider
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
import com.goodhub.goodtools.core.ports.BinderStatusPort
import com.goodhub.goodtools.core.ports.InMemoryBinderStatusPort
import com.goodhub.goodtools.core.ports.CalculatorPort
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.GeoPort
import com.goodhub.goodtools.core.ports.OfflineMapPort
import com.goodhub.goodtools.core.ports.WeatherPort
import com.goodhub.goodtools.core.service.GeoFavoriteActors
import com.goodhub.goodtools.core.service.GeoLastLocationActor
import com.goodhub.goodtools.core.service.GeoMeasureActors
import com.goodhub.goodtools.core.service.GeoSketchActors
import com.goodhub.goodtools.core.service.KvGeoSketchStore
import com.goodhub.goodtools.core.service.KvFavoritePlaceStore
import com.goodhub.goodtools.core.service.KvGeoMarkerStore
import com.goodhub.goodtools.core.service.KvGeoMeasureStore
import com.goodhub.goodtools.core.service.KvGeoTrackStore
import com.goodhub.goodtools.core.service.KvMarkerStore
import com.goodhub.goodtools.core.service.KvWeatherCityStore
import com.goodhub.goodtools.core.service.SettingsActors
import com.goodhub.goodtools.core.service.SettingsRepository
import com.goodhub.goodtools.core.service.WeatherCityActors
import com.goodhub.goodtools.core.service.registerCalendarUserActors
import com.goodhub.goodtools.core.update.RemoteConfigStore
import com.goodhub.goodtools.core.update.UpdateService
import java.io.File

class GoodToolsRuntime(private val context: Context) {

    /** 普通设置走 SharedPreferences，凭证键经 SecretAwareKv 分流到 Android Keystore。 */
    val kv: SettingsKv = SecretAwareKv(
        plain = AndroidSettingsKv(context),
        secrets = KeystoreSecretStore(context),
    )

    /** 唯一写入口：AI 侧注册表与用户侧注册表物理分离，同一实例供全 app 共用。 */
    val gateway: CommandGateway = CommandGateway()

    /** 本机默认配置回落层：设置页显式写入优先，未配置回落 BuildConfig
     *  （native/local.properties 注入，仓库零明文）。接口委托保证 settingsSet
     *  仍落原 KV、写路径契约不变；读侧让设置页快照与运行时同源，避免
     *  「界面说未配置、实际已生效」的双口径。 */
    private val defaultedKv: SettingsKv = object : SettingsKv by kv {
        override fun settingsGet(key: String): String? {
            val configured = kv.settingsGet(key)
            if (!configured.isNullOrBlank()) return configured
            val fallback = when (key) {
                SettingsKeys.amapWebKey -> BuildConfig.AMAP_DEFAULT_KEY
                SettingsKeys.qweatherKey -> BuildConfig.QWEATHER_DEFAULT_KEY
                SettingsKeys.qweatherHost -> BuildConfig.QWEATHER_DEFAULT_HOST
                // 项目 ID 预留：当前 :core 认证链只消费 Key + Host（JWT 认证才需要）。
                "qweather_project_id" -> BuildConfig.QWEATHER_DEFAULT_PROJECT_ID
                else -> ""
            }
            return fallback.takeIf { it.isNotBlank() }
        }
    }

    /** 设置读聚合层（R5）：UI 不直连 KV；经回落层保证快照与运行时同源。 */
    val settingsRepository: SettingsRepository = SettingsRepository(defaultedKv)

    /** 设置页唯一写面（R1）：组装用户命令交 dispatchUser。 */
    val settingsPort: SettingsPort by lazy { SettingsPort(gateway, settingsRepository, calendarFeeds) }

    /** 计算器子页类型化读端口：纯内核投影，UI 不消费 MCP 文本信封。 */
    val calculatorPort: CalculatorPort by lazy { CalculatorPort() }

    /** 日历子页离线信息层：节假日经组合源单点注入（ICS 优先、内置表回落），零权限依赖。 */
    val calendarPort: CalendarPort by lazy { CalendarPort(holidaysComposite()) }

    /** 定位平台源单点：FusedLocation 主源 + 高德定位兜底双轨（无 GMS 国产设备覆盖）；MCP geo 工具面与天气回退链共用。 */
    val locationSensor: LocationSensorProvider by lazy {
        FallbackLocationSensor(AndroidLocationSensor(context), AmapLocationSensor(context))
    }

    /** 系统日历平台源单点实例：注入日历合并源，缺权限 fail-closed 出 warnings。 */
    val systemCalendar: SystemCalendarPort by lazy { AndroidSystemCalendarPort(context) }

    /** 高德 Key 单点懒读：设置页显式配置优先，未配置回落构建期注入的本机默认 Key。
     *  默认值来自 BuildConfig（native/local.properties 注入，仓库零明文）；空串表示
     *  未提供，保持「缺 Key fail-closed」既有口径，不做静默兜底。 */
    private fun amapKey(): String? = kv.settingsGet(K_AMAP_WEB_KEY)?.takeIf { it.isNotBlank() }
        ?: BuildConfig.AMAP_DEFAULT_KEY.takeIf { it.isNotBlank() }

    /** 高德 REST 单点实例：MCP geo 工具面与地图页 LBS 共用（人机同源）。 */
    val amapHttp: GeoHttpProvider by lazy {
        AmapHttpProvider(keyReader = { amapKey() })
    }

    /** 地图页静态图端口：Key / Secret 懒读，缺 Key fail-closed 出机器码。 */
    val geoMapPort: GeoMapPort by lazy {
        GeoMapPort(
            readKey = { amapKey() },
            readSecret = { kv.settingsGet(K_AMAP_SECRET) },
        )
    }

    /** 地图页 LBS 端口：原生 AMapSearch 优先（Native Key 鉴权），异常回落 REST（Web Key）双轨。 */
    val geoLbsPort: GeoLbsPort by lazy { AmapLbsPort(context, amapHttp) }

    /** 纯内核坐标端口（纠偏 / 测距），零出网。 */
    val geoPort: GeoPort by lazy { GeoPort() }

    /** 收藏地点持久化：UI 只读与用户侧 Actor 写共用同一实例，避免双源漂移。 */
    val favoriteStore: KvFavoritePlaceStore by lazy { KvFavoritePlaceStore(kv) }

    /** 收藏地点类型化端口：增删经 dispatchUser，写后回最新列表。 */
    val geoFavoritePort: GeoFavoritePort by lazy { GeoFavoritePort(favoriteStore, gateway) }

    /** 测距结果持久化（多层同显）：UI 只读与 Actor 写共用同一实例。 */
    val geoMeasureStore: KvGeoMeasureStore by lazy { KvGeoMeasureStore(kv) }
    val geoMeasurePort: GeoMeasurePort by lazy { GeoMeasurePort(geoMeasureStore, gateway) }

    /** 离线地图端口（自由标注 P2）：包装 AMap OfflineMapManager，供图层面板下载/删除管理。 */
    val offlineMapPort: OfflineMapPort by lazy { AmapOfflineMapPort(context) }

    /** 徒手画线持久化（自由标注③）：UI 只读与网关 Actor 写共用同一实例，避免双源漂移。 */
    val geoSketchStore: KvGeoSketchStore by lazy { KvGeoSketchStore(kv) }
    val geoSketchPort: GeoSketchPort by lazy { GeoSketchPort(geoSketchStore, gateway) }

    /** 地图标记持久化（trip-plan S2）：UI 只读与网关 Actor 写共用同一实例，避免双源漂移。 */
    val geoMarkerStore: KvGeoMarkerStore by lazy { KvGeoMarkerStore(kv) }

    /** 地图标记类型化端口：CRUD 经 dispatchUser（marker/group 命令族），写后回最新快照。 */
    val geoMarkerPort: GeoMarkerPort by lazy { GeoMarkerPort(geoMarkerStore, gateway) }

    /** 轨迹类型化端口（geo S2）：track 命令族经 dispatchUser，start 成功拉起前台采集服务。 */
    val geoTrackPort: GeoTrackPort by lazy { GeoTrackPort(geoTrackStore, gateway) { TrackRecordingService.start(context) } }

    /** 轨迹持久化（geo S2）：采集服务增量落盘与网关 Actor 写共用同一实例，避免双源漂移。 */
    val geoTrackStore: KvGeoTrackStore by lazy { KvGeoTrackStore(kv) }

    /** 计算器草稿类型化端口：读经 Repository（R5），写经 dispatchUser（R1）。 */
    val draftPort: DraftPort by lazy { DraftPort(settingsRepository, gateway) }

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
        QWeatherProvider(kv = defaultedKv, sensor = locationSensor)
    }

    /** 天气子页类型化读端口（:core projections）。 */
    val weatherPort: WeatherPort by lazy { WeatherPort(weatherProvider) }

    /** 城市列表持久化（同时实现读写端口，写仅由用户侧 Actor 持有）。 */
    val weatherCityStore: KvWeatherCityStore by lazy { KvWeatherCityStore(kv) }

    /** 城市增删唯一写面：经 dispatchUser，写后回最新列表。 */
    val weatherCityPort: WeatherCityPort by lazy { WeatherCityPort(weatherCityStore, gateway) }

    /** 两条通道共用的唯一工具面实例。 */
    val toolFace: McpToolFace by lazy { buildToolFace() }

    /** R2 自更新服务：源 = 用户显式配置优先、BuildConfig.UPDATE_SOURCE_URL 回落（可空）。 */
    val updateService: UpdateService by lazy {
        UpdateService(kv, defaultSourceUrl = BuildConfig.UPDATE_SOURCE_URL)
    }

    /** 更新包落盘目录（下载/安装/远程配置缓存共用）。 */
    val updateDir: File by lazy { File(context.filesDir, "updates").apply { mkdirs() } }

    /** 远程配置热更缓存：启动读缓存，检查更新成功后写回。 */
    val remoteConfigStore: RemoteConfigStore by lazy {
        RemoteConfigStore().also { it.load(updateDir) }
    }

    /** 系统安装器会话通道（「安装未知应用」授权前置，运行时引导）。 */
    val updateInstaller: UpdateInstaller by lazy { UpdateInstaller(context) }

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

    /** Binder 通道连接状态单点：McpBinderService 写（onBind/onUnbind/onDestroy），调试页读。 */
    val binderStatus: BinderStatusPort by lazy { InMemoryBinderStatusPort() }

    init {
        // 用户侧命令族统一登记到同一 gateway：设置 / 收藏 / 天气城市 / 上次定位点。
        // 日历 W 档由 buildDefaultToolFace 内的 registerCalendarActors 登记（同一实例）。
        SettingsActors(settingsRepository).register(gateway)
        GeoFavoriteActors(favoriteStore, favoriteStore).register(gateway)
        GeoMeasureActors(geoMeasureStore).register(gateway)
        GeoSketchActors(geoSketchStore).register(gateway)
        val cities = weatherCityStore
        WeatherCityActors(cities, cities).register(gateway)
        GeoLastLocationActor(kv).register(gateway)
        // S1 ICS 订阅源卡写面：订阅/退订/刷新走用户侧注册表（AI 不可触达，信任模型）。
        registerCalendarUserActors(gateway, kv = kv, feeds = calendarFeeds)
    }

    /** 仅由前台 Activity 调用：恢复上次 HTTP 服务开关（Binder 通道不需要本控）。 */
    fun restoreIfNeeded() {
        // 预热工具面（trip-plan 弹框化录入修复）：marker/trip 的用户侧命令注册随
        // buildToolFace 发生，必须早于任何 UI 写路径（弹框/面板 dispatchUser），
        // 否则 USER_COMMAND_NOT_REGISTERED（2026-12-22 模拟器自动化复现）。
        toolFace
        controller.restoreIfNeeded()
    }

    /** 节假日组合源单点：ICS 订阅优先、内置 2026 表回落，月格与 MCP 工具面共用。 */
    private fun holidaysComposite(): HolidayProvider =
        CompositeHolidayProvider(IcsHolidayProvider(calendarFeeds).also { it.warm() }, CnHolidayProvider.cnHolidayBundled)

    private fun buildToolFace(): McpToolFace {
        return buildDefaultToolFace(
            kv = kv,
            sensor = locationSensor,
            http = amapHttp,
            weather = weatherProvider,
            feeds = calendarFeeds,
            holidays = holidaysComposite(),
            markers = calendarMarkerStore,
            gateway = gateway,
            webKeyFallback = BuildConfig.AMAP_DEFAULT_KEY.takeIf { it.isNotBlank() },
            geoMarkers = geoMarkerStore,
            geoFavorites = favoriteStore,
        )
    }
}

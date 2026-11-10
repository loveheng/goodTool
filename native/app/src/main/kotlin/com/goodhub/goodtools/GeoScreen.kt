// 地图子页：静态图画布 + 顶部状态胶囊 + 右侧浮动控件 + 底部分段面板。
// 对齐 lib/ui/geo_page.dart 的信息架构（搜索 / 路线 / 测距 / 纠偏）；
// 瓦片交互画布待高德 Native Key 到位后接入，当前以 REST 静态图承载。
// 静态图 URL 与 LBS 均走 :core 类型化端口，与 MCP geo 工具面共用同一份 AmapHttpProvider。
package com.goodhub.goodtools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.ports.CitySearchView
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.GeoPort
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoStaticMapView
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView
import com.goodhub.goodtools.core.ports.RouteView
import com.goodhub.goodtools.core.ports.WeatherCityOptionView
import com.goodhub.goodtools.core.ports.WeatherPort
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "GeoScreen"
private val PANEL_TABS = listOf(
    "搜索" to "search",
    "路线" to "route",
    "收藏" to "favorite",
    "测距" to "measure",
    "天气" to "weather",
    "纠偏" to "convert",
)

private fun loadBitmap(url: String): Bitmap? {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 8_000
    conn.readTimeout = 8_000
    return try {
        conn.connect()
        conn.inputStream.use { BitmapFactory.decodeStream(it) }
    } finally {
        conn.disconnect()
    }
}

@Composable
fun GeoScreen(
    geoMapPort: GeoMapPort,
    geoLbsPort: GeoLbsPort,
    geoPort: GeoPort,
    locationSensor: LocationSensorProvider,
    favoritePort: GeoFavoritePort,
    weatherPort: WeatherPort,
    weatherCityPort: WeatherCityPort,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onMessage: (String) -> Unit = {},
) {
    val main = remember { Handler(Looper.getMainLooper()) }
    val nav = LocalShellNav.current
    var query by remember { mutableStateOf("") }
    var searchView by remember { mutableStateOf<GeoSearchView?>(null) }
    var searching by remember { mutableStateOf(false) }
    var lat by remember { mutableStateOf("39.9042") }
    var lng by remember { mutableStateOf("116.4074") }
    var zoom by remember { mutableIntStateOf(14) }
    var mapView by remember { mutableStateOf<GeoStaticMapView?>(null) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var loadingMap by remember { mutableStateOf(false) }
    var convertView by remember { mutableStateOf<GeoView?>(null) }
    var routeView by remember { mutableStateOf<RouteView?>(null) }
    var routeLoading by remember { mutableStateOf(false) }
    var routeMode by remember { mutableStateOf("driving") }
    var routeCity by remember { mutableStateOf("") }
    var measureView by remember { mutableStateOf<GeoView?>(null) }
    var origin by remember { mutableStateOf<PlaceView?>(null) }
    var destination by remember { mutableStateOf<PlaceView?>(null) }
    var tab by remember { mutableStateOf("search") }
    var notice by remember { mutableStateOf<String?>(null) }
    var favorites by remember { mutableStateOf(favoritePort.list()) }
    var favoriteNotice by remember { mutableStateOf<String?>(null) }
    var cityLookup by remember { mutableStateOf<CitySearchView?>(null) }
    var cityLookupLoading by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }

    fun refreshMap(latValue: Double, lngValue: Double, zoomValue: Int = zoom) {
        loadingMap = true
        Thread {
            // 异常转类型化失败视图并留日志，fail-visible 非静默降级。
            val view = try {
                geoMapPort.staticMapUrl(latValue, lngValue, zoom = zoomValue, label = "选点")
            } catch (e: Exception) {
                Log.w(TAG, "静态图 URL 构建异常: ${e.message}")
                GeoStaticMapView(ok = false, errorCode = "ERR_GEO_STATIC_MAP", message = e.message)
            }
            val bitmap = if (view.ok && view.url != null) {
                try {
                    loadBitmap(view.url!!)
                } catch (e: Exception) {
                    Log.w(TAG, "静态图下载失败: ${e.message}")
                    null
                }
            } else {
                null
            }
            main.post {
                mapView = view
                image = bitmap?.asImageBitmap()
                loadingMap = false
            }
        }.start()
    }

    fun runSearch(keywords: String) {
        searching = true
        Thread {
            val view = try {
                geoLbsPort.searchPlaces(keywords)
            } catch (e: Exception) {
                Log.w(TAG, "LBS 搜索异常: ${e.message}")
                GeoSearchView(ok = false, errorCode = "ERR_GEO_SEARCH", message = e.message)
            }
            main.post {
                searchView = view
                searching = false
            }
        }.start()
    }

    fun coordinates(): Pair<Double, Double>? {
        val latValue = lat.toDoubleOrNull()
        val lngValue = lng.toDoubleOrNull()
        if (latValue == null || lngValue == null) {
            notice = "请输入合法经纬度"
            return null
        }
        notice = null
        return latValue to lngValue
    }

    fun pick(place: PlaceView) {
        lat = place.lat.toString()
        lng = place.lng.toString()
        refreshMap(place.lat, place.lng)
    }

    fun planRoute() {
        val from = origin
        val to = destination
        if (from == null || to == null) {
            notice = "请先在搜索结果中设置起点与终点"
            return
        }
        routeLoading = true
        Thread {
            val view = try {
                geoLbsPort.route(
                    from = GeoPoint(from.lat, from.lng),
                    to = GeoPoint(to.lat, to.lng),
                    mode = routeMode,
                    city = routeCity.takeIf { it.isNotBlank() },
                )
            } catch (e: Exception) {
                Log.w(TAG, "路线规划异常: ${e.message}")
                RouteView(ok = false, errorCode = "ERR_GEO_ROUTE", message = e.message)
            }
            main.post {
                routeView = view
                routeLoading = false
            }
        }.start()
    }

    fun measure() {
        val from = origin
        val to = destination
        if (from == null || to == null) {
            notice = "请先设置两个测距点"
            return
        }
        measureView = geoPort.distance(from.lat, from.lng, to.lat, to.lng)
    }

    fun applyFavorite(result: FavoriteWriteResult) {
        favorites = result.places
        favoriteNotice = if (result.ok) {
            "收藏已更新"
        } else {
            "${result.errorCode ?: "WRITE_FAILED"}：${result.message ?: "写入失败"}"
        }
    }

    fun writeFavorite(block: () -> FavoriteWriteResult) {
        Thread {
            // 异常转类型化失败结果并留日志，fail-visible 非静默降级。
            val result = try {
                block()
            } catch (e: Exception) {
                Log.w(TAG, "收藏写异常: ${e.message}")
                FavoriteWriteResult(false, favoritePort.list(), "WRITE_EXCEPTION", e.message)
            }
            main.post { applyFavorite(result) }
        }.start()
    }

    fun locateMe() {
        locating = true
        Thread {
            val reading = try {
                locationSensor.current()
            } catch (e: Exception) {
                Log.w(TAG, "定位读取异常: ${e.message}")
                null
            }
            main.post {
                locating = false
                if (reading == null) {
                    notice = "定位不可用（检查位置权限与系统定位开关）"
                } else {
                    lat = reading.lat.toString()
                    lng = reading.lng.toString()
                    notice = "已定位 ${reading.lat}, ${reading.lng}（${reading.coordSystem}）"
                    refreshMap(reading.lat, reading.lng)
                }
            }
        }.start()
    }

    fun lookupCity(latValue: Double, lngValue: Double) {
        cityLookupLoading = true
        Thread {
            val result = try {
                weatherPort.lookupCityByCoords(latValue, lngValue)
            } catch (e: Exception) {
                Log.w(TAG, "坐标反查城市异常: ${e.message}")
                CitySearchView(ok = false, errorCode = "CITY_LOOKUP_EXCEPTION", message = e.message)
            }
            main.post {
                cityLookup = result
                cityLookupLoading = false
            }
        }.start()
    }

    fun addLookedUpCity(option: WeatherCityOptionView) {
        Thread {
            val result = weatherCityPort.add(option.name, option.lat, option.lng, option.locationId)
            main.post {
                onMessage(
                    if (result.ok) {
                        "已添加「${option.name}」到天气城市"
                    } else {
                        "${result.errorCode ?: "WRITE_FAILED"}：${result.message ?: "添加失败"}"
                    },
                )
            }
        }.start()
    }

    val statusText = when {
        searching -> "搜索中…"
        loadingMap -> "静态图加载中…"
        locating -> "定位中…"
        notice != null -> notice ?: ""
        else -> "地图 · $lat, $lng（缩放 $zoom）"
    }
    val currentMapView = mapView
    val missingKey = currentMapView?.errorCode == "ERR_AMAP_KEY_MISSING"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        PageHeader(title = "地图", subtitle = "高德 REST 静态图 / LBS / 坐标纠偏", showBack = showBack)

        // 顶部状态胶囊
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
                modifier = Modifier
                    .background(
                        AppPalette.surfaceRaised.copy(alpha = 0.72f),
                        RoundedCornerShape(20.dp),
                    )
                    .border(
                        AppDimens.borderWidth,
                        AppPalette.hairline,
                        RoundedCornerShape(20.dp),
                    )
                    .padding(horizontal = AppDimens.space12, vertical = AppDimens.space8),
            ) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = AppPalette.l1Info, modifier = Modifier.size(16.dp))
                Text(statusText, style = AppType.compact, color = AppPalette.onSurface)
            }
        }

        // 静态图画布 + 右侧浮动控件
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(AppPalette.surfaceSunken, RoundedCornerShape(AppDimens.radiusMd))
                .border(AppDimens.borderWidth, AppPalette.hairline, RoundedCornerShape(AppDimens.radiusMd)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                loadingMap -> LoadingLine("静态图加载中…")
                image != null -> Image(
                    bitmap = image!!,
                    contentDescription = "高德静态图",
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                )
                missingKey -> GuidanceCard(
                    message = "高德 Web 服务 Key 未配置",
                    detail = "静态图与 LBS 共用同一份凭证，配置后即时生效",
                    actionLabel = "去设置",
                    onAction = nav.openSettings,
                    modifier = Modifier.padding(AppDimens.space16),
                )
                currentMapView != null -> ErrorLine(
                    code = currentMapView.errorCode ?: "ERROR",
                    message = currentMapView.message,
                    modifier = Modifier.padding(AppDimens.space16),
                )
                else -> EmptyState("点击刷新生成静态图", "按当前选点经纬度出图（需高德 Web Key）")
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.TopEnd).padding(AppDimens.space8),
            ) {
                MapRoundButton(Icons.Filled.LocationOn, "我的位置") { locateMe() }
                MapRoundButton(Icons.Filled.Refresh, "刷新静态图") {
                    val point = coordinates()
                    if (point != null) refreshMap(point.first, point.second)
                }
                MapRoundButton(Icons.Filled.Add, "放大") {
                    zoom = (zoom + 1).coerceAtMost(18)
                    val point = coordinates()
                    if (point != null) refreshMap(point.first, point.second, zoom)
                }
                MapRoundButton(Icons.Filled.Info, "缩小") {
                    zoom = (zoom - 1).coerceAtLeast(3)
                    val point = coordinates()
                    if (point != null) refreshMap(point.first, point.second, zoom)
                }
            }
        }

        // 底部分段面板
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    AppPalette.surfaceRaised,
                    RoundedCornerShape(topStart = AppDimens.radiusLg, topEnd = AppDimens.radiusLg),
                )
                .border(
                    AppDimens.borderWidth,
                    AppPalette.hairline,
                    RoundedCornerShape(topStart = AppDimens.radiusLg, topEnd = AppDimens.radiusLg),
                )
                .padding(AppDimens.space16),
            verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
        ) {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(4.dp)
                    .background(AppPalette.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
                    .align(Alignment.CenterHorizontally),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                for ((label, key) in PANEL_TABS) {
                    FilterChip(
                        selected = tab == key,
                        onClick = { tab = key },
                        label = { Text(label, style = AppType.compact) },
                    )
                }
            }
            AppDivider()
            val currentFavoriteNotice = favoriteNotice
            if (currentFavoriteNotice != null) {
                Text(currentFavoriteNotice, style = AppType.micro, color = AppPalette.textMuted)
            }
            when (tab) {
                "search" -> GeoSearchCard(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = { if (query.isNotBlank()) runSearch(query.trim()) },
                    view = searchView,
                    loading = searching,
                    onPick = { place -> pick(place) },
                    onPickAsOrigin = { origin = it },
                    onPickAsDestination = { destination = it },
                )
                "route" -> GeoRouteCard(
                    origin = origin,
                    destination = destination,
                    city = routeCity,
                    onCityChange = { routeCity = it },
                    mode = routeMode,
                    onModeChange = { routeMode = it },
                    view = routeView,
                    loading = routeLoading,
                    onPlan = { planRoute() },
                )
                "favorite" -> GeoFavoriteCard(
                    favorites = favorites,
                    lat = lat,
                    lng = lng,
                    onAdd = { name, latValue, lngValue, folder ->
                        writeFavorite { favoritePort.add(name, latValue, lngValue, folder) }
                    },
                    onDelete = { id -> writeFavorite { favoritePort.delete(id) } },
                    onPick = { place -> pick(place) },
                    onOrigin = { origin = it },
                    onDestination = { destination = it },
                )
                "measure" -> GeoMeasureCard(
                    origin = origin,
                    destination = destination,
                    view = measureView,
                    onMeasure = { measure() },
                )
                "weather" -> GeoWeatherCard(
                    lat = lat,
                    lng = lng,
                    view = cityLookup,
                    loading = cityLookupLoading,
                    onLookup = { a, b -> lookupCity(a, b) },
                    onAdd = { option -> addLookedUpCity(option) },
                )
                else -> GeoConvertCard(
                    lat = lat,
                    onLatChange = { lat = it },
                    lng = lng,
                    onLngChange = { lng = it },
                    onConvert = {
                        val point = coordinates()
                        if (point != null) convertView = geoPort.convertPoint(point.first, point.second)
                    },
                    view = convertView,
                )
            }
        }
        Spacer(Modifier.height(AppDimens.space8))
    }
}

@Composable
private fun MapRoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .background(AppPalette.surfaceRaised.copy(alpha = 0.85f), CircleShape)
            .border(AppDimens.borderWidth, AppPalette.hairline, CircleShape),
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
            Icon(icon, contentDescription = description, tint = AppPalette.onSurface, modifier = Modifier.size(18.dp))
        }
    }
}

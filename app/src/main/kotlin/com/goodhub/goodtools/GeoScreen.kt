// 地图子页：高德原生交互画布（手势缩放/平移/点击选点）+ 顶部状态胶囊（含指南针方位）
// + 右侧浮动控件（我的位置/指北/放大/缩小）+ 底部分段面板。
// 对齐 lib/ui/geo_page.dart 的信息架构（搜索 / 路线 / 收藏 / 测距 / 天气 / 纠偏）；
// 路线 Polyline 与收藏 Marker 直上画布，GPS 定位经 wgs84ToGcj02 归一后入画布。
// LBS / 路线 / 纠偏均走 :core 类型化端口，与 MCP geo 工具面共用同一份 AmapHttpProvider。
package com.goodhub.goodtools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.ports.CitySearchView
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.GeoPort
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView
import com.goodhub.goodtools.core.ports.RouteView
import com.goodhub.goodtools.core.ports.WeatherCityOptionView
import com.goodhub.goodtools.core.ports.WeatherPort
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.ln

private const val TAG = "GeoScreen"
private val PANEL_TABS = listOf(
    "搜索" to "search",
    "路线" to "route",
    "收藏" to "favorite",
    "测距" to "measure",
    "天气" to "weather",
    "纠偏" to "convert",
)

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
    val context = androidx.compose.ui.platform.LocalContext.current
    val nav = LocalShellNav.current
    var query by remember { mutableStateOf("") }
    var searchView by remember { mutableStateOf<GeoSearchView?>(null) }
    var searching by remember { mutableStateOf(false) }
    var lat by remember { mutableStateOf("39.9042") }  // GCJ-02（原生地图渲染坐标系）
    var lng by remember { mutableStateOf("116.4074") }  // GCJ-02
    var zoom by remember { mutableFloatStateOf(14f) }  // 相机缩放回报同步（手势捏合回写）
    var northResetTick by remember { mutableIntStateOf(0) }  // 指北重置触发计数
    var compassText by remember { mutableStateOf<String?>(null) }  // 指南针读数（方位 ± 精度）
    var compassAzimuth by remember { mutableFloatStateOf(0f) }     // 指南针方位角（用于指针旋转）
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
    var noticeOk by remember { mutableStateOf(true) }
    var favorites by remember { mutableStateOf(favoritePort.list()) }
    var favoriteNotice by remember { mutableStateOf<String?>(null) }
    var cityLookup by remember { mutableStateOf<CitySearchView?>(null) }
    var cityLookupLoading by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    // G1 选点模式体系（对齐旧版 _PickMode）：激活时面板收起让位地图、
    // 胶囊给出「点此取消」常驻退出；measure 打点集独立于路线起终点。
    var pickMode by remember { mutableStateOf<String?>(null) } // origin/destination/measure/weather
    var measurePoints by remember { mutableStateOf(listOf<GeoPoint>()) }

    fun setPickMode(m: String?) {
        pickMode = if (pickMode == m) null else m
        if (pickMode == "measure") measurePoints = emptyList()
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
            notice = "请输入合法经纬度"; noticeOk = false
            return null
        }
        notice = null
        return latValue to lngValue
    }

    fun pick(place: PlaceView) {
        // LBS 搜索结果坐标天然 GCJ-02，直接入状态即可被原生画布跟随。
        lat = place.lat.toString()
        lng = place.lng.toString()
    }

    /** 相机 fit：把一组 GCJ-02 点收进视野中心，按经纬度跨度估算合理缩放。 */
    fun fitToPoints(points: List<GeoPoint>) {
        if (points.isEmpty()) return
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        lat = "%.6f".format((minLat + maxLat) / 2)
        lng = "%.6f".format((minLng + maxLng) / 2)
        val maxSpan = maxOf(maxLat - minLat, (maxLng - minLng) * 0.8)
        zoom = if (maxSpan <= 0.0) {
            15f
        } else {
            (14.5 - ln(maxSpan * 111.0) / ln(2.0)).toFloat().coerceIn(3f, 18f)
        }
    }

    /** 路线规划「当前位置」快捷通道：读 GPS（WGS-84）→ 归一 GCJ-02 → 设为起点。 */
    fun useMyLocationAsOrigin() {
        Thread {
            val reading = try {
                locationSensor.current()
            } catch (e: Exception) {
                Log.w(TAG, "定位读取异常: ${e.message}")
                null
            }
            main.post {
                if (reading == null) {
                    notice = "起点未设，且无法获取当前位置（检查定位权限与开关，或手动设起点）"; noticeOk = false
                } else {
                    val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(reading.lat, reading.lng))
                    origin = PlaceView(name = "我的位置", lat = gcj.lat, lng = gcj.lng, address = null)
                    notice = "起点已设为我的位置"; noticeOk = true
                }
            }
        }.start()
    }

    /** 起点缺省兜底：定位补起点后自动续跑规划（对齐旧版 _runRoute 的 my-location 兜底）。 */
    fun planRouteFromMyLocation() {
        val to = destination
        if (to == null) {
            notice = "终点未设：搜索设终点或点地图设终点"; noticeOk = false
            return
        }
        routeLoading = true
        Thread {
            val reading = try {
                locationSensor.current()
            } catch (e: Exception) {
                Log.w(TAG, "定位读取异常: ${e.message}")
                null
            }
            if (reading == null) {
                main.post {
                    routeLoading = false
                    notice = "起点未设，且无法获取当前位置（检查定位权限与开关，或手动设起点）"; noticeOk = false
                }
                return@Thread
            }
            val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(reading.lat, reading.lng))
            val view = try {
                geoLbsPort.route(
                    from = gcj,
                    to = GeoPoint(to.lat, to.lng),
                    mode = routeMode,
                    city = routeCity.takeIf { it.isNotBlank() },
                )
            } catch (e: Exception) {
                Log.w(TAG, "路线规划异常: ${e.message}")
                RouteView(ok = false, errorCode = "ERR_GEO_ROUTE", message = e.message)
            }
            main.post {
                origin = PlaceView(name = "我的位置", lat = gcj.lat, lng = gcj.lng, address = null)
                routeView = view
                routeLoading = false
                val pts = view.takeIf { it.ok }?.steps.orEmpty().flatMap { it.polyline }
                if (pts.isNotEmpty()) fitToPoints(pts.map { GeoPoint(it.lat, it.lng) })
            }
        }.start()
    }

    fun planRoute() {
        val from = origin
        val to = destination
        if (from == null) {
            // 起点缺省兜底：自动以「我的位置」定位补起点后规划（对齐旧版 _runRoute）。
            if (to != null) {
                planRouteFromMyLocation()
                return
            }
            notice = "起点/终点未设：搜索设点、点地图设点，或起点用「当前位置」"; noticeOk = false
            return
        }
        if (to == null) {
            notice = "终点未设：搜索设终点或点地图设终点"; noticeOk = false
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
                // 路线完成 → 相机 fit 到折线 bounds（对齐 geo.md「数据 → 地图映射」口径）。
                val pts = view.takeIf { it.ok }?.steps.orEmpty().flatMap { it.polyline }
                if (pts.isNotEmpty()) fitToPoints(pts.map { GeoPoint(it.lat, it.lng) })
            }
        }.start()
    }

    fun measure() {
        val from = origin
        val to = destination
        if (from == null || to == null) {
            notice = "请先设置两个测距点"; noticeOk = false
            return
        }
        measureView = geoPort.distance(from.lat, from.lng, to.lat, to.lng)
        // 测距两点 → 相机 fit 到两点中点（对齐 geo.md「数据 → 地图映射」口径）。
        fitToPoints(listOf(GeoPoint(from.lat, from.lng), GeoPoint(to.lat, to.lng)))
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

    fun readCompass() {
        Thread {
            val reading = try {
                locationSensor.compass()
            } catch (e: Exception) {
                Log.w(TAG, "罗盘读取异常: ${e.message}")
                null
            }
            main.post {
                compassText = reading?.let { "%.0f°（±%d°）".format(it.heading, it.accuracy) }
                    ?: "无磁力计读数"
                compassAzimuth = (reading?.heading ?: 0f).toFloat()
            }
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
                    notice = "定位不可用（检查位置权限与系统定位开关）"; noticeOk = false
                } else {
                    // GPS 读数是 WGS-84；原生地图渲染要求 GCJ-02（LBS 选点天然 GCJ-02）。
                    val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(reading.lat, reading.lng))
                    lat = gcj.lat.toString()
                    lng = gcj.lng.toString()
                    notice = "已定位 ${reading.lat}, ${reading.lng}（${reading.coordSystem} → GCJ-02）"; noticeOk = true
                    // 指南针读数随定位一并刷新（磁力计惰性接线，无硬件时显示占位说明）。
                    readCompass()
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

    // 路线折线（GCJ-02，画布 Polyline 叠加）与收藏标记（WGS84 收藏先归一 GCJ-02）。
    val routePoints = routeView?.takeIf { it.ok }?.steps.orEmpty().flatMap { it.polyline }
    val favoriteMarkers = favorites.map { favorite ->
        if (favorite.coordSystem == "WGS84") {
            val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(favorite.lat, favorite.lng))
            MapMarker(gcj.lat, gcj.lng, favorite.name)
        } else {
            MapMarker(favorite.lat, favorite.lng, favorite.name)
        }
    }

    val pickLabel = when (pickMode) {
        "origin" -> "点击地图设起点"
        "destination" -> "点击地图设终点"
        "measure" -> "点击地图打点测距"
        "weather" -> "点击地图选天气城市"
        else -> null
    }
    val statusText = buildString {
        append(
            when {
                searching -> "搜索中…"
                locating -> "定位中…"
                pickLabel != null -> "$pickLabel（点此取消）"
                notice != null -> notice ?: ""
                else -> "地图 · $lat, $lng（缩放 %.1f）".format(zoom)
            },
        )
        val compass = compassText
        if (compass != null && !searching && !locating && pickLabel == null) append(" · 方位 $compass")
    }

    // 进场自动定位：进入地图子页即取位并把相机 fit 到真实位置（首帧用占位中心，
    // 定位成功后覆盖；失败由状态胶囊给可操作提示，用户可点「我的位置」重试，
    // 不静默停在占位起点——对齐 geo.md「进场自动定位」口径）。
    LaunchedEffect(Unit) { locateMe() }
    // 离场释放磁力计监听（与 compass() 惰性接线成对）：常驻进程下不释放则旋转矢量
    // 以 UI 挡位流式回调，后台持续耗电。
    DisposableEffect(locationSensor) {
        onDispose { locationSensor.releaseCompass() }
    }
    // notice 自动消退（4 秒）：旧错误长时间残留会误导当前状态；地图点击/新提示会重置计时。
    LaunchedEffect(notice) {
        if (notice != null) {
            kotlinx.coroutines.delay(4000)
            if (notice != null) notice = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        PageHeader(title = "地图", subtitle = "高德 REST 静态图 / LBS / 坐标纠偏", showBack = showBack, showMenu = !showBack)

        // 定位权限被拒：给可操作的授权出口，而非只留文案死路（对齐日历页 GuidanceCard 口径）。
        val locationGranted = context.checkSelfPermission(
            android.Manifest.permission.ACCESS_FINE_LOCATION,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!locationGranted) {
            GuidanceCard(
                message = "定位权限未授予",
                detail = "「我的位置」与进场自动定位需要定位权限；授予后即可用，地图与纠偏功能不受影响",
                actionLabel = "去授权",
                onAction = { openAppSettings(context) },
            )
        }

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
                    .clickable(enabled = pickMode != null) { pickMode = null }
                    .padding(horizontal = AppDimens.space12, vertical = AppDimens.space8),
            ) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = AppPalette.l1Info, modifier = Modifier.size(16.dp))
                // 指南针指针：随方位角旋转（200ms 缓动，禁 Spring，对齐 ui-design 动效口径）。
                val needle by animateFloatAsState(compassAzimuth, tween(200))
                if (compassText != null) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = null,
                        tint = AppPalette.l1Info,
                        modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = needle },
                    )
                }
                // notice 在显示时分色：失败 danger / 成功 l1Ok，其他常态色（成功与失败不再同色混淆）。
                Text(
                    statusText,
                    style = AppType.compact,
                    color = when {
                        notice != null && !noticeOk -> AppPalette.danger
                        notice != null && noticeOk -> AppPalette.l1Ok
                        else -> AppPalette.onSurface
                    },
                )
            }
        }

        // 原生地图画布（Lite3dMap AAR，手势缩放/平移/点击选点）+ 右侧浮动控件；
        // lat/lng 须为 GCJ-02（LBS 选点与画布点击天然 GCJ-02，GPS 定位经
        // wgs84ToGcj02 转换后才入状态）。路线折线与收藏标记随状态重绘。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .border(AppDimens.borderWidth, AppPalette.hairline, RoundedCornerShape(AppDimens.radiusMd)),
        ) {
            AmapMapCanvas(
                lat = lat.toDoubleOrNull() ?: 39.9042,
                lng = lng.toDoubleOrNull() ?: 116.4074,
                zoomLevel = zoom,
                markerTitle = if (lat.toDoubleOrNull() != null) "选点" else null,
                routePoints = routePoints,
                markers = favoriteMarkers,
                onMapClick = { clickLat, clickLng ->
                    val point = GeoPoint(clickLat, clickLng)
                    when (pickMode) {
                        "origin" -> {
                            origin = PlaceView(name = "地图选点", lat = clickLat, lng = clickLng, address = null)
                            pickMode = null
                        }
                        "destination" -> {
                            destination = PlaceView(name = "地图选点", lat = clickLat, lng = clickLng, address = null)
                            pickMode = null
                        }
                        "measure" -> {
                            // 已打满 2 点：忽略后续点击（重测走「清除打点」，不静默清空）。
                            if (measurePoints.size >= 2) {
                                notice = "已打满 2 点；重新开始请点「清除打点」"; noticeOk = false
                            } else {
                                measurePoints = measurePoints + point
                                notice = if (measurePoints.size == 1) "已打 1 点，再点地图设第二点" else null
                                if (measurePoints.size == 1) noticeOk = true
                                if (measurePoints.size == 2) {
                                    measureView = geoPort.distance(
                                        measurePoints[0].lat, measurePoints[0].lng,
                                        measurePoints[1].lat, measurePoints[1].lng,
                                    )
                                    fitToPoints(measurePoints)
                                }
                            }
                        }
                        "weather" -> {
                            pickMode = null
                            tab = "weather"
                            lookupCity(clickLat, clickLng)
                        }
                        else -> {
                            // 无选点模式：画布点击即选点（GCJ-02 原生坐标，与 LBS 选点同轨道）。
                            lat = "%.6f".format(clickLat)
                            lng = "%.6f".format(clickLng)
                            notice = null
                        }
                    }
                },
                onZoomChanged = { zoom = it },
                northResetTick = northResetTick,
                modifier = Modifier.fillMaxWidth().height(260.dp),
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.TopEnd).padding(AppDimens.space8),
            ) {
                MapRoundButton(Icons.Filled.LocationOn, "我的位置") { locateMe() }
                MapRoundButton(Icons.Filled.KeyboardArrowUp, "指北重置") {
                    northResetTick++
                    readCompass()
                }
                MapRoundButton(Icons.Filled.Add, "放大") {
                    zoom = (zoom + 1f).coerceAtMost(18f)
                }
                MapRoundButton(Icons.Filled.Info, "缩小") {
                    zoom = (zoom - 1f).coerceAtLeast(3f)
                }
            }
        }

        // 底部分段面板（可拖拽抽屉：折叠/展开两档 snap，180ms easeOut 非 Spring）
        BottomSheetPanel(
            modifier = Modifier.fillMaxWidth(),
            collapsedHeight = 190.dp,
            expandedHeight = 420.dp,
        ) {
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
                    onUseMyLocation = { useMyLocationAsOrigin() },
                    onClearOrigin = { origin = null },
                    onClearDestination = { destination = null },
                    onPickMode = { setPickMode("origin") },
                    onPickModeDestination = { setPickMode("destination") },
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
                    points = measurePoints,
                    view = measureView,
                    pickActive = pickMode == "measure",
                    onTogglePick = { setPickMode("measure") },
                    onClear = {
                        measurePoints = emptyList()
                        measureView = null
                        notice = null
                    },
                )
                "weather" -> GeoWeatherCard(
                    lat = lat,
                    lng = lng,
                    view = cityLookup,
                    loading = cityLookupLoading,
                    onLookup = { a, b -> lookupCity(a, b) },
                    onAdd = { option -> addLookedUpCity(option) },
                    pickActive = pickMode == "weather",
                    onTogglePick = { setPickMode("weather") },
                )
                else -> GeoConvertCard(
                    lat = lat,
                    lng = lng,
                    onConvert = { a, b -> convertView = geoPort.convertPoint(a, b) },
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

// 地图子页：高德原生交互画布（手势缩放/平移/点击选点）+ 顶部状态胶囊（含指南针方位）
// + 右侧浮动控件（我的位置/指北/放大/缩小）+ 底部分段面板。
// 对齐 lib/ui/geo_page.dart 的信息架构（搜索 / 路线 / 收藏 / 测距 / 天气 / 纠偏）；
// 路线 Polyline 与收藏 Marker 直上画布，GPS 定位经 wgs84ToGcj02 归一后入画布。
// LBS / 路线 / 纠偏均走 :core 类型化端口，与 MCP geo 工具面共用同一份 AmapHttpProvider。
package com.goodhub.goodtools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.ui.primitives.RoundIconButton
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
import com.goodhub.goodtools.core.ports.PortLatLng
import com.goodhub.goodtools.core.ports.RouteView
import com.goodhub.goodtools.core.ports.WeatherCityOptionView
import com.goodhub.goodtools.core.ports.WeatherPort
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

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
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val nav = LocalShellNav.current
    var query by remember { mutableStateOf("") }
    var searchView by remember { mutableStateOf<GeoSearchView?>(null) }
    var searching by remember { mutableStateOf(false) }
    // S2-2：相机/导航/路线态收敛至 ViewModel（进程恢复由 SavedStateHandle 承担）。
    val vm: GeoViewModel = viewModel(factory = GeoViewModel.factory())
    val lat by vm.lat.collectAsStateWithLifecycle()          // GCJ-02（原生地图渲染坐标系）
    val lng by vm.lng.collectAsStateWithLifecycle()          // GCJ-02
    val zoom by vm.zoom.collectAsStateWithLifecycle()        // 相机缩放回报同步（手势捏合回写）
    val tab by vm.tab.collectAsStateWithLifecycle()
    val routeMode by vm.routeMode.collectAsStateWithLifecycle()
    val routeCity by vm.routeCity.collectAsStateWithLifecycle()
    val origin by vm.origin.collectAsStateWithLifecycle()
    val destination by vm.destination.collectAsStateWithLifecycle()
    val myLat by vm.myLat.collectAsStateWithLifecycle()
    val myLng by vm.myLng.collectAsStateWithLifecycle()
    var northResetTick by remember { mutableIntStateOf(0) }  // 指北重置触发计数
    // 相机 bearing（旋转手势回报）：驱动指北针显隐与转向（对齐基线 _mapRotation 口径）。
    var mapBearing by remember { mutableFloatStateOf(0f) }
    var compassText by remember { mutableStateOf<String?>(null) }  // 指南针读数（方位 ± 精度）
    var compassAzimuth by remember { mutableFloatStateOf(0f) }     // 指南针方位角（用于指针旋转）
    var convertView by remember { mutableStateOf<GeoView?>(null) }
    var routeView by remember { mutableStateOf<RouteView?>(null) }
    var routeLoading by remember { mutableStateOf(false) }
    var measureView by remember { mutableStateOf<GeoView?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }
    var favorites by remember { mutableStateOf(favoritePort.list()) }
    var favoriteNotice by remember { mutableStateOf<String?>(null) }
    var cityLookup by remember { mutableStateOf<CitySearchView?>(null) }
    var cityLookupLoading by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    // 定位请求序号：仅用于作废过期的超时看门狗（防旧请求超时覆盖新结果）。
    var locateTick by remember { mutableStateOf(0) }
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
            scope.launch {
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
        vm.setLat(place.lat.toString())
        vm.setLng(place.lng.toString())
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
            scope.launch {
                if (reading == null) {
                    notice = "起点未设，且无法获取当前位置（检查定位权限与开关，或手动设起点）"; noticeOk = false
                } else {
                    val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(reading.lat, reading.lng))
                    vm.setOrigin(PlaceView(name = "我的位置", lat = gcj.lat, lng = gcj.lng, address = null))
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
                scope.launch {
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
            scope.launch {
                vm.setOrigin(PlaceView(name = "我的位置", lat = gcj.lat, lng = gcj.lng, address = null))
                routeView = view
                routeLoading = false
                val pts = view.takeIf { it.ok }?.steps.orEmpty().flatMap { it.polyline }
                if (pts.isNotEmpty()) vm.fitToPoints(pts.map { GeoPoint(it.lat, it.lng) })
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
            scope.launch {
                routeView = view
                routeLoading = false
                // 路线完成 → 相机 fit 到折线 bounds（对齐 geo.md「数据 → 地图映射」口径）。
                val pts = view.takeIf { it.ok }?.steps.orEmpty().flatMap { it.polyline }
                if (pts.isNotEmpty()) vm.fitToPoints(pts.map { GeoPoint(it.lat, it.lng) })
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
        vm.fitToPoints(listOf(GeoPoint(from.lat, from.lng), GeoPoint(to.lat, to.lng)))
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
            scope.launch { applyFavorite(result) }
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
            scope.launch {
                compassText = reading?.let { "%.0f°".format(it.heading) }  // 精度（±N°）不再进胶囊：宽度临界必折行
                    ?: "无磁力计读数"
                compassAzimuth = (reading?.heading ?: 0f).toFloat()
            }
        }.start()
    }

    fun locateMe() {
        locating = true
        // 看门狗：sensor 阻塞（无权限/无信号）时「定位中…」永挂——10s 超时给失败终态。
        // 请求序号防竞态：成功/失败先落位时，过期看门狗不再覆盖结果。
        val tick = ++locateTick
        scope.launch {
            kotlinx.coroutines.delay(10_000)
            if (locating && tick == locateTick) {
                locating = false
                notice = "定位超时（检查位置权限与系统定位开关，可点「我的位置」重试）"; noticeOk = false
            }
        }
        Thread {
            val reading = try {
                locationSensor.current()
            } catch (e: Exception) {
                Log.w(TAG, "定位读取异常: ${e.message}")
                null
            }
            scope.launch {
                locating = false
                if (reading == null) {
                    notice = "定位不可用（检查位置权限与系统定位开关）"; noticeOk = false
                } else {
                    // GPS 读数是 WGS-84；原生地图渲染要求 GCJ-02（LBS 选点天然 GCJ-02）。
                    val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(reading.lat, reading.lng))
                    vm.setLat(gcj.lat.toString())
                    vm.setLng(gcj.lng.toString())
                    // 我的位置独立落位（GCJ-02）：画布蓝点 + 呼吸光圈用，不与选点态混用。
                    vm.setMyLocation(gcj.lat.toString(), gcj.lng.toString())
                    // 短格式：坐标系细节（WGS84→GCJ-02）属实现口径，不再灌进状态胶囊。
                    notice = "已定位 %.4f, %.4f".format(reading.lat, reading.lng); noticeOk = true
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
            scope.launch {
                cityLookup = result
                cityLookupLoading = false
            }
        }.start()
    }

    fun addLookedUpCity(option: WeatherCityOptionView) {
        Thread {
            val result = weatherCityPort.add(option.name, option.lat, option.lng, option.locationId)
            scope.launch {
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
                else -> {
                    // 默认态坐标截 4 位小数（≈11m 精度）：全精度长串挤成两行。
                    val la = lat.toDoubleOrNull()?.let { "%.4f".format(it) } ?: lat
                    val ln = lng.toDoubleOrNull()?.let { "%.4f".format(it) } ?: lng
                    "地图 · $la, $ln（缩放 %.1f）".format(zoom)
                }
            },
        )
        val compass = compassText
        // 无磁力计硬件时占位文案不进胶囊（信息为空却占一行）。
        if (compass != null && !compass.startsWith("无") && !searching && !locating && pickLabel == null) append(" · 方位 $compass")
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

    // 根布局 fillMaxSize + 抽屉沉底：原外层 verticalScroll 里放固定高度抽屉，
    // 内容不足一屏时抽屉下方剩死区（不可点也不归属任何内容）。
    // imePadding：adjustResize 纯遮盖机型上面板搜索框会被键盘整盖（基线 _buildBottomSheet
    // 有 viewInsets.bottom 避让；对齐 WeatherScreen 同款组合口径，2026-11-12 走查发现补齐）。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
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
                        RoundedCornerShape(AppDimens.space20),
                    )
                    .border(
                        AppDimens.borderWidth,
                        AppPalette.hairline,
                        RoundedCornerShape(AppDimens.space20),
                    )
                    .clickable(
                        enabled = pickMode != null,
                        onClickLabel = "退出选点模式",
                        role = Role.Button,
                    ) { pickMode = null }
                    .padding(horizontal = AppDimens.space12, vertical = AppDimens.space8),
            ) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = AppPalette.l1Info, modifier = Modifier.size(AppDimens.space16))
                // 指北针：随相机 bearing 旋转（200ms 缓动，禁 Spring，对齐基线 _buildCompass 口径）
                // ——地图未旋转（|bearing| < 0.5°）时隐藏，旋转态才出现；方位文本仍来自磁力计。
                val needle by animateFloatAsState(-mapBearing, tween(200))
                if (abs(mapBearing) >= 0.5f) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = "地图已旋转 ${"%.0f".format(mapBearing)}°，可用「指北重置」复位",
                        tint = when {
                            notice != null && !noticeOk -> AppPalette.danger
                            else -> AppPalette.l1Info
                        },
                        modifier = Modifier.size(AppDimens.space16).graphicsLayer { rotationZ = needle },
                    )
                }
                // notice 在显示时分色：失败 danger / 成功 l1Ok，其他常态色（成功与失败不再同色混淆）。
                Text(
                    statusText,
                    style = AppType.compact,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
        // weight(1f)：地图为页面常态内容，填满抽屉上方全部空间（消除固定 260dp 下的留白死区）。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(AppDimens.borderWidth, AppPalette.hairline, RoundedCornerShape(AppDimens.radiusMd)),
        ) {
            AmapMapCanvas(
                lat = lat.toDoubleOrNull() ?: 39.9042,
                lng = lng.toDoubleOrNull() ?: 116.4074,
                zoomLevel = zoom,
                markerTitle = if (lat.toDoubleOrNull() != null) "选点" else null,
                routePoints = routePoints,
                markers = favoriteMarkers,
                myLocation = if (myLat != null && myLng != null) {
                    PortLatLng(myLat!!.toDouble(), myLng!!.toDouble())
                } else null,
                onMapClick = { clickLat, clickLng ->
                    val point = GeoPoint(clickLat, clickLng)
                    when (pickMode) {
                        "origin" -> {
                            vm.setOrigin(PlaceView(name = "地图选点", lat = clickLat, lng = clickLng, address = null))
                            pickMode = null
                        }
                        "destination" -> {
                            vm.setDestination(PlaceView(name = "地图选点", lat = clickLat, lng = clickLng, address = null))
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
                                    vm.fitToPoints(measurePoints)
                                }
                            }
                        }
                        "weather" -> {
                            pickMode = null
                            vm.setTab("weather")
                            lookupCity(clickLat, clickLng)
                        }
                        else -> {
                            // 无选点模式：画布点击即选点（GCJ-02 原生坐标，与 LBS 选点同轨道）。
                            vm.setLat("%.6f".format(clickLat))
                            vm.setLng("%.6f".format(clickLng))
                            notice = null
                        }
                    }
                },
                onZoomChanged = { vm.setZoom(it) },
                onBearingChanged = { mapBearing = it },
                northResetTick = northResetTick,
                modifier = Modifier.fillMaxSize(),
            )
            // 暗色适配蒙层：高德 REST 静态图为白底图，纯白块在暗色 UI 上割裂刺眼。
            // 轻罩 22%：原 35% 压出「脏灰」半明半暗——压亮度但不浑浊，POI 仍可读。
            Box(
                Modifier
                    .matchParentSize()
                    .background(AppPalette.surface.copy(alpha = 0.22f)),
            )
            // 比例尺（左下，对齐基线 _buildScaleBar）：墨卡托换算取整到 1/2/5×10ⁿ。
            ScaleBar(
                mapLat = lat.toDoubleOrNull() ?: 39.9042,
                zoom = zoom,
                modifier = Modifier.align(Alignment.BottomStart).padding(AppDimens.space12),
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.TopEnd).padding(AppDimens.space8),
            ) {
                RoundIconButton(Icons.Filled.LocationOn, "我的位置") { locateMe() }
                RoundIconButton(Icons.Filled.KeyboardArrowUp, "指北重置") {
                    northResetTick++
                    readCompass()
                }
                RoundIconButton(Icons.Filled.Add, "放大") {
                    vm.setZoom((zoom + 1f).coerceAtMost(18f))
                }
                RoundIconButton(Icons.Filled.KeyboardArrowDown, "缩小") {
                    vm.setZoom((zoom - 1f).coerceAtLeast(3f))
                }
            }
        }

        // 底部分段面板（可拖拽抽屉：折叠/展开两档 snap，180ms easeOut 非 Spring）
        // 折叠档 260dp：原 190dp 把「搜索地点」表单与主按钮拦腰切断。
        BottomSheetPanel(
            modifier = Modifier.fillMaxWidth(),
            collapsedHeight = AppDimens.space260,
            expandedHeight = AppDimens.space420,
        ) {
            // FlowRow 两行铺满：原横滑行第 5 个 tab 被折叠抽屉右缘裁切只露半个字。
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
                modifier = Modifier.fillMaxWidth(),
            ) {
                for ((label, key) in PANEL_TABS) {
                    FilterChip(
                        selected = tab == key,
                        onClick = { vm.setTab(key) },
                        // 选中态 accent：原灰底白字与未选描边灰字对比不足，扫读分不清当前功能。
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppPalette.l1Info.copy(alpha = 0.22f),
                            selectedLabelColor = AppPalette.l1Info,
                        ),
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
                    onPickAsOrigin = { vm.setOrigin(it) },
                    onPickAsDestination = { vm.setDestination(it) },
                )
                "route" -> GeoRouteCard(
                    origin = origin,
                    destination = destination,
                    city = routeCity,
                    onCityChange = { vm.setRouteCity(it) },
                    mode = routeMode,
                    onModeChange = { vm.setRouteMode(it) },
                    view = routeView,
                    loading = routeLoading,
                    onPlan = { planRoute() },
                    onUseMyLocation = { useMyLocationAsOrigin() },
                    onClearOrigin = { vm.setOrigin(null) },
                    onClearDestination = { vm.setDestination(null) },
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
                    onOrigin = { vm.setOrigin(it) },
                    onDestination = { vm.setDestination(it) },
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

/**
 * 比例尺（对齐基线 _buildScaleBar）：墨卡托每像素米数换算 80dp 目标宽，
 * 距离取整到 1/2/5×10ⁿ 后反算条宽；纯展示（不拦截手势）。
 */
private const val SCALE_BAR_TARGET_DP = 80f

@Composable
private fun ScaleBar(mapLat: Double, zoom: Float, modifier: Modifier = Modifier) {
    val metersPerPixel = 156543.03392 * cos(Math.toRadians(mapLat)) / 2.0.pow(zoom.toDouble())
    val target = SCALE_BAR_TARGET_DP * metersPerPixel
    val exp = floor(log10(target))
    val f = target / 10.0.pow(exp)
    val nice = if (f < 1.5) 1.0 else if (f < 3.5) 2.0 else if (f < 7.5) 5.0 else 10.0
    val meters = nice * 10.0.pow(exp)
    val label = if (meters < 1000.0) "%.0f m".format(meters) else {
        val km = meters / 1000.0
        if (abs(km - km.toLong()) < 0.05) "${km.toLong()} km" else "%.1f km".format(km)
    }
    Column(modifier = modifier) {
        Text(label, style = AppType.micro, color = AppPalette.onSurface)
        Box(
            Modifier
                .width((meters / metersPerPixel).dp)
                .height(AppDimens.space2)
                .background(AppPalette.onSurface.copy(alpha = 0.6f)),
        )
    }
}


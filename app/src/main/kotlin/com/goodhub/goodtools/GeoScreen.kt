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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.GeoPort
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView
import com.goodhub.goodtools.core.ports.PortLatLng
import com.goodhub.goodtools.core.ports.RouteView
import com.goodhub.goodtools.core.ports.FavoritePlaceView
import com.goodhub.goodtools.core.ports.WeatherPort
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

private const val TAG = "GeoScreen"
/** 次级入口行（安静纸面 spec §5）：五功能 icon+小字——入口不砍，权重让位搜索。 */
private val SECONDARY_ENTRIES = listOf(
    Triple("路线", "route", Icons.Filled.Explore),
    Triple("收藏", "favorite", Icons.Filled.Star),
    Triple("测距", "measure", Icons.Filled.Straighten),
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
    // 搜索词用 TextFieldValue：聚焦时全选旧词（点进去直接打字=替换，天然消掉追加问题）。
    // 搜索词用 TextFieldValue：聚焦时全选旧词（点进去直接打字=替换，天然消掉追加问题）。
    var query by remember { mutableStateOf(TextFieldValue("")) }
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
    var routeView by remember { mutableStateOf<RouteView?>(null) }
    var routeLoading by remember { mutableStateOf(false) }
    var measureView by remember { mutableStateOf<GeoView?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }
    var favorites by remember { mutableStateOf(favoritePort.list()) }
    var favoriteNotice by remember { mutableStateOf<String?>(null) }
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
            // 当前位置偏置（周边优先）：拿得到定位则转 GCJ-02 作为 near 传入
            // （端口契约 GCJ-02，POI 检索按距离排序）；拿不到则无偏置搜索。
            val nearGcj: GeoPoint? = try {
                locationSensor.current()?.let {
                    CoordConvert.wgs84ToGcj02(GeoPoint(it.lat, it.lng))
                }
            } catch (e: Exception) {
                Log.w(TAG, "搜索定位偏置异常: ${e.message}")
                null
            }
            val view = try {
                geoLbsPort.searchPlaces(keywords, near = nearGcj)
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

    // 防抖自动搜索（500ms 输入停顿即搜）：不依赖 IME 搜索键——拼音组合串/两次提交/竞态全部免疫；
    // IME 搜索键仅作立即触发加速器。
    LaunchedEffect(query.text) {
        val kw = query.text.trim()
        if (kw.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        if (query.text.trim() == kw) runSearch(kw)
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
                    // 经典化口径：定位成功只说「已定位」，坐标属调试信息（画布蓝点已表达位置）。
                    notice = "已定位"; noticeOk = true
                    // 指南针读数随定位一并刷新（磁力计惰性接线，无硬件时显示占位说明）。
                    readCompass()
                }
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
        else -> null
    }
    // 默认空闲态胶囊不渲染调试口吻文本（坐标/缩放/方位对普通用户是噪音）；
    // 旋转态由指北针图标单独承载，有话要说时（搜索/定位/选点/notice）胶囊才出现。
    val statusText = buildString {
        append(
            when {
                searching -> "搜索中…"
                locating -> "定位中…"
                pickLabel != null -> "$pickLabel（点此取消）"
                notice != null -> notice ?: ""
                else -> ""
            },
        )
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

    // 全屏工作页路由（安静纸面 spec §5 搜索门面）：搜索条/次级入口点击展开面板。
    var sheetExpanded by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    // 收藏快照（B 方案）：草稿一旦成立不被后续点选覆盖；「收藏当前选点」/搜索菜单写入。
    var favoriteDraft by remember { mutableStateOf<PlaceView?>(null) }
    var favoriteDraftSource by remember { mutableStateOf<String?>(null) }
    // 面板展开且在搜索 tab 时自动聚焦输入（face 点击 → 展开 → 键盘，一条动线）。
    LaunchedEffect(sheetExpanded, tab) {
        if (sheetExpanded && tab == "search") {
            kotlinx.coroutines.delay(240)
            searchFocus.requestFocus()
        }
    }

    // 安静纸面 spec §5：地图即页面——全屏画布为底，一切 UI 悬浮其上（无页头/无框线/无分栏）。
    // imePadding：adjustResize 纯遮盖机型上键盘会盖住面板表单（对齐 WeatherScreen 组合口径）。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        // 原生地图画布（Lite3dMap AAR，手势缩放/平移/点击选点）全屏打底；
        // lat/lng 须为 GCJ-02（LBS 选点与画布点击天然 GCJ-02，GPS 定位经
        // wgs84ToGcj02 转换后才入状态）。路线折线与收藏标记随状态重绘。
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
        // 暗色适配蒙层：夜间瓦片（MAP_TYPE_NIGHT）已从瓦片层转暗，轻罩 10% 仅统一色温。
        Box(
            Modifier
                .matchParentSize()
                .background(AppPalette.surface.copy(alpha = 0.10f)),
        )
        // 比例尺（左下，对齐基线 _buildScaleBar）：墨卡托换算取整到 1/2/5×10ⁿ；
        // 悬浮于折叠面板上方（面板折叠档 220dp）。
        ScaleBar(
            mapLat = lat.toDoubleOrNull() ?: 39.9042,
            zoom = zoom,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = AppDimens.space12, bottom = AppDimens.space220 + AppDimens.space12),
        )
        // 右下浮钮列：悬浮于折叠面板上方（面板展开档时被面板覆盖——表单模式地图控件无意义，经典行为）。
        Column(
            verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = AppDimens.space12, bottom = AppDimens.space220 + AppDimens.space12),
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
        // 左上返回浮钮（替代 PageHeader——地图页无标题无副标）。
        if (showBack) {
            RoundIconButton(
                Icons.AutoMirrored.Filled.ArrowBack,
                "返回",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(AppDimens.space12),
            ) { onBack() }
        }
        // 顶部悬浮层：状态胶囊 + 权限引导卡（有话才出现）。
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = AppDimens.space56, start = AppDimens.space12, end = AppDimens.space12),
        ) {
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
                detail = "「我的位置」与进场自动定位需要定位权限；授予后即可用，地图与纠偏工具不受影响",
                actionLabel = "去授权",
                onAction = { openAppSettings(context) },
            )
        }

        // 顶部状态胶囊：空闲默认态整体不渲染（调试坐标/方位文本已砍除）——
        // 无文本且地图未旋转时空胶囊残留一圈底色，直接隐藏。
        if (statusText.isNotBlank() || abs(mapBearing) >= 0.5f) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth(),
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
        }
        }
        // 底部功能面板浮层（安静纸面 spec §5）：沉底浮于地图之上，非分栏；
        // 展开状态受搜索门面/次级入口驱动（requestedExpanded 路由）。
        BottomSheetPanel(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            collapsedHeight = AppDimens.space220,
            expandedHeight = AppDimens.space420,
            requestedExpanded = sheetExpanded,
            onExpandedChange = { sheetExpanded = it },
        ) {
            // 搜索门面（spec §5）：门面即真搜索框——所见即所输；聚焦全选旧词 + 展开面板；
            // 防抖自动搜索（500ms 停顿即搜），IME 搜索键仅作立即触发加速器。
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索地点 / 地址", style = AppType.compact, color = AppPalette.textMuted) },
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = AppPalette.textMuted, modifier = Modifier.size(AppDimens.space20))
                },
                singleLine = true,
                textStyle = AppType.compact.copy(color = AppPalette.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    // 跨 tab 搜索（用户反馈）：提交即切回搜索 tab 显示结果——
                    // 否则切到其它功能 tab 后搜索提交无可见反馈，搜索形同失效。
                    vm.setTab("search")
                    if (query.text.isNotBlank()) runSearch(query.text.trim())
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        if (it.isFocused) {
                            // 聚焦全选旧词：直接打字即替换，消掉「旧词尾+新词」拼接。
                            query = query.copy(selection = TextRange(0, query.text.length))
                            vm.setTab("search")
                            sheetExpanded = true
                        }
                    }
                    .focusRequester(searchFocus),
            )
            Spacer(Modifier.height(AppDimens.space8))
            // 次级入口行（spec §5）：五功能 icon+小字一行——入口不砍，权重让位搜索。
            Row(modifier = Modifier.fillMaxWidth()) {
                for ((label, key, icon) in SECONDARY_ENTRIES) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClickLabel = label) {
                                vm.setTab(key)
                                sheetExpanded = true
                            }
                            .padding(vertical = AppDimens.space4),
                    ) {
                        Icon(icon, contentDescription = null, tint = if (tab == key) AppPalette.l1Info else AppPalette.onSurfaceVariant, modifier = Modifier.size(AppDimens.space20))
                        Text(label, style = AppType.micro, color = if (tab == key) AppPalette.l1Info else AppPalette.textMuted)
                    }
                }
            }
            AppDivider()
            // 折叠态只露门面：搜索条 face 即搜索入口，卡片内容仅展开态渲染——
            // 否则折叠档内「门面搜索条 + 卡片输入框」同屏两个搜索框。
            if (sheetExpanded) {
            val currentFavoriteNotice = favoriteNotice
            if (currentFavoriteNotice != null) {
                Text(currentFavoriteNotice, style = AppType.micro, color = AppPalette.textMuted)
            }
            when (tab) {
                "search" -> GeoSearchCard(
                    view = searchView,
                    loading = searching,
                    onPick = { place -> pick(place) },
                    onPickAsOrigin = { vm.setOrigin(it) },
                    onPickAsDestination = { vm.setDestination(it) },
                    onGoHere = { place ->
                        // 到这里（spec §5 搜索直通路线）：终点=结果地，起点由 planRoute
                        // 的「我的位置」兜底自动补齐并规划（对齐经典地图「搜到即导航」动线）。
                        vm.setDestination(place)
                        vm.setTab("route")
                        planRoute()
                        sheetExpanded = true
                    },
                    onFavorite = { place ->
                        // 收藏此地点（B 方案快照来源一）：名称/地址/坐标全预填，切收藏 tab。
                        favoriteDraft = place
                        favoriteDraftSource = "search"
                        vm.setTab("favorite")
                        sheetExpanded = true
                    },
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
                    onClearOrigin = { vm.setOrigin(null) },
                    onClearDestination = { vm.setDestination(null) },
                    onPickMode = { setPickMode("origin") },
                    onPickModeDestination = { setPickMode("destination") },
                )
                "favorite" -> GeoFavoriteCard(
                    favorites = favorites,
                    lat = lat,
                    lng = lng,
                    draft = favoriteDraft,
                    draftSource = favoriteDraftSource,
                    onUseCurrentPick = {
                        // 收藏当前选点（快照动作）：对图上 marker 做快照；重复点击=重取。
                        val latValue = lat.toDoubleOrNull()
                        val lngValue = lng.toDoubleOrNull()
                        if (latValue != null && lngValue != null) {
                            favoriteDraft = PlaceView(name = "", lat = latValue, lng = lngValue, address = null)
                            favoriteDraftSource = "map"
                        }
                    },
                    onAdd = { name, latValue, lngValue, folder ->
                        writeFavorite { favoritePort.add(name, latValue, lngValue, folder) }
                        // 保存成功即清快照（下次收藏重新取点/从搜索带入）。
                        favoriteDraft = null
                        favoriteDraftSource = null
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
            }
            }
        }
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


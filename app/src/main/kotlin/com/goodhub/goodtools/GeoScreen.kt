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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.testTag
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.GeocodeResult
import com.amap.api.services.geocoder.RegeocodeQuery
import com.amap.api.services.geocoder.RegeocodeResult
import androidx.compose.ui.layout.onSizeChanged
import com.goodhub.goodtools.ui.primitives.PanelLevel
import com.goodhub.goodtools.ui.primitives.PanelScaffold
import com.goodhub.goodtools.ui.primitives.SheetHandle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.goodhub.goodtools.core.service.GeoMarker
import com.goodhub.goodtools.core.service.GeoTrack
import com.goodhub.goodtools.core.service.SavedMeasure
import com.goodhub.goodtools.core.service.SavedSketch
import com.goodhub.goodtools.core.service.TrackStatus

import com.goodhub.goodtools.core.mcp.LocationFailureReason
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.OfflineMapPort
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.GeoPort
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView
import com.goodhub.goodtools.core.ports.PortLatLng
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

/** 地图图层整层显隐状态（自由标注 P1 图层面板）：纯 UI 会话态，不持久化。 */
data class MapLayersState(
    val markers: Boolean = true,
    val measure: Boolean = true,
    val sketch: Boolean = true,
    val photo: Boolean = false,
)

/** 次级入口行（安静纸面 spec §5）：标记 icon+小字——入口不砍，权重让位搜索。
 *  行程入口 2026-12-22 退役（用户裁决：行程不在地图页管理；core 工具面与数据层原样保留）。
 *  测距入口 2026-12-22 曾收敛到地图浮钮；2026-12-24 恢复 tab——测距结果持久化
 *  （保存/显隐/删除）需要管理卡承载，浮钮仅激活打点无管理面（SSOT 修正）。 */
private val SECONDARY_ENTRIES = listOf(
    Triple("标记", "favorite", Icons.Filled.Star),
    Triple("测距", "measure", Icons.Filled.Straighten),
)

/** 类别 → 画布 marker 色相（SDK defaultMarker(hue)，0~360）。 */
private fun categoryHue(c: com.goodhub.goodtools.core.service.MarkerCategory): Float = when (c) {
    com.goodhub.goodtools.core.service.MarkerCategory.SCENIC -> 120f
    com.goodhub.goodtools.core.service.MarkerCategory.FOOD -> 30f
    com.goodhub.goodtools.core.service.MarkerCategory.HOTEL -> 210f
    com.goodhub.goodtools.core.service.MarkerCategory.TRANSPORT -> 270f
    // 其他：金黄（收藏星色），不再用红——红与选点 Pin 撞色且无语义（2026-12-24 用户反馈）。
    com.goodhub.goodtools.core.service.MarkerCategory.OTHER -> 55f
}

/** 类别 → 画布图标字形（配合色相底圆自绘，类别一眼可分；与 categoryHue 一一对应）。 */
private fun categoryGlyph(c: com.goodhub.goodtools.core.service.MarkerCategory): String = when (c) {
    com.goodhub.goodtools.core.service.MarkerCategory.SCENIC -> "⛰"
    com.goodhub.goodtools.core.service.MarkerCategory.FOOD -> "🍜"
    com.goodhub.goodtools.core.service.MarkerCategory.HOTEL -> "🏨"
    com.goodhub.goodtools.core.service.MarkerCategory.TRANSPORT -> "🚌"
    // 其他 = 未分类的收藏点：给收藏星形，不再用无语义的定位 Pin（2026-12-24 用户反馈）。
    com.goodhub.goodtools.core.service.MarkerCategory.OTHER -> "⭐"
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun GeoScreen(
    geoMapPort: GeoMapPort,
    geoLbsPort: GeoLbsPort,
    geoPort: GeoPort,
    locationSensor: LocationSensorProvider,
    markerPort: GeoMarkerPort,
    measurePort: GeoMeasurePort,
    sketchPort: GeoSketchPort,
    offlineMapPort: OfflineMapPort,
    trackPort: GeoTrackPort,
    weatherPort: WeatherPort,
    weatherCityPort: WeatherCityPort,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onMessage: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {},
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
    val myLat by vm.myLat.collectAsStateWithLifecycle()
    val myLng by vm.myLng.collectAsStateWithLifecycle()
    var northResetTick by remember { mutableIntStateOf(0) }  // 指北重置触发计数
    // 相机 bearing（旋转手势回报）：驱动指北针显隐与转向（对齐基线 _mapRotation 口径）。
    var mapBearing by remember { mutableFloatStateOf(0f) }
    var compassText by remember { mutableStateOf<String?>(null) }  // 指南针读数（方位 ± 精度）
    var compassAzimuth by remember { mutableFloatStateOf(0f) }     // 指南针方位角（用于指针旋转）
    var measureView by remember { mutableStateOf<GeoView?>(null) }
    // 已保存测距结果（多层同显）：读走 measurePort 快照，写经 dispatchUser 后整表刷新。
    var savedMeasures by remember { mutableStateOf(measurePort.list()) }
    fun refreshSavedMeasures() {
        savedMeasures = measurePort.list()
    }

    // 已存测距折线分色盘（逐条循环取色，多层同显时可分）。
    val MEASURE_LINE_PALETTE = listOf(0xFFE65100, 0xFF00897B, 0xFF8E24AA, 0xFF3949AB, 0xFFC62828)
    // 同色系色相盘（0~360）：已存测距落点的序号圆标底色，与折线逐条对应。
    val MEASURE_HUE_PALETTE = listOf(16f, 175f, 300f, 235f, 0f)
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }

    // 徒手画线（自由标注③）：读走 GeoSketchStore 快照，写经 dispatchUser 后整表刷新。
    var sketches by remember { mutableStateOf(sketchPort.list()) }
    // 图层化（用户裁决 2026-12-25）：四层整层显隐收敛进 MapLayersState（标记/测距/画线/照片），
    // 纯 UI 会话态不持久化；分组/类别过滤与点线即删叠加其上。
    var mapLayers by remember { mutableStateOf(MapLayersState()) }
    fun refreshSketches() {
        sketches = sketchPort.list()
    }
    fun saveSketchStroke(stroke: List<Pair<Double, Double>>) {
        // 全长文案 UI 侧算好传入（内核不重复算，同测距口径）；RDP 抽稀在 Actor 落库前下沉。
        var total = 0.0
        stroke.zipWithNext().forEach { (a, b) -> total += geoPort.distance(a.first, a.second, b.first, b.second).distanceMeters ?: 0.0 }
        val lengthText = if (total >= 1000) "%.1f km".format(total / 1000) else "%.0f m".format(total)
        val r = sketchPort.save(stroke, lengthText)
        if (r.ok) {
            refreshSketches()
            notice = "画线已保存"; noticeOk = true
        } else {
            notice = r.message ?: "画线保存失败"; noticeOk = false
        }
    }
    // 标记池（trip-plan S2）：读走 GeoMarkerStore 快照，写经 dispatchUser 后整表刷新。
    var markers by remember { mutableStateOf(markerPort.listMarkers()) }
    var groups by remember { mutableStateOf(markerPort.listGroups()) }
    // 显隐（UI 会话态）：隐藏的分组 id / 类别名集合，画布与列表同源过滤。
    var hiddenGroups by remember { mutableStateOf(setOf<String>()) }
    // 仅显示此组（trip-plan 交互增强）：非空时地图/列表只渲染该组标记，互斥于 hiddenGroups 逐组隐藏。
    var soloGroupId by remember { mutableStateOf<String?>(null) }
    var hiddenCategories by remember { mutableStateOf(setOf<String>()) }
    // 仅显示此类别（类别文件夹 solo）：非空时地图/列表只渲染该类别标记，与分组 solo 同构。
    var soloCategory by remember { mutableStateOf<String?>(null) }
    // 点选删除手势（自由标注⑥）：点选地图上的用户标记 → 确认弹框删除；null = 无待删。
    var pendingDeleteMarker by remember { mutableStateOf<com.goodhub.goodtools.core.service.GeoMarker?>(null) }
    // 点线删除（自由标注③）：点选地图上的已存画线 → 确认弹框删除；null = 无待删 id。
    var pendingDeleteSketchId by remember { mutableStateOf<String?>(null) }
    // 点线删除（测距图层化）：同画线口径，点中测距折线 → 确认弹框删除。
    var pendingDeleteMeasureId by remember { mutableStateOf<String?>(null) }
    // 图层面板（自由标注 P1）：浮钮 Layers 入口的整层开关弹窗。
    var showLayersPanel by remember { mutableStateOf(false) }
    fun refreshMarkers() {
        markers = markerPort.listMarkers()
        groups = markerPort.listGroups()
    }
    var favoriteNotice by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    // 定位请求序号：仅用于作废过期的超时看门狗（防旧请求超时覆盖新结果）。
    var locateTick by remember { mutableStateOf(0) }
    // G1 选点模式体系（对齐旧版 _PickMode）：激活时面板收起让位地图、
    // 胶囊给出「点此取消」常驻退出；measure 打点集独立于路线起终点。
    var pickMode by remember { mutableStateOf<String?>(null) } // origin/destination/measure/weather
    var measurePoints by remember { mutableStateOf(listOf<GeoPoint>()) }

    // 就地保存（2026-12-24 用户需求：打完直接保存）：打点态底栏调用；
    // 成功后清当前打点态并退出 pick——修「保存后折线残留」bug（残留 = 当前折线与已存折线叠加）。
    fun saveCurrentMeasure() {
        val mv = measureView ?: return
        if (!mv.ok || measurePoints.size < 2) return
        val segTexts = measurePoints.zipWithNext().mapIndexed { i, (a, b) ->
            val d = geoPort.distance(a.lat, a.lng, b.lat, b.lng).distanceMeters ?: 0.0
            "第${i + 1}段 " + GeoView(ok = true, distanceMeters = d).distanceText
        }
        val r = measurePort.save(measurePoints.map { it.lat to it.lng }, mv.distanceText, segTexts)
        refreshSavedMeasures()
        if (r.ok) {
            measurePoints = emptyList()
            measureView = null
            pickMode = null
            notice = "测距结果已保存"; noticeOk = true
        } else {
            notice = "${r.errorCode}：${r.message}"; noticeOk = false
        }
    }
    // 用户真实选过点才显示「选点」marker：lat/lng 初始默认值（进场占位/定位回填）不渲染选点图标。
    var pickedPoint by remember { mutableStateOf(false) }
    // 照片层开关（用户裁决：照片只和地图有关系）：开启 = 图库 GPS 照片按拍摄坐标上地图。
    var photoOverlays by remember { mutableStateOf(listOf<GeoPhotoOverlay>()) }
    val photoPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            mapLayers = mapLayers.copy(photo = true)
        } else {
            notice = "无图库读取权限，照片层不可用"; noticeOk = false
        }
    }
    fun togglePhotoLayer() {
        if (mapLayers.photo) {
            mapLayers = mapLayers.copy(photo = false)
            notice = "照片层已关闭"; noticeOk = true
        } else {
            val perm = android.Manifest.permission.READ_MEDIA_IMAGES
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, perm)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                mapLayers = mapLayers.copy(photo = true)
            } else {
                photoPermLauncher.launch(perm)
            }
        }
    }
    // 轨迹录制（geo S2）：会话状态 1s 轮询（进程级单例，服务与 UI 同进程）。
    var trackTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            trackTick++
        }
    }
    val sessionState = remember(trackTick) { TrackRecordingSession.state }
    val sessionDistance = remember(trackTick) { TrackRecordingSession.lastDistanceMeters }
    val sessionPoints = remember(trackTick) { TrackRecordingSession.lastPointCount }
    val sessionElapsed = remember(trackTick) { TrackRecordingSession.lastElapsedSec }
    val sessionId = remember(trackTick) { TrackRecordingSession.openTrackId }
    // 未闭合会话（进程被杀/服务未跑但有开放轨迹）：恢复三选一提示条。
    val unclosedTrack = remember(trackTick) {
        trackPort.openTrack()?.takeIf { TrackRecordingSession.state == TrackRecordingSession.State.IDLE }
    }
    // 面板档位（ADR-20261115-1 统一壳）：档位状态机/拖拽/Back 分级/清焦点全部内化到
    // PanelScaffold，接入方只持 level 状态驱动 levelRequest 并消费 onLevelChange。
    var panelLevel by remember { mutableStateOf(PanelLevel.COLLAPSED) }

    fun setPickMode(m: String?) {
        val old = pickMode
        pickMode = if (old == m) null else m
        // 进入或退出测距模式都清打点（重测重新开始；退出不留残留折线）。
        // 注意必须用旧值判断：上行已把 pickMode 置 null，用新值判永远不清理（实测残留「500 m」）。
        if (m == "measure" || old == "measure") measurePoints = emptyList()
        // 测距/画线打点：面板收到底——操作条在地图底部就地保存（2026-12-24 用户需求）。
        if (pickMode == "measure" || pickMode == "sketch") {
            panelLevel = PanelLevel.HIDDEN
        }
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
        pickedPoint = true
    }

    fun measure() {
        // 多点测距（2026-12-22 用户裁决）：不限点数，逐段连线累加距离，与路线起终点无关。
        // 结果显示走 notice 胶囊（测距 tab 卡片已退役，measureView 仅存数据）：
        // 逐段距离 + 总距同列（distanceText 米→千米自适应）。
        if (measurePoints.size < 2) {
            notice = "已打 ${measurePoints.size} 点，继续点地图追加"; noticeOk = true
            return
        }
        var meters = 0.0
        val segs = mutableListOf<String>()
        for (i in 1 until measurePoints.size) {
            val a = measurePoints[i - 1]
            val b = measurePoints[i]
            val d = geoPort.distance(a.lat, a.lng, b.lat, b.lng).distanceMeters ?: 0.0
            meters += d
            segs += "第${i}段 " + GeoView(ok = true, distanceMeters = d).distanceText
        }
        val totalText = GeoView(ok = true, distanceMeters = meters).distanceText
        measureView = GeoView(ok = true, distanceMeters = meters)
        notice = "已打 ${measurePoints.size} 点：" + segs.joinToString("，") + "，总距 $totalText"
        noticeOk = true
        // 测距点集 → 相机 fit（对齐 geo.md「数据 → 地图映射」口径）。
        vm.fitToPoints(measurePoints)
    }

    fun readCompass() {
        Thread {
            // 首读竞态（2026-12-31 真机实证）：离场即 releaseCompass，重进页 wireCompass 注册后
            // 事件异步抵达，同步读 cachedCompass 必 null——短轮询等首个事件（≤600ms），
            // 超时仍 null 才落「无磁力计读数」；页内常驻监听后续读数即时。
            var heading: Double? = null
            repeat(6) {
                if (heading != null) return@repeat
                val r = try {
                    locationSensor.compass()
                } catch (e: Exception) {
                    Log.w(TAG, "罗盘读取异常: ${e.message}")
                    null
                }
                if (r != null) heading = r.heading else Thread.sleep(100)
            }
            scope.launch {
                compassText = heading?.let { "%.0f°".format(it) }  // 精度（±N°）不再进胶囊：宽度临界必折行
                    ?: "无磁力计读数"
                compassAzimuth = (heading ?: 0.0).toFloat()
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
                    // 失败分级（ui-rewrite #9）：按 lastFailure 分档提示，可自愈路径（权限/开关）优先明示。
                    val reason = locationSensor.lastFailure()?.reason
                    notice = when (reason) {
                        LocationFailureReason.NO_PERMISSION -> "定位不可用：未授予定位权限，请在系统设置授权后重试"
                        LocationFailureReason.SWITCH_OFF -> "定位不可用：系统定位开关未开启，开启后点「我的位置」重试"
                        LocationFailureReason.UNAVAILABLE -> "定位不可用：本机无可用定位源"
                        LocationFailureReason.NO_FIX, null -> "定位不可用：暂取不到位置，请到空旷处重试"
                    }
                    noticeOk = false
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

    // 标记池上画布（GCJ-02 单一口径直用；类别 → 色相染色；显隐同源过滤）。
    // soloGroupId 非空 = 仅显示此组（一键单组过滤，优先于逐组隐藏）；类别隐藏仍叠加。
    val visibleMarkers = markers.filter { m ->
        val groupVisible = if (soloGroupId != null) m.groupId == soloGroupId
        else m.groupId == null || m.groupId !in hiddenGroups
        groupVisible && (soloCategory == null || m.category.name == soloCategory) && m.category.name !in hiddenCategories
    }
    // 聚合泡泡（geo S3 §4.3）：低缩放（<13）按 ~220m 网格近邻聚合成带数字泡泡，
    // 防密集标记糊屏；放大回正常标记。纯本地分桶，无 SDK 依赖。
    val favoriteMarkers: List<MapMarker> = if (zoom < 13) {
        val cell = 0.002
        visibleMarkers.groupBy { Math.floor(it.lat / cell) to Math.floor(it.lng / cell) }
            .flatMap { (_, group) ->
                if (group.size == 1) {
                    group.map {
                        MapMarker(it.lat, it.lng, it.name, colorHue = categoryHue(it.category), glyph = categoryGlyph(it.category))
                    }
                } else {
                    listOf(
                        MapMarker(
                            group.map { it.lat }.average(), group.map { it.lng }.average(),
                            "×${group.size}", colorHue = categoryHue(group.first().category),
                            glyph = categoryGlyph(group.first().category),
                        ),
                    )
                }
            }
    } else {
        visibleMarkers.map { m ->
            MapMarker(
                m.lat, m.lng, m.name,
                colorHue = categoryHue(m.category),
                glyph = categoryGlyph(m.category),
                // 其他 = 未分类收藏点：不用圆底，收藏星本体直接渲染（2026-12-24 用户裁决）。
                bareGlyph = m.category == com.goodhub.goodtools.core.service.MarkerCategory.OTHER,
            )
        }
    }

    val pickLabel = when (pickMode) {
        "measure" -> "点击地图打点测距"
        "sketch" -> "手指在地图上描画，松开自动保存"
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
    // 照片层开关 → 图库 GPS 照片查询（挂 IO，queryGeoPhotos 内部 fail-closed）。
    LaunchedEffect(mapLayers.photo) {
        photoOverlays = if (mapLayers.photo) GeoPhotoLayer.queryGeoPhotos(context) else emptyList()
        if (mapLayers.photo && photoOverlays.isEmpty()) {
            notice = "图库中没有带拍摄定位的照片"; noticeOk = true
        }
    }

    // 面板档位（ADR-20261115-1 统一壳）：档位状态机/拖拽/Back 分级/清焦点全部内化到
    // PanelScaffold，接入方只持 level 状态驱动 levelRequest 并消费 onLevelChange。
    var geoBoxHeightPx by remember { mutableStateOf(0f) }
    val searchFocus = remember { FocusRequester() }
    // 收藏快照（B 方案）：草稿一旦成立不被后续点选覆盖；「收藏当前选点」/搜索菜单写入。
    var favoriteDraft by remember { mutableStateOf<PlaceView?>(null) }
    var favoriteDraftSource by remember { mutableStateOf<String?>(null) }
    // 建标弹框草稿（trip-plan §5 弹框化裁决）：落点坐标就地弹框录入，数据源头回归地图本体。
    var markerEntryDraft by remember { mutableStateOf<PlaceView?>(null) }
    // 逆地理反查公共入口（浮钮/长按两路径统一）：点图坐标 → AMapSearch 反查 200m 内 POI
    // 名称预填弹框；弱网 SDK 不回调时 3.5s 超时兜底（名称手动输，预填是增强非阻塞条件）。
    fun openMarkerDraftWithGeocode(lat: Double, lng: Double) {
        notice = "正在识别地点…"; noticeOk = false
        var answered = false
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        fun openDraft(pname: String, address: String?) {
            if (answered) return
            answered = true
            markerEntryDraft = PlaceView(name = pname, lat = lat, lng = lng, address = address)
            notice = null
        }
        handler.postDelayed({ openDraft("", null) }, 3500)
        val geocodeSearch = GeocodeSearch(context)
        geocodeSearch.setOnGeocodeSearchListener(object : GeocodeSearch.OnGeocodeSearchListener {
            override fun onRegeocodeSearched(result: RegeocodeResult?, code: Int) {
                val addr = result?.regeocodeAddress
                val poiName = addr?.pois?.firstOrNull() as? String
                val fallback = addr?.formatAddress?.substringBeforeLast("附近")
                openDraft(poiName ?: fallback ?: "", addr?.formatAddress)
            }

            override fun onGeocodeSearched(result: GeocodeResult?, code: Int) {
                // 正地理编码不在本链路（建标只做逆地理）。
            }
        })
        geocodeSearch.getFromLocationAsyn(
            RegeocodeQuery(LatLonPoint(lat, lng), 200f, GeocodeSearch.AMAP),
        )
    }
    GeoDeleteDialogs(
        pendingMarker = pendingDeleteMarker,
        pendingSketchId = pendingDeleteSketchId,
        pendingMeasureId = pendingDeleteMeasureId,
        sketches = sketches,
        measures = savedMeasures,
        onDismissMarker = { pendingDeleteMarker = null },
        onConfirmDeleteMarker = { doomed ->
            val r = markerPort.delete(doomed.id)
            if (r.ok) {
                refreshMarkers()
                notice = "已删除标记"; noticeOk = true
            } else {
                notice = r.message ?: "删除失败"; noticeOk = false
            }
            pendingDeleteMarker = null
        },
        onDismissSketch = { pendingDeleteSketchId = null },
        onConfirmDeleteSketch = { id ->
            val r = sketchPort.delete(id)
            if (r.ok) {
                refreshSketches()
                notice = "画线已删除"; noticeOk = true
            } else {
                notice = r.message ?: "画线删除失败"; noticeOk = false
            }
            pendingDeleteSketchId = null
        },
        onDismissMeasure = { pendingDeleteMeasureId = null },
        onConfirmDeleteMeasure = { id ->
            val r = measurePort.delete(id)
            if (r.ok) {
                refreshSavedMeasures()
                notice = "测距线已删除"; noticeOk = true
            } else {
                notice = r.message ?: "测距线删除失败"; noticeOk = false
            }
            pendingDeleteMeasureId = null
        },
    )
    if (showLayersPanel) {
        // 图层面板（自由标注 P1）：四层整层开关；照片行走 togglePhotoLayer（含权限流）。
        MapLayersDialog(
            layers = mapLayers,
            markerCount = markers.size,
            measureCount = savedMeasures.size,
            sketchCount = sketches.size,
            photoCount = photoOverlays.size,
            onChange = { mapLayers = it },
            onPhotoToggle = { togglePhotoLayer() },
            onDismiss = { showLayersPanel = false },
        )
    }
    markerEntryDraft?.let { entryDraft ->
        MarkerEntryDialog(
            draft = entryDraft,
            groups = groups,
            onDismiss = { markerEntryDraft = null },
            onAdd = { name, lat, lng, category, note, groupId, force ->
                // 顺手打点（geo S2）：录制会话活跃时保存自动带当前 trackId 关联。
                val r = markerPort.add(
                    name, lat, lng, category, note, groupId, force,
                    trackId = TrackRecordingSession.openTrackId,
                )
                if (r.ok) {
                    refreshMarkers()
                    notice = "已存入标记"; noticeOk = true
                }
                r
            },
        )
    }
    // 面板展开且在搜索 tab 时自动聚焦输入（face 点击 → 展开 → 键盘，一条动线）。
    LaunchedEffect(panelLevel, tab) {
        if (panelLevel >= PanelLevel.EXPANDED && tab == "search") {
            kotlinx.coroutines.delay(240)
            searchFocus.requestFocus()
        }
    }
    // 重点已聚焦字段不触发 onFocusChanged（BACK 降档后焦点残留），再点字段升不了档——
    // 键盘弹起 = 用户要输入，折叠档据此自动升展开档（2026-11-15 用户反馈「不搜索开不了搜索下功能」修复）。
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) {
        if (imeVisible && panelLevel == PanelLevel.COLLAPSED) panelLevel = PanelLevel.EXPANDED
    }

    // 安静纸面 spec §5：地图即页面——全屏画布为底，一切 UI 悬浮其上（无页头/无框线/无分栏）。
    // imePadding：adjustResize 纯遮盖机型上键盘会盖住面板表单（对齐 WeatherScreen 组合口径）。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .onSizeChanged { geoBoxHeightPx = it.height.toFloat() },
    ) {
        // 原生地图画布（Lite3dMap AAR，手势缩放/平移/点击选点）全屏打底；
        // lat/lng 须为 GCJ-02（LBS 选点与画布点击天然 GCJ-02，GPS 定位经
        // wgs84ToGcj02 转换后才入状态）。路线折线与收藏标记随状态重绘。
        // 已存测距落点序号圆标（复显）：逐条按色相分色、逐点带序号，与折线/段距标签配套；
        // 隐藏条目不渲染（与 measureLines 同一过滤口径）。
        val savedMeasureMarkers = savedMeasures
            .filter { mapLayers.measure }
            .mapIndexed { mi, m ->
                val hue = MEASURE_HUE_PALETTE[mi % MEASURE_HUE_PALETTE.size]
                m.points.mapIndexed { i, p ->
                    MapMarker(p.lat, p.lng, "测距${mi + 1}点${i + 1}", colorHue = hue, glyph = "${i + 1}")
                }
            }.flatten()
        AmapMapCanvas(
            lat = lat.toDoubleOrNull() ?: 39.9042,
            lng = lng.toDoubleOrNull() ?: 116.4074,
            zoomLevel = zoom,
            routePoints = if (pickMode == "measure") measurePoints.map { PortLatLng(it.lat, it.lng) } else emptyList(),
            // 照片层（用户裁决）：开关控制图库 GPS 照片按拍摄坐标上地图。
            photoOverlays = if (mapLayers.photo) photoOverlays else emptyList(),
            // 段距文字标签（§测距）：每段中点渲染距离文本，与 notice 逐段口径一致（GeoView.distanceText）。
            // 已存测距复显（2026-12-24 用户反馈）：折线复显时同样逐段带距离标签，优先用存下的 segTexts，
            // 旧数据（无 segTexts）回退现算；隐藏的条目不渲染。
            segmentLabels = savedMeasures.filter { mapLayers.measure }.flatMap { m ->
                m.points.zipWithNext().mapIndexed { i, (a, b) ->
                    val d = geoPort.distance(a.lat, a.lng, b.lat, b.lng).distanceMeters ?: 0.0
                    val text = m.segTexts.getOrNull(i)?.substringAfter("段 ")
                        ?: GeoView(ok = true, distanceMeters = d).distanceText
                    MapLabel((a.lat + b.lat) / 2, (a.lng + b.lng) / 2, text)
                }
            } + if (pickMode == "measure") {
                measurePoints.zipWithNext().mapIndexed { i, (a, b) ->
                    val d = geoPort.distance(a.lat, a.lng, b.lat, b.lng).distanceMeters ?: 0.0
                    MapLabel((a.lat + b.lat) / 2, (a.lng + b.lng) / 2, GeoView(ok = true, distanceMeters = d).distanceText)
                }
            } else emptyList(),
            // 测距打点不动相机：视野由 fitToPoints/手势掌控，避免每打一点被拽回上次选点位。
            followCamera = pickMode != "measure",
            // 测距模式隐藏「选点」marker：上次选点残留 + 打点序列会误导为多打一点（用户实测反馈）。
            // 默认进场（未经用户选点）也不显示：初始占位坐标的选点图标是噪音（用户实测反馈）。
            markerTitle = if (lat.toDoubleOrNull() != null && pickedPoint && pickMode != "measure") "选点" else null,
            markers = (if (mapLayers.markers) favoriteMarkers else emptyList()) + savedMeasureMarkers + (
                if (pickMode == "measure") {
                    // 测距打点可视化：每个落点一枚带序号的附加标记（点与点折线由 routePoints 承载）。
                    // 专属琥珀色序号圆标（glyph 机制）：与定位蓝点、类别标记、选点红 Pin 均区分。
                    measurePoints.mapIndexed { i, p -> MapMarker(p.lat, p.lng, "打点${i + 1}", colorHue = 45f, glyph = "${i + 1}") }
                } else emptyList()
                ),
            // 已存测距结果折线（整层开关 + 点线删除）：id 填入供点选反查。
            measureLines = savedMeasures
                .filter { mapLayers.measure }
                .mapIndexed { i, m ->
                    MapPolylineSegment(
                        points = m.points.map { PortLatLng(it.lat, it.lng) },
                        color = MEASURE_LINE_PALETTE[i % MEASURE_LINE_PALETTE.size].toInt(),
                        id = m.id,
                    )
                },
            // 已存徒手线（自由标注③，多层同显）：与测距折线同一色相盘逐条取色。
            sketchMode = pickMode == "sketch",
            onSketchStroke = { stroke ->
                if (stroke.size >= 2) saveSketchStroke(stroke)
            },
            sketchLines = sketches
                .filter { mapLayers.sketch }
                .mapIndexed { i, s ->
                    MapPolylineSegment(
                        points = s.points.map { PortLatLng(it.lat, it.lng) },
                        color = MEASURE_LINE_PALETTE[i % MEASURE_LINE_PALETTE.size].toInt(),
                        id = s.id,
                    )
                },
            onLineClick = { seg ->
                // 点线删除（自由标注③/测距图层化）：点中已存线弹删除确认；选点模式下不抢手势。
                // 按 id 归属路由到测距/画线（画布只认段，不认业务类型）。
                if (pickMode == null) {
                    when {
                        savedMeasures.any { it.id == seg.id } -> pendingDeleteMeasureId = seg.id
                        sketches.any { it.id == seg.id } -> pendingDeleteSketchId = seg.id
                    }
                }
            },
            myLocation = if (myLat != null && myLng != null) {
                PortLatLng(myLat!!.toDouble(), myLng!!.toDouble())
            } else null,
            onMapClick = { clickLat, clickLng ->
                val point = GeoPoint(clickLat, clickLng)
                when (pickMode) {
                    "measure" -> {
                        // 多点测距（2026-12-22 用户裁决）：不限点数，逐段连线累加距离。
                        measurePoints = measurePoints + point
                        measure()
                    }
                    else -> {
                        // 无选点模式：画布点击即选点（GCJ-02 原生坐标，与 LBS 选点同轨道）。
                        vm.setLat("%.6f".format(clickLat))
                        vm.setLng("%.6f".format(clickLng))
                        pickedPoint = true
                        notice = null
                        // 点图切换（2026-11-15）：面板可见 → 隐藏到 100% 纯地图；
                        // 隐藏态 → 唤回超折叠底栏。选点 marker 留图上。
                        if (panelLevel == PanelLevel.HIDDEN) {
                            panelLevel = PanelLevel.COLLAPSED
                        } else {
                            panelLevel = PanelLevel.HIDDEN
                        }
                    }
                }
            },
            onMapLongClick = { longLat, longLng ->
                // 长按快捷建标（§3.1 触发①）：长按即落点弹框（与点图落点共用逆地理预填）。
                // 选点模式（准星/测距）下忽略：长按/POI 不得打断打点流程（用户实测反馈）。
                if (pickMode == null) openMarkerDraftWithGeocode(longLat, longLng)
            },
            onMarkerClick = { clicked ->
                // 点选删除手势（自由标注⑥）：点中用户标记弹删除确认；选点模式下不抢手势。
                // 画布回调只有渲染投影（lat/lng/title），按坐标+名称回查原始标记拿 id。
                if (pickMode == null) {
                    pendingDeleteMarker = markers.firstOrNull {
                        it.lat == clicked.lat && it.lng == clicked.lng && it.name == clicked.title
                    }
                }
            },
            onPoiClick = { poiTitle, poiLat, poiLng ->
                // 点中「xx公园」等地物（完整版原生 POI 点击）：名称即时预填弹框，无需反查。
                // 选点模式（准星/测距）下忽略：POI 热区不得拦截点图打点（用户实测反馈）。
                if (pickMode == null) {
                    markerEntryDraft = PlaceView(name = poiTitle, lat = poiLat, lng = poiLng, address = null)
                    notice = null
                }
            },
            onZoomChanged = { vm.setZoom(it) },
            onBearingChanged = { mapBearing = it },
            northResetTick = northResetTick,
            modifier = Modifier.fillMaxSize(),
        )
        // 暗色适配蒙层已移除（2026-12-22 用户反馈「刚进入地图被加了一层蒙版」）：
        // MAP_TYPE_NIGHT 未在模拟器生效时，10% surface 罩层即成纯压暗；夜间转暗
        // 已由瓦片层承担（AmapMapCanvas.mapType = MAP_TYPE_NIGHT），无需二次罩层。
        // 底部悬浮元素（比例尺/浮钮列）跟随面板档位：隐藏档沉底（地图沉浸）、
        // peek 档上移到面板顶之上；展开档不抬升——由面板按 z 序覆盖（表单模式
        // 地图控件无意义，经典行为）。键盘弹起 Box 收缩时若按展开档抬升，
        // 负空间会把浮钮顶出屏幕顶部（2026-11-14 真机截屏发现的布局溢出）。
        val panelOffset = if (panelLevel == PanelLevel.HIDDEN) 0.dp else AppDimens.space96
        // 比例尺（左下，对齐基线 _buildScaleBar）：墨卡托换算取整到 1/2/5×10ⁿ。
        ScaleBar(
            mapLat = lat.toDoubleOrNull() ?: 39.9042,
            zoom = zoom,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = AppDimens.space12, bottom = panelOffset + AppDimens.space12),
        )
        // 右下浮钮列（2026-11-14 收敛 + 图标语义）：「我的位置」退役——地图已常驻蓝点
        // + 呼吸光圈，标签「我的位置」与动作「重新居中」三重错位；方向族箭头退役
        // （上箭头≠指北、下箭头≠缩小），罗盘针/加减对，图标即动作本身。
        // 准星打点模式（geo S1）：隐藏其他浮钮防误触（§4.5 交互裁决）。
        // 面板展开档时浮钮列被面板覆盖——表单模式地图控件无意义，经典行为。
        GeoFloatingControls(
            pickMode = pickMode,
            measureView = measureView,
            measurePointCount = measurePoints.size,
            panelOffset = panelOffset,
            onCancelMeasure = { setPickMode("measure") },
            onClearMeasure = { measurePoints = emptyList(); measureView = null },
            onSaveMeasure = { saveCurrentMeasure() },
            onExitSketch = { setPickMode("sketch") },
            onRecordTrack = {
                // 录制入口（geo S2）：track_start 经 dispatchUser（单开互斥校验在 Actor），
                // 成功即拉起前台采集服务；失败（重复开）回 notice 不静默。
                // 权限守卫（§4.2 fail-closed）：location FGS 在 Android 14 要求运行时
                // 定位权限已授予——未授权拒录并提示，不伪造轨迹也不让服务崩。
                val granted = context.checkSelfPermission(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notice = "轨迹录制需要定位权限（先在顶部提示条授权）"; noticeOk = false
                } else {
                    val r = trackPort.start()
                    if (r.ok) {
                        TrackRecordingSession.state = TrackRecordingSession.State.RECORDING
                        notice = "轨迹录制已开始"; noticeOk = true
                    } else {
                        notice = "${r.errorCode}：${r.message}"; noticeOk = false
                    }
                }
            },
            onRelocate = {
                // 重新居中（2026-12-24 用户裁决：准星打点退役，浮钮换回定位入口）：
                // 已有定位点直接回相机，没有则触发一次定位。
                if (myLat != null && myLng != null) {
                    vm.setLat(myLat!!)
                    vm.setLng(myLng!!)
                } else {
                    locateMe()
                }
            },
            onSketch = { setPickMode("sketch") },
            onMeasure = { setPickMode("measure") },
            onNorthReset = { northResetTick++; readCompass() },
            onZoomIn = { vm.setZoom((zoom + 1f).coerceAtMost(18f)) },
            onZoomOut = { vm.setZoom((zoom - 1f).coerceAtLeast(3f)) },
            onPhotoLayer = { togglePhotoLayer() },
            onLayers = { showLayersPanel = true },
        )
        GeoTrackOverlay(
            active = sessionState != TrackRecordingSession.State.IDLE,
            sessionState = sessionState,
            sessionDistance = sessionDistance,
            sessionPoints = sessionPoints,
            sessionElapsed = sessionElapsed,
            panelOffset = panelOffset,
            showUnclosed = pickMode != "measure",
            unclosedTrack = unclosedTrack,
            onPauseResume = {
                if (sessionState == TrackRecordingSession.State.RECORDING) trackPort.pause() else trackPort.resume()
            },
            onStamp = {
                // 顺手打点（geo S2）：就地弹框，保存自动带当前 trackId 关联（onAdd 回调侧取会话态）。
                myLat?.let { mLat -> myLng?.let { mLng -> openMarkerDraftWithGeocode(mLat.toDouble(), mLng.toDouble()) } }
            },
            onStop = {
                val r = trackPort.stop()
                if (r.ok) {
                    TrackRecordingSession.reset()
                    notice = "轨迹已保存"; noticeOk = true
                } else {
                    notice = "${r.errorCode}：${r.message}"; noticeOk = false
                }
            },
            onResumeTrack = { t ->
                // 恢复语义按遗留状态分派：PAUSED 走 track_resume（经网关）；
                // RECORDING（进程被杀遗留）本就是录制态，直接重拉采集服务续采。
                if (t.status == TrackStatus.PAUSED) {
                    val r = trackPort.resume()
                    if (!r.ok) {
                        notice = "${r.errorCode}：${r.message}"; noticeOk = false
                        return@GeoTrackOverlay
                    }
                }
                TrackRecordingSession.state = TrackRecordingSession.State.RECORDING
                TrackRecordingSession.openTrackId = t.id
                TrackRecordingService.start(context)
            },
            onSaveTrack = { t ->
                val r = trackPort.stop()
                if (r.ok) {
                    notice = "轨迹已保存"; noticeOk = true
                    TrackRecordingSession.reset()
                }
            },
            onDeleteTrack = { t ->
                trackPort.delete(t.id)
                TrackRecordingSession.reset()
            },
        )
        // 左上返回浮钮（替代 PageHeader——地图页无标题无副标）。
        if (showBack) {
            RoundIconButton(
                Icons.AutoMirrored.Filled.ArrowBack,
                "返回",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(AppDimens.space12),
            ) { onBack() }
        }
        // 顶部悬浮层：状态胶囊 + 权限引导卡（有话才出现）——组合抽离至 GeoTopOverlay。
        GeoTopOverlay(
            statusText = statusText,
            mapBearing = mapBearing,
            compassText = compassText,
            compassAzimuth = compassAzimuth,
            pickActive = pickMode != null,
            onExitPick = { pickMode = null },
            notice = notice,
            noticeOk = noticeOk,
        )
        // 底部功能面板浮层（安静纸面 spec §5）：沉底浮于地图之上，非分栏；
        // 展开状态受搜索门面/次级入口驱动（requestedExpanded 路由）。
        PanelScaffold(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
            // 统一壳（ADR-20261115-1）：档位状态机/拖拽/Back 分级/清焦点全部内化到壳，
            // 接入方只注入超折叠细栏（搜索字段）与展开档内容（图标行 + 功能卡）。
            fullHeightPx = geoBoxHeightPx,
            levelRequest = panelLevel,
            onLevelChange = { panelLevel = it },
            collapsedBar = {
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
                                panelLevel = PanelLevel.EXPANDED
                            }
                        }
                        .focusRequester(searchFocus)
                        .testTag("geo_search_field"),
                )
            },
        ) {
            // 次级入口行（expandedContent 档位语义：仅展开/全屏档组合，细栏档自动缺席）；
            // 入口不砍——搜索框聚焦即升档，或把手上拖。
            Spacer(Modifier.height(AppDimens.space8))
            Row(modifier = Modifier.fillMaxWidth()) {
                for ((label, key, icon) in SECONDARY_ENTRIES) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClickLabel = label) {
                                vm.setTab(key)
                                panelLevel = PanelLevel.EXPANDED
                            }
                            .padding(vertical = AppDimens.space4),
                    ) {
                        Icon(icon, contentDescription = null, tint = if (tab == key) AppPalette.l1Info else AppPalette.onSurfaceVariant, modifier = Modifier.size(AppDimens.space20))
                        Text(label, style = AppType.micro, color = if (tab == key) AppPalette.l1Info else AppPalette.textMuted)
                    }
                }
            }
            AppDivider()
            // 功能卡片区（expandedContent 档位语义：细栏档只露门面，卡片仅展开/全屏档）。
            val currentFavoriteNotice = favoriteNotice
            if (currentFavoriteNotice != null) {
                Text(currentFavoriteNotice, style = AppType.micro, color = AppPalette.textMuted)
            }
            when (tab) {
                "search" -> GeoSearchCard(
                    view = searchView,
                    loading = searching,
                    onPick = { place -> pick(place) },
                    onOpenSettings = onOpenSettings,
                    onFavorite = { place ->
                        // 收藏此地点（2026-12-22 裁决：收藏只在地图触发）：搜索结果直接弹
                        // 收藏框预填名称/地址/坐标，与地图长按/POI 点击共用同一弹框。
                        markerEntryDraft = place
                        notice = null
                    },
                )
                "favorite" -> GeoMarkerCard(
                    markers = markers,
                    groups = groups,
                    hiddenGroups = hiddenGroups,
                    hiddenCategories = hiddenCategories,
                    onToggleGroup = { id ->
                        hiddenGroups = if (id in hiddenGroups) hiddenGroups - id else hiddenGroups + id
                    },
                    soloGroupId = soloGroupId,
                    onSoloGroup = { soloGroupId = it },
                    soloCategoryId = soloCategory,
                    onSoloCategory = { soloCategory = it },
                    onToggleCategory = { name ->
                        hiddenCategories = if (name in hiddenCategories) hiddenCategories - name else hiddenCategories + name
                    },
                    lat = lat,
                    lng = lng,
                    draft = favoriteDraft,
                    draftSource = favoriteDraftSource,
                    onUseCurrentPick = {
                        val latValue = lat.toDoubleOrNull()
                        val lngValue = lng.toDoubleOrNull()
                        if (latValue != null && lngValue != null) {
                            favoriteDraft = PlaceView(name = "", lat = latValue, lng = lngValue, address = null)
                            favoriteDraftSource = "map"
                        }
                    },
                    onAdd = { name, latValue, lngValue, category, groupId, note, force ->
                        val r = markerPort.add(name, latValue, lngValue, category, note, groupId, force)
                        refreshMarkers()
                        r
                    },
                    onUpdate = { id, fields ->
                        val r = markerPort.update(id, fields)
                        refreshMarkers()
                        r
                    },
                    onDelete = { id ->
                        val r = markerPort.delete(id)
                        refreshMarkers()
                        r
                    },
                    onGroupAdd = { name ->
                        val r = markerPort.groupAdd(name)
                        refreshMarkers()
                        r
                    },
                    onPick = { pickLat, pickLng, name ->
                        vm.setLat(pickLat.toString())
                        vm.setLng(pickLng.toString())
                        pickedPoint = true
                        notice = if (name.isNotBlank()) "已选点：$name" else null
                    },
                    myLocation = if (myLat != null && myLng != null) {
                        Pair(myLat!!.toDouble(), myLng!!.toDouble())
                    } else null,
                )
                // 测距 tab（2026-12-25）：离线地图管理；图层开关唯一入口 = 浮钮 Layers 弹窗；
                // 行程 tab 已退役（2026-12-24 行程功能整体移除）。
                "measure" -> Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space12)) {
                    GeoOfflineMapCard(port = offlineMapPort)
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

/**
 * 删除确认三连弹框（标记/画线/测距）：从 GeoScreen 主体抽离（性能调优拆分）。
 * 纯展示组件——删除动作与 notice 置位由调用方回调承载，本组件不碰端口。
 */
@Composable
private fun GeoDeleteDialogs(
    pendingMarker: GeoMarker?,
    pendingSketchId: String?,
    pendingMeasureId: String?,
    sketches: List<SavedSketch>,
    measures: List<SavedMeasure>,
    onDismissMarker: () -> Unit,
    onConfirmDeleteMarker: (GeoMarker) -> Unit,
    onDismissSketch: () -> Unit,
    onConfirmDeleteSketch: (String) -> Unit,
    onDismissMeasure: () -> Unit,
    onConfirmDeleteMeasure: (String) -> Unit,
) {
    pendingSketchId?.let { doomedId ->
        // 点线删除确认（自由标注③）：地图上点中画线即弹，确认后走 dispatchUser 删除。
        val doomed = sketches.firstOrNull { it.id == doomedId }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissSketch,
            title = { Text("删除画线") },
            text = { Text(doomed?.let { "删除这根画线（${it.lengthText.ifEmpty { "未计长" } }）？" } ?: "删除这根画线？") },
            confirmButton = {
                TextButton(onClick = { onConfirmDeleteSketch(doomedId) }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = onDismissSketch) { Text("取消") }
            },
        )
    }
    pendingMeasureId?.let { doomedId ->
        // 点线删除确认（测距图层化）：与画线同口径，确认后走 dispatchUser 删除。
        val doomed = measures.firstOrNull { it.id == doomedId }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissMeasure,
            title = { Text("删除测距") },
            text = { Text(doomed?.let { "删除这根测距线（${it.distanceText}）？" } ?: "删除这根测距线？") },
            confirmButton = {
                TextButton(onClick = { onConfirmDeleteMeasure(doomedId) }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = onDismissMeasure) { Text("取消") }
            },
        )
    }
    pendingMarker?.let { doomed ->
        // 删除确认（写门禁同构：写路径组装命令交 dispatchUser，UI 不碰 store 写）。
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissMarker,
            title = { Text("删除标记") },
            text = { Text("删除「${doomed.name}」？删除后不可恢复。") },
            confirmButton = {
                TextButton(onClick = { onConfirmDeleteMarker(doomed) }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = onDismissMarker) { Text("取消") }
            },
        )
    }
}

/**
 * 右下浮钮列 + 测距/画线态底栏：从 GeoScreen 主体抽离（性能调优拆分）。
 * pickMode = null 时渲染主按钮列；measure/sketch 档渲染各自的操作底栏。
 */
@Composable
private fun BoxScope.GeoFloatingControls(
    pickMode: String?,
    measureView: GeoView?,
    measurePointCount: Int,
    panelOffset: androidx.compose.ui.unit.Dp,
    onCancelMeasure: () -> Unit,
    onClearMeasure: () -> Unit,
    onSaveMeasure: () -> Unit,
    onExitSketch: () -> Unit,
    onRecordTrack: () -> Unit,
    onRelocate: () -> Unit,
    onSketch: () -> Unit,
    onMeasure: () -> Unit,
    onNorthReset: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onPhotoLayer: () -> Unit,
    onLayers: () -> Unit,
) {
    if (pickMode == "measure") {
        // 测距打点态底栏（2026-12-24 用户需求：打完直接保存）：总距 + 保存/清除/取消就地操作，
        // 不用再展开面板找保存按钮。面板在打点激活时已收到隐藏档（同准星模式）。
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(AppDimens.space12),
        ) {
            val mv = measureView
            if (mv != null && mv.ok) {
                Text(
                    mv.distanceText,
                    style = AppType.titleSmall,
                    color = AppPalette.onSurface,
                    modifier = Modifier
                        .background(
                            AppPalette.surfaceRaised.copy(alpha = 0.72f),
                            RoundedCornerShape(AppDimens.space20),
                        )
                        .padding(horizontal = AppDimens.space12, vertical = AppDimens.space4),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onCancelMeasure,
                    modifier = Modifier.weight(1f),
                ) { Text("取消") }
                androidx.compose.material3.OutlinedButton(
                    onClick = onClearMeasure,
                    modifier = Modifier.weight(1f),
                ) { Text("清除") }
                androidx.compose.material3.Button(
                    onClick = onSaveMeasure,
                    enabled = measurePointCount >= 2,
                    modifier = Modifier.weight(1f),
                ) { Text("保存") }
            }
        }
    } else if (pickMode == "sketch") {
        // 画线态底栏（自由标注③）：只有退出按钮——松手即自动保存，无需保存/清除。
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(AppDimens.space12),
        ) {
            androidx.compose.material3.OutlinedButton(
                onClick = onExitSketch,
                modifier = Modifier.weight(1f),
            ) { Text("退出画线") }
        }
    } else {
        Column(
            verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = AppDimens.space12, bottom = panelOffset + AppDimens.space12),
        ) {
            if (TrackRecordingSession.state == TrackRecordingSession.State.IDLE) {
                RoundIconButton(Icons.Filled.FiberManualRecord, "录制轨迹", onClick = onRecordTrack)
            }
            RoundIconButton(Icons.Filled.GpsFixed, "回到当前定位位置", onClick = onRelocate)
            // 画线入口（自由标注③）：进画线模式，地图手势禁用、覆盖层采集指迹，
            // 松手即自动保存（RDP 抽稀在内核落库前下沉）。
            RoundIconButton(Icons.Filled.Edit, "徒手画线（手指描画）", onClick = onSketch)
            // 测距入口收敛到地图本体（2026-12-22 用户裁决）：点浮钮激活打点模式，点图 2 点出距离。
            RoundIconButton(Icons.Filled.Straighten, "测距（点图打点）", onClick = onMeasure)
            RoundIconButton(Icons.Filled.Navigation, "指北重置", onClick = onNorthReset)
            RoundIconButton(Icons.Filled.Add, "放大", onClick = onZoomIn)
            RoundIconButton(Icons.Filled.Remove, "缩小", onClick = onZoomOut)
            // 照片层开关（用户裁决）：图库 GPS 照片按拍摄坐标上地图，一指切换。
            RoundIconButton(Icons.Filled.PhotoLibrary, "照片层", onClick = onPhotoLayer)
            RoundIconButton(Icons.Filled.Layers, "地图图层", onClick = onLayers)
        }
    }
}

/**
 * 轨迹录制悬浮层：录制态胶囊（耗时/里程/点数 + 暂停/打点/结束）与
 * 未闭合会话恢复提示条（恢复/保存/丢弃三选一）。从 GeoScreen 主体抽离（性能调优拆分）。
 */
@Composable
private fun BoxScope.GeoTrackOverlay(
    active: Boolean,
    sessionState: TrackRecordingSession.State,
    sessionDistance: Double,
    sessionPoints: Int,
    sessionElapsed: Long,
    panelOffset: androidx.compose.ui.unit.Dp,
    showUnclosed: Boolean,
    unclosedTrack: GeoTrack?,
    onPauseResume: () -> Unit,
    onStamp: () -> Unit,
    onStop: () -> Unit,
    onResumeTrack: (GeoTrack) -> Unit,
    onSaveTrack: (GeoTrack) -> Unit,
    onDeleteTrack: (GeoTrack) -> Unit,
) {
    if (active) {
        // 录制态胶囊（geo S2 §4.5）：耗时/里程/点数等宽 + 暂停/打点/结束（单色纪律零豁免——
        // 状态点用形状区分：录制实心 onSurface / 暂停 textMuted）；贴底部安全区上方不挡主视野。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = panelOffset + AppDimens.space12)
                .background(
                    AppPalette.surfaceRaised.copy(alpha = 0.85f),
                    RoundedCornerShape(AppDimens.space20),
                )
                .padding(horizontal = AppDimens.space12, vertical = AppDimens.space8),
        ) {
            Box(
                modifier = Modifier
                    .size(AppDimens.space12)
                    .background(
                        if (sessionState == TrackRecordingSession.State.RECORDING) {
                            AppPalette.onSurface
                        } else {
                            AppPalette.textMuted
                        },
                        RoundedCornerShape(AppDimens.space6),
                    ),
            )
            Text(
                "%02d:%02d  %s  %d 点".format(
                    sessionElapsed / 60,
                    sessionElapsed % 60,
                    GeoView(ok = true, distanceMeters = sessionDistance).distanceText,
                    sessionPoints,
                ),
                style = AppType.compact,
                color = AppPalette.onSurface,
            )
            TextButton(onClick = onPauseResume) {
                Text(if (sessionState == TrackRecordingSession.State.RECORDING) "暂停" else "继续")
            }
            TextButton(onClick = onStamp) { Text("打点") }
            TextButton(onClick = onStop) { Text("结束") }
        }
    } else if (showUnclosed) {
        // 未闭合会话恢复提示条（§4.5 非阻断）：恢复/保存/丢弃三选一，不弹全屏警报。
        unclosedTrack?.let { t ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = panelOffset + AppDimens.space12)
                    .background(
                        AppPalette.surfaceRaised.copy(alpha = 0.85f),
                        RoundedCornerShape(AppDimens.space20),
                    )
                    .padding(horizontal = AppDimens.space12, vertical = AppDimens.space4),
            ) {
                Text(
                    "上次轨迹（${t.title}）未结束",
                    style = AppType.micro,
                    color = AppPalette.onSurface,
                )
                TextButton(onClick = { onResumeTrack(t) }) { Text("恢复", color = AppPalette.l1Info) }
                TextButton(onClick = { onSaveTrack(t) }) { Text("保存", color = AppPalette.l1Info) }
                TextButton(onClick = { onDeleteTrack(t) }) { Text("丢弃", color = AppPalette.danger) }
            }
        }
    }
}

/**
 * 顶部悬浮层：定位权限引导卡 + 方位胶囊 + 状态胶囊（选点/定位/notice）。从 GeoScreen 主体抽离（性能调优拆分）。
 * 空闲默认态整体不渲染（无文本且地图未旋转时无残留）。
 */
@Composable
private fun GeoTopOverlay(
    statusText: String,
    mapBearing: Float,
    compassText: String?,
    compassAzimuth: Float,
    pickActive: Boolean,
    notice: String?,
    noticeOk: Boolean,
    onExitPick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = AppDimens.space12, start = AppDimens.space12, end = AppDimens.space12),
    ) {
        val context = androidx.compose.ui.platform.LocalContext.current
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

        // 方位胶囊（罗盘死状态裁决 A 2026-12-30）：磁力计方位常显——指北 needle 仅旋转态出现，
        // 本胶囊是 heading 的唯一 UI 消费面；无读数（无磁力计）不渲染，空闲态仍遵守无噪音口径。
        compassText?.let { heading ->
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
                        .padding(horizontal = AppDimens.space12, vertical = AppDimens.space8),
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = "指北方向，方位角 $heading",
                        tint = AppPalette.l1Info,
                        modifier = Modifier
                            .size(AppDimens.space16)
                            .graphicsLayer { rotationZ = -compassAzimuth },
                    )
                    Text(heading, style = AppType.telemetry, color = AppPalette.onSurface)
                }
            }
        }

        // 顶部状态胶囊：无文本且地图未旋转时空胶囊残留一圈底色，直接隐藏。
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
                            enabled = pickActive,
                            onClickLabel = "退出选点模式",
                            role = Role.Button,
                        ) { onExitPick() }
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
}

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


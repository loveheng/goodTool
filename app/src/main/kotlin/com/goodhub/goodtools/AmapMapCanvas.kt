// 高德原生地图画布（Lite3dMap 三合一 AAR）：AndroidView 包 MapView，
// 随组合生命周期走 onCreate/onResume/onPause/onDestroy。
// 能力面：相机跟随选点 + 选点标记 + 路线 Polyline 叠加 + 附加标记（收藏等）+
// 手势（捏合缩放/平移由 SDK 原生承载，缩放回报回写状态）+ 点击选点 + 指北重置。
// 坐标系注意：高德地图渲染要求 GCJ-02——LBS 搜索结果天然是 GCJ-02 可直用；
// GPS（WGS-84）读数须经 `CoordConvert.wgsToGcj` 转换后再传入本画布。
// UNCERTAIN: [2026-11-10] 真机未复验（渲染/相机/手势/折线手感），设备到位走查后删标。
package com.goodhub.goodtools

import android.graphics.Color
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.Circle
import com.amap.api.maps.model.CircleOptions
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.PolylineOptions
import com.goodhub.goodtools.core.ports.PortLatLng
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.pow

/** 路线折线颜色（信息蓝；色源收编 AppPalette.mapRouteBlue token，透明度由绘制层承担）。 */
private val ROUTE_RGB = AppPalette.mapRouteBlue.let {
    Triple((it.red * 255).toInt(), (it.green * 255).toInt(), (it.blue * 255).toInt())
}
private val ROUTE_LINE_COLOR = Color.argb(235, ROUTE_RGB.first, ROUTE_RGB.second, ROUTE_RGB.third)

/** 蓝点呼吸光圈基色（同信息蓝族）：透明度随相位变化，半径随相位胀缩。 */
private const val RING_RGB = (30 shl 16) or (136 shl 8) or 229

/** 呼吸光圈缓动（对齐全仓 EaseOut 口径：CubicBezier(0,0,0.2,1)，禁 Spring）。 */
private val BreathEasing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

/** 画布附加标记（收藏点等）；坐标须为 GCJ-02。 */
data class MapMarker(val lat: Double, val lng: Double, val title: String)

@Composable
fun AmapMapCanvas(
    lat: Double,
    lng: Double,
    zoomLevel: Float = 14f,
    /** 选点标记标题；null = 不打标记（纯浏览）。 */
    markerTitle: String? = null,
    /** 路线折线点序列（GCJ-02）；非空即叠加 Polyline。 */
    routePoints: List<PortLatLng> = emptyList(),
    /** 附加标记（收藏点等，GCJ-02）。 */
    markers: List<MapMarker> = emptyList(),
    /** 我的位置（GCJ-02）：非空即落蓝点 + 呼吸光圈（对齐基线 _MyLocationDot 口径）。 */
    myLocation: PortLatLng? = null,
    /** 画布点击（GCJ-02）；null = 不响应选点。 */
    onMapClick: ((Double, Double) -> Unit)? = null,
    /** 相机缩放回报（手势捏合后回写状态）；null = 不回写。 */
    onZoomChanged: ((Float) -> Unit)? = null,
    /** 相机 bearing 回报（旋转手势后回写状态，驱动指北针）；null = 不回写。 */
    onBearingChanged: ((Float) -> Unit)? = null,
    /** 指北重置触发计数：递增即把 bearing 归零（0 = 北向上）。 */
    northResetTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clickCallback = rememberUpdatedState(onMapClick)
    val zoomCallback = rememberUpdatedState(onZoomChanged)
    val mapView = remember {
        MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }
    var amap by remember { mutableStateOf<AMap?>(null) }
    // 相机实际缩放（监听回报）：状态缩放与相机一致时跳过程序化 moveCamera，
    // 防「手势捏合回报 → 状态更新 → 相机回写」回环打断手势。
    var cameraZoom by remember { mutableFloatStateOf(-1f) }
    // 呼吸光圈 Circle 句柄：由图层重绘效果创建（map.clear() 会清掉它，重绘时重建），
    // 呼吸动画效果每帧更新其半径与描边透明度。
    var breathCircle by remember { mutableStateOf<Circle?>(null) }
    val bearingCallback = rememberUpdatedState(onBearingChanged)

    AndroidView(factory = {
        mapView.apply { onCreate(null) }
    }, modifier = modifier.semantics {
        contentDescription = "交互地图画布：可拖动平移、双指捏合缩放、双指旋转与点击选点"
    })

    DisposableEffect(Unit) {
        // Lite 版 MapView 无同步 getMap()，只有 getMapAsyn 回调——就绪后才置 amap 并挂监听。
        mapView.getMapAsyn { ready ->
            amap = ready
            // 夜间地图样式（2026-11-14 经典化裁决）：app 锁暗色主题，浅色瓦片与 UI 割裂——
            // MAP_TYPE_NIGHT 从瓦片层根上转暗， GeoScreen 的暗色蒙层随之减压（22%→10%）。
            ready.mapType = AMap.MAP_TYPE_NIGHT
            // 旋转手势开启（基线 InteractionOptions.rotate 对齐）；bearing 回报驱动指北针。
            ready.uiSettings.isRotateGesturesEnabled = true
            ready.setOnMapClickListener { point ->
                clickCallback.value?.invoke(point.latitude, point.longitude)
            }
            ready.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
                // 旋转中实时回报 bearing（指北针跟手）；缩放仍以落定值为准。
                override fun onCameraChange(position: CameraPosition?) {
                    position ?: return
                    bearingCallback.value?.invoke(position.bearing)
                }
                override fun onCameraChangeFinish(position: CameraPosition?) {
                    position ?: return
                    cameraZoom = position.zoom
                    bearingCallback.value?.invoke(position.bearing)
                    zoomCallback.value?.invoke(position.zoom)
                }
            })
        }
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDestroy()
        }
    }

    // 图层重绘 + 选点跟随：标记 / 折线 / 附加标记一次重画，相机平移到选点。
    // 手势平移不改 lat/lng 状态，不会触发本效果（不与用户抢相机）。
    LaunchedEffect(amap, lat, lng, markerTitle, markers, routePoints) {
        val map = amap ?: return@LaunchedEffect
        val target = LatLng(lat, lng)
        map.clear()
        if (markerTitle != null) {
            map.addMarker(MarkerOptions().position(target).title(markerTitle))
        }
        for (marker in markers) {
            map.addMarker(MarkerOptions().position(LatLng(marker.lat, marker.lng)).title(marker.title))
        }
        if (routePoints.isNotEmpty()) {
            map.addPolyline(
                PolylineOptions()
                    .addAll(routePoints.map { LatLng(it.lat, it.lng) })
                    .width(10f)
                    .color(ROUTE_LINE_COLOR),
            )
        }
        // 呼吸光圈随重绘重建（map.clear() 已清掉旧 Circle 句柄指向的图层）；
        // 半径/透明度初值由呼吸动画效果接管，这里只占位。
        breathCircle = if (myLocation != null) {
            map.addCircle(
                CircleOptions()
                    .center(LatLng(myLocation.lat, myLocation.lng))
                    .radius(80.0)
                    .strokeWidth(6f)
                    .strokeColor(Color.argb(90, ROUTE_RGB.first, ROUTE_RGB.second, ROUTE_RGB.third))
                    .fillColor(Color.TRANSPARENT),
            )
        } else {
            null
        }
        map.moveCamera(CameraUpdateFactory.newLatLng(target))
    }

    // 蓝点呼吸光圈（对齐基线 _MyLocationDot：1600ms 往复，EaseOut，半径胀缩 + 描边渐隐）。
    // 相位驱动与 Circle 写入分双协程：写入协程每帧读最新 phase/breathCircle/cameraZoom，
    // 防止更新落在往复完成之后导致视觉静态（真机走查发现的实际缺陷，2026-11-12 修复）。
    // 半径按「像素目标 × 米/像素」换算：视觉尺寸不随缩放级别跳变。
    LaunchedEffect(amap, myLocation, breathCircle) {
        val loc = myLocation ?: return@LaunchedEffect
        val phase = Animatable(0f)
        launch {
            while (true) {
                phase.animateTo(1f, tween(1600, easing = BreathEasing))
                phase.animateTo(0f, tween(1600, easing = BreathEasing))
            }
        }
        while (true) {
            val v = phase.value
            val mpp = 156543.03392 * cos(loc.lat * PI / 180.0) / 2.0.pow(cameraZoom.toDouble())
            breathCircle?.apply {
                radius = 40.0 * (0.6 + 0.8 * v) * mpp
                strokeColor = Color.argb((90 * (1f - v) + 20).toInt(), ROUTE_RGB.first, ROUTE_RGB.second, ROUTE_RGB.third)
            }
            withFrameNanos { }
        }
    }

    // 状态缩放 → 相机：与相机回报一致时跳过（防回环）；手势捏合仅回报不回写相机。
    LaunchedEffect(amap, zoomLevel) {
        val map = amap ?: return@LaunchedEffect
        if (abs(zoomLevel - cameraZoom) > 0.01f) {
            map.moveCamera(CameraUpdateFactory.zoomTo(zoomLevel))
        }
    }

    // 指北重置：bearing 归零（0 = 北向上），不动缩放与中心点。
    LaunchedEffect(amap, northResetTick) {
        val map = amap ?: return@LaunchedEffect
        if (northResetTick > 0) {
            map.moveCamera(CameraUpdateFactory.changeBearing(0f))
        }
    }
}

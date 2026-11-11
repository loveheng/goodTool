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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.PolylineOptions
import com.goodhub.goodtools.core.ports.PortLatLng
import kotlin.math.abs

/** 路线折线颜色（信息蓝；透明度由绘制层承担，不占主题 token）。 */
private val ROUTE_LINE_COLOR = Color.argb(235, 30, 136, 229)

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
    /** 画布点击（GCJ-02）；null = 不响应选点。 */
    onMapClick: ((Double, Double) -> Unit)? = null,
    /** 相机缩放回报（手势捏合后回写状态）；null = 不回写。 */
    onZoomChanged: ((Float) -> Unit)? = null,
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

    AndroidView(factory = {
        mapView.apply { onCreate(null) }
    }, modifier = modifier)

    DisposableEffect(Unit) {
        // Lite 版 MapView 无同步 getMap()，只有 getMapAsyn 回调——就绪后才置 amap 并挂监听。
        mapView.getMapAsyn { ready ->
            amap = ready
            ready.setOnMapClickListener { point ->
                clickCallback.value?.invoke(point.latitude, point.longitude)
            }
            ready.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
                override fun onCameraChange(position: CameraPosition?) = Unit
                override fun onCameraChangeFinish(position: CameraPosition?) {
                    position ?: return
                    cameraZoom = position.zoom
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
        map.moveCamera(CameraUpdateFactory.newLatLng(target))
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

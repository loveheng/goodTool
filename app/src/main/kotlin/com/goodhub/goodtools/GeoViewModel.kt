// 地图页 ViewModel：相机（lat/lng/zoom）、底部分段面板 tab、路线起终点/模式/城市态。
// 持久态经 SavedStateHandle 承担进程被杀恢复（G1：相机与选中路线态不丢）；
// 搜索/测距/纠偏/指南针/收藏等局部 UI 态仍留在 Compose（收藏经端口存储天然可恢复）。
package com.goodhub.goodtools

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.ports.PlaceView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ln

class GeoViewModel(
    private val handle: SavedStateHandle,
) : ViewModel() {

    // 相机中心（GCJ-02，原生地图渲染坐标系）。
    val lat: StateFlow<String> = handle.getStateFlow("lat", "39.9042")
    val lng: StateFlow<String> = handle.getStateFlow("lng", "116.4074")
    val zoom: StateFlow<Float> = handle.getStateFlow("zoom", 14f)
    // 底部分段面板当前 tab。
    val tab: StateFlow<String> = handle.getStateFlow("tab", "search")
    // 路线规划：起终点 + 出行方式 + 城市限定。
    val routeMode: StateFlow<String> = handle.getStateFlow("routeMode", "driving")
    val routeCity: StateFlow<String> = handle.getStateFlow("routeCity", "")
    val origin: StateFlow<PlaceView?> = handle.getStateFlow<PlaceView?>("origin", null)
    val destination: StateFlow<PlaceView?> = handle.getStateFlow<PlaceView?>("destination", null)
    // 我的位置（GCJ-02，定位成功后落位；选点是另一套态，不混用）。
    val myLat: StateFlow<String?> = handle.getStateFlow<String?>("myLat", null)
    val myLng: StateFlow<String?> = handle.getStateFlow<String?>("myLng", null)

    fun setLat(v: String) { handle["lat"] = v }
    fun setLng(v: String) { handle["lng"] = v }
    fun setCamera(lat: String, lng: String) { handle["lat"] = lat; handle["lng"] = lng }
    fun setZoom(v: Float) { handle["zoom"] = v }
    fun setTab(v: String) { handle["tab"] = v }
    fun setRouteMode(v: String) { handle["routeMode"] = v }
    fun setRouteCity(v: String) { handle["routeCity"] = v }
    fun setOrigin(v: PlaceView?) { handle["origin"] = v }
    fun setDestination(v: PlaceView?) { handle["destination"] = v }
    fun setMyLocation(lat: String, lng: String) { handle["myLat"] = lat; handle["myLng"] = lng }

    /** 相机 fit：把一组 GCJ-02 点收进视野中心，按经纬度跨度估算合理缩放。 */
    fun fitToPoints(points: List<GeoPoint>) {
        if (points.isEmpty()) return
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        handle["lat"] = "%.6f".format((minLat + maxLat) / 2)
        handle["lng"] = "%.6f".format((minLng + maxLng) / 2)
        val maxSpan = maxOf(maxLat - minLat, (maxLng - minLng) * 0.8)
        handle["zoom"] = if (maxSpan <= 0.0) {
            15f
        } else {
            (14.5 - ln(maxSpan * 111.0) / ln(2.0)).toFloat().coerceIn(3f, 18f)
        }
    }

    companion object {
        fun factory() = object : AbstractSavedStateViewModelFactory() {
            override fun <T : ViewModel> create(
                key: String,
                modelClass: Class<T>,
                handle: SavedStateHandle,
            ): T = GeoViewModel(handle) as T
        }
    }
}

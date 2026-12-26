// 高德原生地图画布（Lite3dMap 三合一 AAR）：AndroidView 包 MapView，
// 随组合生命周期走 onCreate/onResume/onPause/onDestroy。
// 能力面：相机跟随选点 + 选点标记 + 路线 Polyline 叠加 + 附加标记（收藏等）+
// 手势（捏合缩放/平移由 SDK 原生承载，缩放回报回写状态）+ 点击选点 + 指北重置。
// 坐标系注意：高德地图渲染要求 GCJ-02——LBS 搜索结果天然是 GCJ-02 可直用；
// GPS（WGS-84）读数须经 `CoordConvert.wgsToGcj` 转换后再传入本画布。
// UNCERTAIN: [2026-11-10] 真机未复验（渲染/相机/手势/折线手感），设备到位走查后删标。
package com.goodhub.goodtools

import android.graphics.Color
import android.graphics.Point
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.input.pointer.pointerInput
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
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.PolylineOptions
import com.amap.api.maps.model.TextOptions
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

private const val TAG = "GeoMapCanvas"

/** 类别字形图标位图缓存（字形+色相 → Bitmap）：重绘频繁，避免每次打点重建位图。 */
private val glyphBitmapCache = HashMap<String, android.graphics.Bitmap>()

/** 自绘类别图标：色相底圆 + 白色字形居中；bare = true 时不画底圆，字形本体
 *  （彩色 emoji 原色）直接渲染在透明底上（收藏星等语义图标，64px）。 */
private fun glyphBitmap(glyph: String, hue: Float, bare: Boolean): android.graphics.Bitmap {
    val key = "$glyph:$hue:$bare"
    glyphBitmapCache[key]?.let { return it }
    val size = 64
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.textSize = if (bare) 52f else 32f
    paint.textAlign = android.graphics.Paint.Align.CENTER
    if (!bare) {
        paint.color = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.92f))
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 2f, paint)
        paint.color = android.graphics.Color.WHITE
        canvas.drawText(glyph, size / 2f, size / 2f + 11f, paint)
    } else {
        // 不设色即由系统渲染彩色 emoji 本体（收藏星原色）；基线按字体度量垂直居中。
        canvas.drawText(glyph, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
    }
    glyphBitmapCache[key] = bmp
    return bmp
}

/** 画布附加标记（标记池等）；坐标须为 GCJ-02。colorHue = 类别色相（0~360，null = 默认红）。
 *  glyph = 类别字形（如 🍜🏨）：非空时自绘「色相底圆 + 白色字形」图标替代同形 Pin；
 *  bareGlyph = true 时不画底圆，字形本体直接渲染（如收藏星，2026-12-24 用户裁决）。 */
data class MapMarker(
    val lat: Double,
    val lng: Double,
    val title: String,
    val colorHue: Float? = null,
    val glyph: String? = null,
    val bareGlyph: Boolean = false,
)

/** 画布文字标签（测距段距等）；坐标须为 GCJ-02，text 直接渲染在地图上。 */
data class MapLabel(val lat: Double, val lng: Double, val text: String)

/** 画布折线段（测距/画线共用；天分色盘色 + GCJ-02 点列）；虚线腿用 [dotted] 标记（规划失败直连）。
 *  [id] 非空时该段参与折线点选路由（自由标注：点线即删），按需传入。 */
data class MapPolylineSegment(
    val points: List<PortLatLng>,
    val color: Int,
    val dotted: Boolean = false,
    val id: String? = null,
)

@Composable
fun AmapMapCanvas(
    lat: Double,
    lng: Double,
    zoomLevel: Float = 14f,
    /** 选点标记标题；null = 不打标记（纯浏览）。 */
    markerTitle: String? = null,
    /** 路线折线点序列（GCJ-02）；非空即叠加 Polyline。 */
    routePoints: List<PortLatLng> = emptyList(),
    /** 地图文字标签（测距段距等）；随图层重绘一次渲染，坐标须为 GCJ-02。 */
    segmentLabels: List<MapLabel> = emptyList(),
    /** 图库照片覆盖物（照片上地图）：按拍摄坐标渲染缩略图 marker；异步加载 + LruCache。 */
    photoOverlays: List<GeoPhotoOverlay> = emptyList(),
    /** 相机跟随 lat/lng 状态位。测距模式传 false：打点重绘不得把视野拽回上次选点位（用户实测反馈）。 */
    followCamera: Boolean = true,
    /** 已保存测距结果折线（多层同显）：与路线/标记互不清除，随保存列表重绘。 */
    measureLines: List<MapPolylineSegment> = emptyList(),
    /** 附加标记（收藏点等，GCJ-02）。 */
    markers: List<MapMarker> = emptyList(),
    /** 我的位置（GCJ-02）：非空即落蓝点 + 呼吸光圈（对齐基线 _MyLocationDot 口径）。 */
    myLocation: PortLatLng? = null,
    /** 画布点击（GCJ-02）；null = 不响应选点。 */
    onMapClick: ((Double, Double) -> Unit)? = null,
    /** 画布长按（GCJ-02）：快捷建标落点（trip-plan §3.1 触发①）；null = 不响应长按。 */
    onMapLongClick: ((Double, Double) -> Unit)? = null,
    /** 用户标记点选（自由标注⑥删除手势）：命中 markers 列表项回调；null = 不响应。 */
    onMarkerClick: ((MapMarker) -> Unit)? = null,
    /** 已存画线/测距线点选（点线即删）：按段回调整（含 id），未登记段不响应；null = 不响应。 */
    onLineClick: ((MapPolylineSegment) -> Unit)? = null,
    /** 徒手画线模式（自由标注③）：true = 地图手势禁用，覆盖层采集指迹。 */
    sketchMode: Boolean = false,
    /** 一笔画成回调（松手触发，点列为 GCJ-02 lat/lng 对）；null = 不响应。 */
    onSketchStroke: ((List<Pair<Double, Double>>) -> Unit)? = null,
    /** 已保存徒手线（多层同显，渲染语义同测距折线）。 */
    sketchLines: List<MapPolylineSegment> = emptyList(),
    /** POI 点击（GCJ-02）：点中「xx公园」等地物回调名称+坐标（完整版 SDK 原生能力），
     *  建标弹框预填名称；null = 不响应。 */
    onPoiClick: ((String, Double, Double) -> Unit)? = null,
    /** 相机缩放回报（手势捏合后回写状态）；null = 不回写。 */
    onZoomChanged: ((Float) -> Unit)? = null,
    /** 相机 bearing 回报（旋转手势后回写状态，驱动指北针）；null = 不回写。 */
    onBearingChanged: ((Float) -> Unit)? = null,
    /** 相机中心回报（geo S1 准星打点：拖动落定后回报画布中心 GCJ-02 坐标）；null = 不回报。 */
    onCenterChanged: ((Double, Double) -> Unit)? = null,
    /** 指北重置触发计数：递增即把 bearing 归零（0 = 北向上）。 */
    northResetTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clickCallback = rememberUpdatedState(onMapClick)
    val longClickCallback = rememberUpdatedState(onMapLongClick)
    val poiClickCallback = rememberUpdatedState(onPoiClick)
    val zoomCallback = rememberUpdatedState(onZoomChanged)
    // 已存画线/测距线 → 段映射：随图层重绘重建，折线点选时按 Polyline 对象反查段（含 id）。
    val sketchLineRefs = remember { mutableMapOf<com.amap.api.maps.model.Polyline, MapPolylineSegment>() }
    val sketchLineClickCallback = rememberUpdatedState(onLineClick)
    // 点选删除手势：监听器在 ready 块注册一次，经 UpdatedState 拿到最新标记列表与回调。
    val markerClickCallback = rememberUpdatedState(onMarkerClick)
    val markersState = rememberUpdatedState(markers)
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
    val centerCallback = rememberUpdatedState(onCenterChanged)

    Box(modifier = modifier) {
        AndroidView(factory = {
            mapView.apply { onCreate(null) }
        }, modifier = Modifier.matchParentSize().semantics {
            contentDescription = "交互地图画布：可拖动平移、双指捏合缩放、双指旋转与点击选点"
        })
        if (sketchMode) {
            // 徒手画线覆盖层（自由标注③）：吃掉全部触摸事件画指迹，地图本身禁手势防抢。
            // 每段指迹即时落一条 2 点折线（API 稳面）；松手整笔交 onSketchStroke，
            // 保存后 sketchLines 变化触发全图重绘清掉临时段。
            val stroke = remember { mutableListOf<Pair<Double, Double>>() }
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                stroke.clear()
                                amap?.projection?.fromScreenLocation(Point(offset.x.toInt(), offset.y.toInt()))?.let {
                                    stroke.add(it.latitude to it.longitude)
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val prev = stroke.lastOrNull()
                                amap?.projection?.fromScreenLocation(
                                    Point(change.position.x.toInt(), change.position.y.toInt()),
                                )?.let {
                                    stroke.add(it.latitude to it.longitude)
                                    prev?.let { p ->
                                        amap?.addPolyline(
                                            PolylineOptions()
                                                .addAll(listOf(LatLng(p.first, p.second), LatLng(it.latitude, it.longitude)))
                                                .width(10f)
                                                .color(ROUTE_LINE_COLOR),
                                        )
                                    }
                                }
                            },
                            onDragEnd = {
                                if (stroke.size >= 2) onSketchStroke?.invoke(stroke.toList())
                                stroke.clear()
                            },
                        )
                    },
            )
        }
    }

    DisposableEffect(Unit) {
        // 完整版 SDK 同步 getMap()（Lite 版才需要 getMapAsyn 异步回调）。
        val ready = mapView.map
        amap = ready
        // 地图样式（2026-12-22 裁决修正 [SSOT 修正]）：MAP_TYPE_NIGHT 夜间瓦片
        // 对比度过低（用户反馈「一层遮罩看不清地图内容」，模拟器截图复现）——
        // 改回默认亮瓦片 MAP_TYPE_NORMAL，可读性优先；暗色 UI 浮层自带 surface
        // 背景，与亮瓦片的割裂可接受（高德自家 app 同为亮瓦片 + 暗浮层）。
        ready.mapType = AMap.MAP_TYPE_NORMAL
        // 旋转手势开启（基线 InteractionOptions.rotate 对齐）；bearing 回报驱动指北针。
        ready.uiSettings.isRotateGesturesEnabled = true
        // SDK 内置缩放控件禁用（geo S2/S3 用户反馈）：+/- 控件与右下浮钮列（Add/Remove）重复，
        // 缩放手势与浮钮列已覆盖缩放场景。
        ready.uiSettings.isZoomControlsEnabled = false
        ready.setOnMapClickListener { point ->
            clickCallback.value?.invoke(point.latitude, point.longitude)
        }
        poiClickCallback.value?.let { callback ->
            // POI 点击（完整版 SDK 原生能力 setOnPOIClickListener）：点中「xx公园」等地物
            // 回调名称+坐标（GCJ-02），建标弹框直接预填地物名，无需逆地理反查。
            // setTouchPoiEnable(true)：POI 点击热区默认关闭，必须显式开启才回调。
            ready.setTouchPoiEnable(true)
            ready.setOnPOIClickListener { poi ->
                val c = poi.coordinate
                callback(poi.name, c.latitude, c.longitude)
            }
        }
        longClickCallback.value?.let { callback ->
            // 长按快捷建标落点（trip-plan §3.1 触发①；未注入回调 = 不监听）。
            // 手势链偶发回调 null LatLng（2026-12-22 崩溃栈证实），落点前必须判空。
            ready.setOnMapLongClickListener { point ->
                if (point != null) callback.invoke(point.latitude, point.longitude)
            }
        }
        // 已存画线/测距线点选（点线即删）：refs 反查段，未登记段（路线预览）不响应。
        ready.setOnPolylineClickListener(object : AMap.OnPolylineClickListener {
            override fun onPolylineClick(clicked: com.amap.api.maps.model.Polyline?) {
                clicked ?: return
                val seg = sketchLineRefs[clicked] ?: return
                sketchLineClickCallback.value?.invoke(seg)
            }
        })
        // 用户标记点选（自由标注⑥删除手势）：位置 + 标题双匹配回列表项，
        // 选点 Pin / 照片覆盖物不在 markers 列表，天然不命中（不触发删除）。
        ready.setOnMarkerClickListener(object : AMap.OnMarkerClickListener {
            override fun onMarkerClick(clicked: com.amap.api.maps.model.Marker?): Boolean {
                clicked ?: return false
                val pos = clicked.position ?: return false
                val hit = markersState.value.firstOrNull {
                    it.lat == pos.latitude && it.lng == pos.longitude && it.title == clicked.title
                } ?: return false
                val callback = markerClickCallback.value ?: return false
                callback(hit)
                return true
            }
        })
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
                // 相机中心回报（准星打点用）：拖动落定后把画布中心 GCJ-02 坐标交出去。
                position.target?.let { centerCallback.value?.invoke(it.latitude, it.longitude) }
                zoomCallback.value?.invoke(position.zoom)
            }
        })
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDestroy()
        }
    }

    // 图库照片缩略图缓存与加载态：URI → Bitmap；IO 解码 + LruCache 兜内存，
    // 加载完成回调主线程触发重绘（照片 marker 才有位图可挂）。
    val photoThumbCache = remember { android.util.LruCache<String, android.graphics.Bitmap>(24) }
    var photoThumbs by remember { mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap()) }
    LaunchedEffect(photoOverlays) {
        for (overlay in photoOverlays) {
            if (photoThumbCache.get(overlay.uri) != null) continue
            val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(android.net.Uri.parse(overlay.uri))?.use {
                        android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 })
                    }
                }.getOrNull()
            } ?: continue
            photoThumbCache.put(overlay.uri, bmp)
            photoThumbs = photoThumbs + (overlay.uri to bmp)
        }
    }

    // 图层重绘 + 选点跟随：标记 / 折线 / 附加标记一次重画，相机平移到选点。
    // 手势平移不改 lat/lng 状态，不会触发本效果（不与用户抢相机）。
    LaunchedEffect(amap, lat, lng, markerTitle, markers, routePoints, segmentLabels, photoThumbs, measureLines, sketchLines) {
        val map = amap ?: return@LaunchedEffect
        val target = LatLng(lat, lng)
        map.clear()
        if (markerTitle != null) {
            map.addMarker(MarkerOptions().position(target).title(markerTitle))
        }
        for (marker in markers) {
            val options = MarkerOptions().position(LatLng(marker.lat, marker.lng)).title(marker.title)
            val iconBmp = marker.glyph?.let { glyphBitmap(it, marker.colorHue ?: 0f, marker.bareGlyph) }
            when {
                // 类别字形图标：色相底圆 + 白字形（自绘位图，无新增资源；中心锚点对准落点）。
                iconBmp != null -> options.icon(BitmapDescriptorFactory.fromBitmap(iconBmp)).anchor(0.5f, 0.5f)
                // 类别色相：SDK defaultMarker(hue) 染色（null = 默认红），标记类别一眼可分。
                marker.colorHue != null -> options.icon(BitmapDescriptorFactory.defaultMarker(marker.colorHue))
            }
            map.addMarker(options)
        }
        if (routePoints.isNotEmpty()) {
            map.addPolyline(
                PolylineOptions()
                    .addAll(routePoints.map { LatLng(it.lat, it.lng) })
                    .width(10f)
                    .color(ROUTE_LINE_COLOR),
            )
        }
        // 图库照片覆盖物（照片上地图）：缩略图作 marker 图标，中心锚点对准拍摄位置；
        // 位图未加载完成的条目本轮跳过（加载完成态 photoThumbs 驱动重绘补挂）。
        android.util.Log.d("GeoPhotoLayer", "重绘: photoOverlays=${photoOverlays.size} photoThumbs=${photoThumbs.size}")
        for (overlay in photoOverlays) {
            val bmp = photoThumbs[overlay.uri] ?: continue
            map.addMarker(
                MarkerOptions()
                    .position(LatLng(overlay.lat, overlay.lng))
                    .icon(BitmapDescriptorFactory.fromBitmap(bmp))
                    .anchor(0.5f, 0.5f),
            )
        }
        // 段距文字标签（测距每段中点）：暗底白字保证亮瓦片上可读；
        // 随图层重绘统一 clear/重建，与折线同生命周期（退出测距即消失）。
        for (label in segmentLabels) {
            map.addText(
                TextOptions()
                    .position(LatLng(label.lat, label.lng))
                    .text(label.text)
                    .fontSize(26)
                    .fontColor(Color.WHITE)
                    .backgroundColor(Color.argb(150, 20, 20, 20)),
            )
        }
        // 已保存测距结果折线（整层开关 + 点线删除）：与路线折线同渲染语义（实线，独立着色）。
        // refs 清理放在两块折线渲染之前（clear 会同时清掉测距与画线的注册）。
        sketchLineRefs.clear()
        for (seg in measureLines) {
            if (seg.points.size < 2) continue
            val polyline = map.addPolyline(
                PolylineOptions()
                    .addAll(seg.points.map { LatLng(it.lat, it.lng) })
                    .width(8f)
                    .color(seg.color),
            )
            sketchLineRefs[polyline] = seg
        }
        // 已存徒手线（自由标注③，多层同显）：与测距折线同渲染语义，宽一档区分；
        // 段登记进 refs 供点线删除反查。
        for (seg in sketchLines) {
            if (seg.points.size < 2) continue
            val polyline = map.addPolyline(
                PolylineOptions()
                    .addAll(seg.points.map { LatLng(it.lat, it.lng) })
                    .width(10f)
                    .color(seg.color),
            )
            sketchLineRefs[polyline] = seg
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
        // 相机跟随开关：测距打点只重绘覆盖物，视野由 fitToPoints/用户手势自主掌控，
        // 若仍 moveCamera(lat/lng) 会每打一点视野被拽回上次选点位（打点落点错乱）。
        if (followCamera) map.moveCamera(CameraUpdateFactory.newLatLng(target))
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
            val circle = breathCircle
            if (circle == null) {
                // surface 销毁/重建期间句柄为 null：跳帧（key 变化会重启本效应）。
                withFrameNanos { }
                continue
            }
            try {
                circle.radius = 40.0 * (0.6 + 0.8 * v) * mpp
                circle.strokeColor = Color.argb((90 * (1f - v) + 20).toInt(), ROUTE_RGB.first, ROUTE_RGB.second, ROUTE_RGB.third)
            } catch (e: Exception) {
                // SDK 侧句柄失效（clear 后旧 Circle 被回收）：停止帧更新避免每帧刷 System.err；
                // breathCircle 置 null 后由图层重绘效应重建（图层重建会换新句柄）。
                Log.w(TAG, "呼吸光圈句柄失效，停止帧更新: ${e.message}")
                breathCircle = null
                break
            }
            withFrameNanos { }
        }
    }

    // 徒手画线模式开关：画线时地图自身手势全禁（覆盖层持有触摸），退出即恢复。
    LaunchedEffect(amap, sketchMode) {
        val map = amap ?: return@LaunchedEffect
        map.uiSettings.setAllGesturesEnabled(!sketchMode)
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

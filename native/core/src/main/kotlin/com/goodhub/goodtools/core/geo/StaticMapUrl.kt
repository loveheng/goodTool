package com.goodhub.goodtools.core.geo

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** 静态图标记点尺寸（高德合法值，URL 内小写）。移植自 `lib/geo/static_map_url.dart`。 */
enum class MarkerSize { tiny, small, mid, large }

/** 静态图标记点。 */
data class StaticMapMarker(
    val point: GeoPoint,
    val size: MarkerSize = MarkerSize.mid,
    val color: Int = 0xFF0000,
    val label: String? = null,
)

/** 静态图折线轨迹。 */
data class StaticMapPath(
    val points: List<GeoPoint>,
    val weight: Int = 5,
    val color: Int = 0x0000FF,
    val transparency: Double = 1.0,
)

/** 经纬度边界框（最小外接矩形）。 */
data class LatLngBounds(
    val minLat: Double,
    val minLng: Double,
    val maxLat: Double,
    val maxLng: Double,
)

/**
 * 高德静态地图 URL 构建器（纯字符串拼装，不碰网络与平台）。
 *
 * 移植自 `lib/geo/static_map_url.dart`。语言差异：Dart record `(int,int)` → `Pair`；
 * `Uri.https(host,path,params)` → 手动 `URLEncoder` 拼 query；`log`（自然对数）→ `kotlin.math.ln`。
 */
object AmapStaticMap {
    private const val HOST = "restapi.amap.com"
    private const val PATH = "/v3/staticmap"
    private const val DEFAULT_WIDTH = 400
    private const val DEFAULT_HEIGHT = 300

    fun buildUrl(
        key: String,
        center: GeoPoint? = null,
        zoom: Int? = null,
        size: Pair<Int, Int>? = null,
        scale: Int = 1,
        markers: List<StaticMapMarker> = emptyList(),
        paths: List<StaticMapPath> = emptyList(),
        traffic: Boolean = false,
        coordSystem: CoordSystem = CoordSystem.GCJ02,
        secret: String? = null,
        autoFit: Boolean = false,
        bounds: LatLngBounds? = null,
        rdpEpsilonMeters: Double = 10.0,
        maxPathPoints: Int = 80,
    ): String {
        val width = size?.first ?: DEFAULT_WIDTH
        val height = size?.second ?: DEFAULT_HEIGHT

        // 1) 计算自适应视口（bounds 显式 > autoFit 推断 > 入参）。
        var fitCenter: GeoPoint? = null
        var fitZoom: Int? = null
        if (bounds != null) {
            val f = fitViewport(bounds.minLat, bounds.minLng, bounds.maxLat, bounds.maxLng, width, height)
            fitCenter = f.first
            fitZoom = f.second
        } else if (autoFit && (markers.isNotEmpty() || paths.isNotEmpty())) {
            var minLat = Double.POSITIVE_INFINITY
            var minLng = Double.POSITIVE_INFINITY
            var maxLat = Double.NEGATIVE_INFINITY
            var maxLng = Double.NEGATIVE_INFINITY
            fun acc(p: GeoPoint) {
                val g = CoordConvert.normalize(p, coordSystem, CoordSystem.GCJ02)
                minLat = min(minLat, g.lat)
                minLng = min(minLng, g.lng)
                maxLat = max(maxLat, g.lat)
                maxLng = max(maxLng, g.lng)
            }
            markers.forEach { acc(it.point) }
            paths.forEach { p -> p.points.forEach { acc(it) } }
            if (minLat != Double.POSITIVE_INFINITY) {
                val f = fitViewport(minLat, minLng, maxLat, maxLng, width, height)
                fitCenter = f.first
                fitZoom = f.second
            }
        }

        val effCenter = fitCenter ?: center
        val effZoom = fitZoom ?: zoom ?: 12

        val params = LinkedHashMap<String, String>()
        if (effCenter != null) {
            val c = CoordConvert.normalize(effCenter, coordSystem, CoordSystem.GCJ02)
            params["location"] = "${fmt(c.lng)},${fmt(c.lat)}"
        }
        params["zoom"] = effZoom.toString()
        if (size != null) params["size"] = "${size.first}*${size.second}"
        params["scale"] = scale.toString()
        if (traffic) params["traffic"] = "1"
        if (markers.isNotEmpty()) {
            params["markers"] = markers.joinToString("|") { m ->
                val p = CoordConvert.normalize(m.point, coordSystem, CoordSystem.GCJ02)
                val label = if (m.label != null) ",${m.label}" else ""
                "${m.size.name.lowercase()},${hex(m.color)}$label:${fmt(p.lng)},${fmt(p.lat)}"
            }
        }
        if (paths.isNotEmpty()) {
            params["paths"] = paths.joinToString("|") { p ->
                val simplified = rdpSimplify(p.points, rdpEpsilonMeters, maxPathPoints)
                val pts = simplified.joinToString(";") { pt ->
                    val g = CoordConvert.normalize(pt, coordSystem, CoordSystem.GCJ02)
                    "${fmt(g.lng)},${fmt(g.lat)}"
                }
                "${p.weight},${hex(p.color)},${String.format(Locale.US, "%.1f", p.transparency)},,:$pts"
            }
        }
        params["key"] = key

        // 2) 数字签名（高德 Web 服务校验）：基于全部参数（含 key）升序拼接 + secret。
        if (secret != null && secret.isNotEmpty()) {
            params["sig"] = amapSign(params, secret)
        }

        val qs = params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        return "https://$HOST$PATH?$qs"
    }

    /** 由边界框逆算几何中心与最佳 zoom（Web 墨卡托，留 0.5 级边距，范围 3~17）。 */
    private fun fitViewport(
        minLat: Double, minLng: Double, maxLat: Double, maxLng: Double,
        width: Int, height: Int,
    ): Pair<GeoPoint, Int> {
        val ln2 = 0.6931471805599453
        val spanLng = maxLng - minLng
        val zLng = if (spanLng <= 0.0) 17.0 else ln(width * 360.0 / (256.0 * spanLng)) / ln2
        val yMin = mercY(minLat)
        val yMax = mercY(maxLat)
        val spanY = abs(yMax - yMin)
        val zLat = if (spanY <= 0.0) 17.0 else ln(height * 2.0 * PI / (256.0 * spanY)) / ln2
        val raw = min(zLng, zLat)
        val withMargin = (raw - 0.5).coerceIn(3.0, 17.0)
        return Pair(GeoPoint((minLat + maxLat) / 2.0, (minLng + maxLng) / 2.0), floor(withMargin).toInt())
    }

    /** 纬度 → Web 墨卡托 Y（自然对数）。 */
    private fun mercY(latDeg: Double): Double {
        val lat = latDeg * PI / 180.0
        return ln(tan(PI / 4.0 + lat / 2.0))
    }

    /** 坐标格式化（6 位小数，满足高德精度）。 */
    private fun fmt(v: Double): String = String.format(Locale.US, "%.6f", v)

    /** 0xRRGGBB → '0xRRGGBB'（大写）。 */
    private fun hex(color: Int): String {
        val s = Integer.toHexString(color).padStart(8, '0').uppercase()
        return "0x${s.substring(2)}"
    }

    private fun enc(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8)
}

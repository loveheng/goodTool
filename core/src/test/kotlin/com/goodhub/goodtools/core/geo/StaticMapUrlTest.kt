package com.goodhub.goodtools.core.geo

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 移植自 `test/geo_test.dart` `AmapStaticMap · URL 构建` 与
 * `AmapStaticMap · 签名与自适应视口` 两组（7 例）。
 */
class StaticMapUrlTest {

    private val key = "TESTKEY"
    private val beijing = GeoPoint(39.9042, 116.4074) // 境内，作 GCJ-02 入参

    private fun queryParams(url: String): Map<String, String> {
        val q = url.substringAfter('?', "")
        if (q.isEmpty()) return emptyMap()
        return q.split('&').associate { kv ->
            val i = kv.indexOf('=')
            if (i < 0) URLDecoder.decode(kv, StandardCharsets.UTF_8) to ""
            else URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8) to
                    URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8)
        }
    }

    // —— 组 1：URL 构建 ——

    @Test
    fun basicShape() {
        val url = AmapStaticMap.buildUrl(key = key, center = beijing, zoom = 12, size = 750 to 400)
        assertTrue(url.startsWith("https://restapi.amap.com/v3/staticmap?"))
        val p = queryParams(url)
        assertEquals(key, p["key"])
        assertEquals("12", p["zoom"])
        assertEquals("750*400", p["size"])
        assertEquals("116.407400,39.904200", p["location"])
    }

    @Test
    fun markersAndPathsEncoded() {
        val url = AmapStaticMap.buildUrl(
            key = key,
            markers = listOf(StaticMapMarker(point = beijing, color = 0xFF0000, label = "A")),
            paths = listOf(StaticMapPath(listOf(beijing, GeoPoint(39.91, 116.41)))),
        )
        val p = queryParams(url)
        assertTrue(p.containsKey("markers"))
        assertTrue(p.containsKey("paths"))
        assertTrue(p.getValue("markers").contains("116.407400,39.904200"))
        assertTrue(p.getValue("paths").contains(";"))
    }

    @Test
    fun wgs84AutoNormalize() {
        val url = AmapStaticMap.buildUrl(key = key, center = beijing, coordSystem = CoordSystem.WGS84)
        val g = CoordConvert.wgs84ToGcj02(beijing)
        val expected = String.format(Locale.US, "%.6f", g.lng) + "," + String.format(Locale.US, "%.6f", g.lat)
        assertEquals(expected, queryParams(url)["location"])
    }

    @Test
    fun deterministic() {
        val a = AmapStaticMap.buildUrl(key = key, center = beijing, zoom = 10)
        val b = AmapStaticMap.buildUrl(key = key, center = beijing, zoom = 10)
        assertEquals(a, b)
    }

    // —— 组 2：签名与自适应视口 ——

    @Test
    fun secretAddsSig() {
        val url = AmapStaticMap.buildUrl(key = key, center = beijing, secret = "SECRET")
        val sig = queryParams(url).getValue("sig")
        assertTrue(Regex("^[0-9a-f]{32}$").matches(sig))
        // 相同入参 sig 稳定
        val url2 = AmapStaticMap.buildUrl(key = key, center = beijing, secret = "SECRET")
        assertEquals(sig, queryParams(url2).getValue("sig"))
    }

    @Test
    fun autoFitZoomAndCenter() {
        val far = listOf(
            GeoPoint(22.50, 113.90), // 深圳南山附近
            GeoPoint(22.55, 114.10), // 深圳罗湖附近
        )
        val url = AmapStaticMap.buildUrl(
            key = key, paths = listOf(StaticMapPath(far)), autoFit = true, size = 750 to 400,
        )
        val p = queryParams(url)
        assertTrue(p.containsKey("location"))
        val zoom = p.getValue("zoom").toInt()
        assertTrue(zoom in 3..17)
        // 中心点约为两点的中点（GCJ-02 入参）
        val loc = p.getValue("location").split(",")
        val midLng = (113.90 + 114.10) / 2
        val midLat = (22.50 + 22.55) / 2
        assertTrue(abs(loc[0].toDouble() - midLng) <= 0.01)
        assertTrue(abs(loc[1].toDouble() - midLat) <= 0.01)
    }

    @Test
    fun longPathRdpCapped() {
        val longPath = (0 until 500).map { i ->
            GeoPoint(39.9 + 0.0001 * i, 116.4 + 0.0001 * (if (i % 2 == 0) 0 else 1))
        }
        val url = AmapStaticMap.buildUrl(key = key, paths = listOf(StaticMapPath(longPath)))
        // 抽稀后 URL 远小于 2048 上限
        assertTrue(url.length < 2048)
    }
}

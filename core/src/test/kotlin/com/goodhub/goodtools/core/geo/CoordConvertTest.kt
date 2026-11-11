package com.goodhub.goodtools.core.geo

import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 移植自 `test/geo_test.dart` 的 `CoordConvert · 坐标系互转` 与 `CoordConvert · Haversine 测距`
 * 两组（11 例，纯算法、无网络、100% 可复现）。作为策略 A「Dart→Kotlin + 测试移植」范式验证门禁。
 */
class CoordConvertTest {

    private val beijing = GeoPoint(39.9042, 116.4074) // 境内 WGS-84 近似
    private val newYork = GeoPoint(40.7128, -74.0060) // 境外

    private fun closeTo(actual: Double, expected: Double, delta: Double): Boolean =
        abs(actual - expected) <= delta

    // —— 组 1：坐标系互转 ——

    @Test
    fun outOfChina_returnsOriginal() {
        // 境外坐标不做 GCJ-02 变换（原样返回）
        assertEquals(newYork, CoordConvert.wgs84ToGcj02(newYork))
        assertEquals(newYork, CoordConvert.gcj02ToWgs84(newYork))
    }

    @Test
    fun outOfChina_boundaryExact() {
        // 经度：137.83 境内应变换；137.84 境外原样返回
        val insideLng = GeoPoint(39.9, 137.83)
        val outsideLng = GeoPoint(39.9, 137.84)
        assertNotEquals(insideLng, CoordConvert.wgs84ToGcj02(insideLng))
        assertEquals(outsideLng, CoordConvert.wgs84ToGcj02(outsideLng))
        // 纬度：0.82 境外原样返回；0.84 境内应变换
        val outsideLat = GeoPoint(0.82, 116.4)
        val insideLat = GeoPoint(0.84, 116.4)
        assertEquals(outsideLat, CoordConvert.wgs84ToGcj02(outsideLat))
        assertNotEquals(insideLat, CoordConvert.wgs84ToGcj02(insideLat))
        // BD-09 同样短路（输入即 GCJ-02 语义）
        assertEquals(outsideLng, CoordConvert.gcj02ToBd09(outsideLng))
        assertEquals(outsideLng, CoordConvert.bd09ToGcj02(outsideLng))
    }

    @Test
    fun wgs84ToGcj02_positiveOffset() {
        val g = CoordConvert.wgs84ToGcj02(beijing)
        val dLat = abs(g.lat - beijing.lat)
        val dLng = abs(g.lng - beijing.lng)
        assertTrue(dLat > 1e-5)
        assertTrue(dLng > 1e-4)
        assertTrue(dLat < 0.01)
        assertTrue(dLng < 0.01)
    }

    @Test
    fun wgs84Gcj02_roundTrip() {
        val g = CoordConvert.wgs84ToGcj02(beijing)
        val back = CoordConvert.gcj02ToWgs84(g)
        assertTrue(closeTo(back.lat, beijing.lat, 1e-6))
        assertTrue(closeTo(back.lng, beijing.lng, 1e-6))
    }

    @Test
    fun gcj02Bd09_roundTrip() {
        val b = CoordConvert.gcj02ToBd09(beijing)
        val back = CoordConvert.bd09ToGcj02(b)
        // BD-09 公式固有残差约 1e-6（≈1 米），属可接受精度。
        assertTrue(closeTo(back.lat, beijing.lat, 1e-5))
        assertTrue(closeTo(back.lng, beijing.lng, 1e-5))
    }

    @Test
    fun wgs84Bd09_roundTrip() {
        val b = CoordConvert.wgs84ToBd09(beijing)
        val back = CoordConvert.bd09ToWgs84(b)
        assertTrue(closeTo(back.lat, beijing.lat, 1e-5))
        assertTrue(closeTo(back.lng, beijing.lng, 1e-5))
    }

    @Test
    fun normalize_equivalentPath() {
        val viaBd = CoordConvert.normalize(beijing, CoordSystem.WGS84, CoordSystem.BD09)
        assertEquals(CoordConvert.wgs84ToBd09(beijing), viaBd)
        val back = CoordConvert.normalize(viaBd, CoordSystem.BD09, CoordSystem.WGS84)
        assertTrue(closeTo(back.lat, beijing.lat, 1e-5))
    }

    // —— 组 2：Haversine 测距 ——

    @Test
    fun haversine_samePointZero() {
        assertEquals(0.0, CoordConvert.haversineMeters(beijing, beijing), 0.0)
    }

    @Test
    fun haversine_equatorOneDegreeLng() {
        val d = CoordConvert.haversineMeters(GeoPoint(0.0, 0.0), GeoPoint(0.0, 1.0))
        assertTrue(d > 110900)
        assertTrue(d < 111500)
    }

    @Test
    fun haversine_oneDegreeLat() {
        val d = CoordConvert.haversineMeters(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0))
        assertTrue(d > 110000)
        assertTrue(d < 111500)
    }

    @Test
    fun haversine_symmetry() {
        val a = CoordConvert.haversineMeters(beijing, newYork)
        val b = CoordConvert.haversineMeters(newYork, beijing)
        assertEquals(a, b, 0.0)
    }
}

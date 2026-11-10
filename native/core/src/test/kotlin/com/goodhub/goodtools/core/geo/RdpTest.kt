package com.goodhub.goodtools.core.geo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 移植自 `test/geo_test.dart` `rdpSimplify · 道格拉斯-普克抽稀` 组（3 例）。 */
class RdpTest {

    @Test
    fun collinearCollapsesToEndpoints() {
        val line = (0 until 50).map { GeoPoint(39.9 + it * 0.001, 116.4 + it * 0.001) }
        val out = rdpSimplify(line, epsilonMeters = 1.0)
        assertEquals(2, out.size)
        assertEquals(line.first(), out.first())
        assertEquals(line.last(), out.last())
    }

    @Test
    fun rightAngleKept() {
        val pts = listOf(
            GeoPoint(39.900, 116.400),
            GeoPoint(39.900, 116.410), // 拐点
            GeoPoint(39.901, 116.410),
        )
        val out = rdpSimplify(pts, epsilonMeters = 0.1)
        assertEquals(3, out.size)
    }

    @Test
    fun hardCap200To80() {
        val zig = (0 until 200).map { i ->
            GeoPoint(39.9 + i * 0.0005, 116.4 + (if (i % 2 == 0) 0.0 else 0.003))
        }
        val out = rdpSimplify(zig, epsilonMeters = 1.0, maxPoints = 80)
        assertTrue(out.size <= 80)
        assertEquals(zig.first(), out.first())
        assertEquals(zig.last(), out.last())
    }
}

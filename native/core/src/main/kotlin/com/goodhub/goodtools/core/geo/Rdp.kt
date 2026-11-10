package com.goodhub.goodtools.core.geo

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/** 局部等距平面投影点（米）。移植自 `lib/geo/rdp.dart`。 */
private data class XY(val x: Double, val y: Double)

/** 将经纬度点投影到以 refLat 为基准的局部等距平面（米），消除经纬度度长不均。 */
private fun project(pts: List<GeoPoint>, refLat: Double): List<XY> {
    val latRad = refLat * PI / 180.0
    val mx = 111320.0 * cos(latRad) // 每经度米数（随纬度收窄）
    val my = 110540.0 // 每纬度米数（近似常量）
    return pts.map { XY(it.lng * mx, it.lat * my) }
}

/** 点 p 到线段 a-b 的垂直距离（米）。 */
private fun perpDistance(p: XY, a: XY, b: XY): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len2 = dx * dx + dy * dy
    if (len2 == 0.0) {
        val ex = p.x - a.x
        val ey = p.y - a.y
        return sqrt(ex * ex + ey * ey)
    }
    var t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / len2
    t = t.coerceIn(0.0, 1.0)
    val cx = a.x + t * dx
    val cy = a.y + t * dy
    return sqrt((p.x - cx) * (p.x - cx) + (p.y - cy) * (p.y - cy))
}

/** RDP 抽稀核心（递归）。 */
private fun rdp(proj: List<XY>, keep: BooleanArray, first: Int, last: Int, eps: Double) {
    var maxDist = 0.0
    var index = -1
    for (i in first + 1 until last) {
        val d = perpDistance(proj[i], proj[first], proj[last])
        if (d > maxDist) {
            maxDist = d
            index = i
        }
    }
    if (maxDist > eps && index != -1) {
        keep[index] = true
        rdp(proj, keep, first, index, eps)
        rdp(proj, keep, index, last, eps)
    }
}

/**
 * RDP 抽稀：保留能代表原形的关键拐点，垂直距离阈值 [epsilonMeters]。
 * 结果上限 [maxPoints] 个点（超出则均匀下采样，首末点必保留）。
 *
 * 移植自 `lib/geo/rdp.dart` `rdpSimplify`。语言差异：Dart `int / int` 为整除，
 * 下采样索引对齐为 Kotlin 整除（不用 Math.round）。
 */
fun rdpSimplify(points: List<GeoPoint>, epsilonMeters: Double = 10.0, maxPoints: Int = 80): List<GeoPoint> {
    if (points.size <= 2) return points.toList()
    val refLat = points.fold(0.0) { s, p -> s + p.lat } / points.size
    val proj = project(points, refLat)
    val keep = BooleanArray(points.size)
    keep[0] = true
    keep[points.size - 1] = true
    rdp(proj, keep, 0, points.size - 1, epsilonMeters)
    val simplified = points.filterIndexed { i, _ -> keep[i] }
    if (simplified.size <= maxPoints) return simplified
    val n = simplified.size
    val capped = ArrayList<GeoPoint>(maxPoints)
    for (i in 0 until maxPoints) {
        val idx = (i * (n - 1)) / (maxPoints - 1) // 整除（对齐 Dart int / int 截断）
        capped.add(simplified[idx])
    }
    return capped
}

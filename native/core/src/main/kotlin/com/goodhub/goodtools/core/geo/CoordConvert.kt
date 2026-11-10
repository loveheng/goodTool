package com.goodhub.goodtools.core.geo

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 经纬度点（纯数据载体）。移植自 `lib/geo/coord_convert.dart` `GeoPoint`。 */
data class GeoPoint(val lat: Double, val lng: Double) {
    override fun toString(): String = "GeoPoint(lat: $lat, lng: $lng)"
}

/** 地理坐标系枚举。 */
enum class CoordSystem {
    /** GPS 原生（设备传感器直出）。 */
    WGS84,

    /** 高德 / 国测局火星坐标（高德 Web 服务强制入参）。 */
    GCJ02,

    /** 百度坐标系。 */
    BD09,
}

/** 坐标转换异常（本地算法不应抛出；仅在校验不通过时用于显式阻断）。 */
class CoordConvertException(message: String) : Exception(message)

/**
 * 纯算法坐标纠偏器（单测 100% 确定性）。
 *
 * 算法源自国测局 GCJ-02 公开近似（Krasovsky 1940 椭球参数），与业界
 * eviltransform 等价；`outOfChina` 之外直接原样返回，不做越界变换。
 *
 * 移植自 `lib/geo/coord_convert.dart` `CoordConvert`（arch-guard R4：纯算法，不碰网络与平台）。
 * 语言差异：Dart 的 `x.abs()`（成员方法）在 Kotlin 用 `kotlin.math.abs(x)`（顶层函数，
 * 与本文件 sin/cos/sqrt 同包）。
 */
object CoordConvert {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323
    private const val PI = 3.1415926535897932384626

    /** 中国境外：GCJ-02 变换仅在中国境内生效。 */
    fun outOfChina(lat: Double, lng: Double): Boolean {
        if (lng < 72.004 || lng > 137.8347) return true
        if (lat < 0.8293 || lat > 55.8271) return true
        return false
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 +
            2.0 * x +
            3.0 * y +
            0.2 * y * y +
            0.1 * x * y +
            0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 +
            x +
            2.0 * y +
            0.1 * x * x +
            0.1 * x * y +
            0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }

    /** WGS-84 → GCJ-02（火星坐标）。境外原样返回。 */
    fun wgs84ToGcj02(p: GeoPoint): GeoPoint {
        if (outOfChina(p.lat, p.lng)) return p
        val d = delta(p.lat, p.lng)
        return GeoPoint(p.lat + d.first, p.lng + d.second)
    }

    /** GCJ-02 → WGS-84（迭代精确反解）。境外原样返回。 */
    fun gcj02ToWgs84(p: GeoPoint): GeoPoint {
        if (outOfChina(p.lat, p.lng)) return p
        var cur = p
        for (i in 0 until 8) {
            val g = wgs84ToGcj02(cur)
            val dLat = g.lat - p.lat
            val dLng = g.lng - p.lng
            if (abs(dLat) < 1e-9 && abs(dLng) < 1e-9) break
            cur = GeoPoint(cur.lat - dLat, cur.lng - dLng)
        }
        return cur
    }

    /** GCJ-02 → BD-09（百度）。境外原样返回。 */
    fun gcj02ToBd09(p: GeoPoint): GeoPoint {
        if (outOfChina(p.lat, p.lng)) return p
        val xPi = PI * 3000.0 / 180.0
        val z = sqrt(p.lng * p.lng + p.lat * p.lat) + 0.00002 * sin(p.lat * xPi)
        val theta = atan2(p.lat, p.lng) + 0.000003 * cos(p.lng * xPi)
        return GeoPoint(z * sin(theta) + 0.006, z * cos(theta) + 0.0065)
    }

    /** BD-09 → GCJ-02（百度）。境外原样返回。 */
    fun bd09ToGcj02(p: GeoPoint): GeoPoint {
        if (outOfChina(p.lat, p.lng)) return p
        val xPi = PI * 3000.0 / 180.0
        val x = p.lng - 0.0065
        val y = p.lat - 0.006
        val z = sqrt(x * x + y * y) - 0.00002 * sin(y * xPi)
        val theta = atan2(y, x) - 0.000003 * cos(x * xPi)
        return GeoPoint(z * sin(theta), z * cos(theta))
    }

    /** WGS-84 → BD-09（组合）。 */
    fun wgs84ToBd09(p: GeoPoint): GeoPoint = gcj02ToBd09(wgs84ToGcj02(p))

    /** BD-09 → WGS-84（组合，迭代精确）。 */
    fun bd09ToWgs84(p: GeoPoint): GeoPoint = gcj02ToWgs84(bd09ToGcj02(p))

    /** 任意坐标系互转（统一入口）。 */
    fun normalize(p: GeoPoint, from: CoordSystem, to: CoordSystem): GeoPoint {
        if (from == to) return p
        val g = when (from) {
            CoordSystem.WGS84 -> wgs84ToGcj02(p)
            CoordSystem.GCJ02 -> p
            CoordSystem.BD09 -> bd09ToGcj02(p)
        }
        if (to == CoordSystem.GCJ02) return g
        return when (to) {
            CoordSystem.WGS84 -> gcj02ToWgs84(g)
            CoordSystem.BD09 -> gcj02ToBd09(g)
            CoordSystem.GCJ02 -> g
        }
    }

    private fun delta(lat: Double, lng: Double): Pair<Double, Double> {
        val dLat = transformLat(lng - 105.0, lat - 35.0)
        val dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        val magic = sin(radLat)
        val magic2 = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic2)
        val latDelta = (dLat * 180.0) / ((A * (1 - EE)) / (magic2 * sqrtMagic) * PI)
        val lngDelta = (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return Pair(latDelta, lngDelta)
    }

    /** 两点 Haversine 直线距离（米），与坐标系无关（均按球面大圆计算）。 */
    fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
        val r = 6371000.0 // 地球平均半径（米）
        val dLat = toRad(b.lat - a.lat)
        val dLng = toRad(b.lng - a.lng)
        val s = sin(dLat / 2) * sin(dLat / 2) +
            cos(toRad(a.lat)) * cos(toRad(b.lat)) *
            sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * asin(sqrt(s))
    }

    private fun toRad(deg: Double): Double = deg * PI / 180.0
}

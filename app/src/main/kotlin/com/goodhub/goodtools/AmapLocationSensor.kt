// 高德定位平台源（AMapLocation 11.3.101，三合一 AAR）：实现 :core LocationSensorProvider。
// 定位策略：单次高精度（Hight_Accuracy），latch 超时 fail-closed 返回 null 不静默兜底。
// 坐标系：AMapLocation 返回 GCJ-02（reading.coordSystem 标注 GCJ02），供高德 REST/原生地图直用。
// 与 GMS FusedLocation 双轨：无 Google 服务的国产设备由本源兜底（FallbackLocationSensor 编排）。
// 合规：AMapLocationClient 构造前须 updatePrivacyShow/updatePrivacyAgree（工信部要求）。
// 真机复验通过（2026-12-31 ::done 结算）：定位链多轮走查实证（真机 GPS 蓝点/四档失败分档
// 文案/冷启/竞态修复），原 2026-11-10「真机未复验（定位成功率/耗时）」UNCERTAIN 标已清。
package com.goodhub.goodtools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.util.Log
import com.amap.api.location.AMapLocation
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.goodhub.goodtools.core.mcp.CompassReading
import com.goodhub.goodtools.core.mcp.LocationFailure
import com.goodhub.goodtools.core.mcp.LocationFailureReason
import com.goodhub.goodtools.core.mcp.LocationReading
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AmapLocationSensor(context: Context) : LocationSensorProvider {
    private val appContext = context.applicationContext

    // 失败分级记录（ui-rewrite #9）：current() 每个 null 出口前写入，成功清空；@Volatile 防跨线程。
    @Volatile
    private var lastFailureSelf: LocationFailure? = null

    private fun recordFailure(reason: LocationFailureReason, detail: String?) {
        lastFailureSelf = LocationFailure(reason, detail)
    }

    /** 系统定位开关判定：GPS 与网络提供方均未启用即开关关闭（经典 LocationManager 口径）。 */
    private fun isLocationSwitchOff(): Boolean {
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        val gps = try {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (e: Exception) {
            false
        }
        val net = try {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        } catch (e: Exception) {
            false
        }
        return !gps && !net
    }
    // SDK 合规检查：隐私同意须在 client 构造前调用（缺省已同意 = 用户已装包使用）。
    private val client: AMapLocationClient? by lazy {
        try {
            AMapLocationClient.updatePrivacyShow(appContext, true, true)
            AMapLocationClient.updatePrivacyAgree(appContext, true)
            AMapLocationClient(appContext)
        } catch (e: Exception) {
            Log.w(TAG, "[LOC] AMapLocationClient 构造失败（fail-closed null）: ${e.message}")
            null
        }
    }

    override fun current(): LocationReading? {
        if (!hasLocationPermission()) {
            Log.w(TAG, "[LOC] 定位权限未授予，fail-closed 返回 null")
            recordFailure(LocationFailureReason.NO_PERMISSION, null)
            return null
        }
        if (isLocationSwitchOff()) {
            Log.w(TAG, "[LOC] 系统定位开关关闭，fail-closed 返回 null")
            recordFailure(LocationFailureReason.SWITCH_OFF, "GPS 与网络定位提供方均未启用")
            return null
        }
        val amapClient = client ?: run {
            recordFailure(LocationFailureReason.UNAVAILABLE, "AMapLocationClient 构造失败")
            return null
        }
        val latch = CountDownLatch(1)
        var result: AMapLocation? = null
        try {
            val option = AMapLocationClientOption().apply {
                locationMode = AMapLocationClientOption.AMapLocationMode.Hight_Accuracy
                isOnceLocation = true
                isOnceLocationLatest = true
                httpTimeOut = HTTP_TIMEOUT_MS
            }
            amapClient.setLocationOption(option)
            amapClient.setLocationListener { location ->
                if (result == null) {
                    result = location
                    latch.countDown()
                }
            }
            amapClient.startLocation()
            latch.await(HTTP_TIMEOUT_MS + 2_000, TimeUnit.MILLISECONDS)
            amapClient.stopLocation()
        } catch (e: Exception) {
            Log.w(TAG, "[LOC] 高德定位异常：${e.message}")
            recordFailure(LocationFailureReason.NO_FIX, "定位异常: ${e.message}")
            return null
        }
        val location = result ?: run {
            Log.w(TAG, "[LOC] 高德定位超时（${HTTP_TIMEOUT_MS}ms），fail-closed 返回 null")
            recordFailure(LocationFailureReason.NO_FIX, "定位超时 ${HTTP_TIMEOUT_MS}ms")
            return null
        }
        if (location.errorCode != 0) {
            Log.w(TAG, "[LOC] 高德定位失败 code=${location.errorCode} info=${location.errorInfo}")
            // 高德官方错误码 12 = 缺少定位权限；其余（网络/信号类）归 NO_FIX 带明细。
            if (location.errorCode == ERROR_CODE_NO_PERMISSION) {
                recordFailure(LocationFailureReason.NO_PERMISSION, "高德 code=12")
            } else {
                recordFailure(LocationFailureReason.NO_FIX, "高德 code=${location.errorCode} ${location.errorInfo}")
            }
            return null
        }
        lastFailureSelf = null
        return LocationReading(
            lat = location.latitude,
            lng = location.longitude,
            accuracy = location.accuracy.toDouble(),
            coordSystem = "GCJ02",
            timestamp = location.time,
            altitude = if (location.altitude != 0.0) location.altitude else null,
        )
    }

    override fun lastFailure(): LocationFailure? = lastFailureSelf

    /** 罗盘仍走主源旋转矢量（AMapLocation 的 bearing 仅运动中有效），fail-closed null。 */
    override fun compass(): CompassReading? = null

    private fun hasLocationPermission(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            appContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    companion object {
        private const val TAG = "AmapLocationSensor"
        private const val HTTP_TIMEOUT_MS = 8_000L

        /** 高德定位官方错误码：12 = 缺少定位权限。 */
        private const val ERROR_CODE_NO_PERMISSION = 12
    }
}

/** 双轨编排：主源（GMS FusedLocation）优先，null/无服务时回落高德定位。罗盘同理。 */
class FallbackLocationSensor(
    private val primary: LocationSensorProvider,
    private val fallback: LocationSensorProvider,
) : LocationSensorProvider {

    // 失败分级聚合（ui-rewrite #9）：双源均失败时按可自愈优先级取因（权限 > 开关 > 回落源 > 主源）。
    @Volatile
    private var lastFailureSelf: LocationFailure? = null

    override fun current(): LocationReading? {
        primary.current()?.let {
            lastFailureSelf = null
            return it
        }
        // println 而非 Log：本类为纯 JVM 编排（零 android 依赖），JVM 单测直跑（Log 未 mocked 会抛）。
        println("[LOC] 主源无读数，回落高德定位")
        fallback.current()?.let {
            lastFailureSelf = null
            return it
        }
        val pf = primary.lastFailure()
        val ff = fallback.lastFailure()
        val reason = when {
            pf?.reason == LocationFailureReason.NO_PERMISSION || ff?.reason == LocationFailureReason.NO_PERMISSION ->
                LocationFailureReason.NO_PERMISSION
            pf?.reason == LocationFailureReason.SWITCH_OFF || ff?.reason == LocationFailureReason.SWITCH_OFF ->
                LocationFailureReason.SWITCH_OFF
            else -> ff?.reason ?: pf?.reason ?: LocationFailureReason.UNAVAILABLE
        }
        val detail = listOfNotNull(
            pf?.detail?.let { "主源:$it" },
            ff?.detail?.let { "回落:$it" },
        ).joinToString(" ｜ ").ifBlank { null }
        lastFailureSelf = LocationFailure(reason, detail)
        return null
    }

    override fun lastFailure(): LocationFailure? = lastFailureSelf

    override fun compass() = primary.compass() ?: fallback.compass()

    override fun releaseCompass() {
        primary.releaseCompass()
        fallback.releaseCompass()
    }
}

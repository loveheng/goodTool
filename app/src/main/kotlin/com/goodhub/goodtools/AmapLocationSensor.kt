// 高德定位平台源（AMapLocation 11.3.101，三合一 AAR）：实现 :core LocationSensorProvider。
// 定位策略：单次高精度（Hight_Accuracy），latch 超时 fail-closed 返回 null 不静默兜底。
// 坐标系：AMapLocation 返回 GCJ-02（reading.coordSystem 标注 GCJ02），供高德 REST/原生地图直用。
// 与 GMS FusedLocation 双轨：无 Google 服务的国产设备由本源兜底（FallbackLocationSensor 编排）。
// 合规：AMapLocationClient 构造前须 updatePrivacyShow/updatePrivacyAgree（工信部要求）。
// UNCERTAIN: [2026-11-10] 真机未复验（定位成功率/耗时），设备到位走查后删标。
package com.goodhub.goodtools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.amap.api.location.AMapLocation
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.goodhub.goodtools.core.mcp.CompassReading
import com.goodhub.goodtools.core.mcp.LocationReading
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AmapLocationSensor(context: Context) : LocationSensorProvider {
    private val appContext = context.applicationContext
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
            return null
        }
        val amapClient = client ?: return null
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
            return null
        }
        val location = result ?: run {
            Log.w(TAG, "[LOC] 高德定位超时（${HTTP_TIMEOUT_MS}ms），fail-closed 返回 null")
            return null
        }
        if (location.errorCode != 0) {
            Log.w(TAG, "[LOC] 高德定位失败 code=${location.errorCode} info=${location.errorInfo}")
            return null
        }
        return LocationReading(
            lat = location.latitude,
            lng = location.longitude,
            accuracy = location.accuracy.toDouble(),
            coordSystem = "GCJ02",
            timestamp = location.time,
            altitude = if (location.altitude != 0.0) location.altitude else null,
        )
    }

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
    }
}

/** 双轨编排：主源（GMS FusedLocation）优先，null/无服务时回落高德定位。罗盘同理。 */
class FallbackLocationSensor(
    private val primary: LocationSensorProvider,
    private val fallback: LocationSensorProvider,
) : LocationSensorProvider {
    override fun current() = primary.current() ?: run {
        Log.w(FallbackLocationSensor::class.java.simpleName, "[LOC] 主源无读数，回落高德定位")
        fallback.current()
    }

    override fun compass() = primary.compass() ?: fallback.compass()

    override fun releaseCompass() {
        primary.releaseCompass()
        fallback.releaseCompass()
    }
}

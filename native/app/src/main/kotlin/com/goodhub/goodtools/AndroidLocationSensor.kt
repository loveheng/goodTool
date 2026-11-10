// Android 定位平台实现（FusedLocationProviderClient）：实现 :core LocationSensorProvider。
// 与生产壳 geolocator 同口径：高精度新鲜读数优先，失败分档回退上次已知位置，
// 仅采信 5 分钟内读数；任何异常 fail-closed 返回 null 且打 [LOC] 日志，不静默吞。
package com.goodhub.goodtools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.util.Log
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import com.goodhub.goodtools.core.mcp.CompassReading
import com.goodhub.goodtools.core.mcp.LocationReading
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import java.util.concurrent.TimeUnit

class AndroidLocationSensor(context: Context) : LocationSensorProvider {
    private val appContext = context.applicationContext
    private val client: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(appContext)

    override fun current(): LocationReading? {
        if (!hasLocationPermission()) {
            Log.w(TAG, "[LOC] 定位权限未授予，fail-closed 返回 null")
            return null
        }
        val fresh = try {
            // 21.2.0 的 Int 重载收 CancellationToken?；超时由 Tasks.await 兜底，无需取消令牌。
            Tasks.await(
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null),
                FRESH_TIMEOUT_SEC,
                TimeUnit.SECONDS,
            )
        } catch (e: Exception) {
            Log.w(TAG, "[LOC] 高精度定位失败，回退上次已知位置：${e.message}")
            null
        }
        val candidate = fresh ?: try {
            Tasks.await(client.lastLocation, CACHE_TIMEOUT_SEC, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w(TAG, "[LOC] 上次已知位置读取失败：${e.message}")
            null
        }
        if (candidate == null) return null
        if (System.currentTimeMillis() - candidate.time > MAX_LOCATION_AGE_MS) {
            Log.w(TAG, "[LOC] 位置读数过旧，不采信")
            return null
        }
        return candidate.toReading()
    }

    override fun compass(): CompassReading? {
        // DEGRADE: [2026-11-10] 磁力计是连续事件流，同步端口本阶段未接线，返回 null
        // 由 geo_compass fail-closed 出机器码；待接入 SensorManager 后核实并删标。
        Log.w(TAG, "[DEGRADE][compass_unwired] 磁力计端口未接线，compass 返回 null")
        return null
    }

    private fun hasLocationPermission(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            appContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    private fun Location.toReading(): LocationReading = LocationReading(
        lat = latitude,
        lng = longitude,
        accuracy = accuracy.toDouble(),
        coordSystem = "WGS84",
        timestamp = time,
        altitude = if (hasAltitude()) altitude else null,
    )

    companion object {
        private const val TAG = "AndroidLocationSensor"
        private const val FRESH_TIMEOUT_SEC = 4L
        private const val CACHE_TIMEOUT_SEC = 1L
        private const val MAX_LOCATION_AGE_MS = 5 * 60 * 1000L
    }
}

// Android 定位平台实现（FusedLocationProviderClient）：实现 :core LocationSensorProvider。
// 与生产壳 geolocator 同口径：高精度新鲜读数优先，失败分档回退上次已知位置，
// 仅采信 5 分钟内读数；任何异常 fail-closed 返回 null 且打 [LOC] 日志，不静默吞。
package com.goodhub.goodtools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.util.Log
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import com.goodhub.goodtools.core.mcp.CompassReading
import com.goodhub.goodtools.core.mcp.LocationFailure
import com.goodhub.goodtools.core.mcp.LocationFailureReason
import com.goodhub.goodtools.core.mcp.LocationReading
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import java.util.concurrent.TimeUnit

class AndroidLocationSensor(context: Context) : LocationSensorProvider {
    private val appContext = context.applicationContext
    private val client: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(appContext)

    // 罗盘缓存态：compassLock 同时守护接线标记与最新读数。
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val compassLock = Any()
    private var compassWired = false
    private var cachedCompass: CompassReading? = null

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
        if (candidate == null) {
            recordFailure(LocationFailureReason.NO_FIX, "高精度与上次已知位置均无读数")
            return null
        }
        if (System.currentTimeMillis() - candidate.time > MAX_LOCATION_AGE_MS) {
            Log.w(TAG, "[LOC] 位置读数过旧，不采信")
            recordFailure(LocationFailureReason.NO_FIX, "读数过旧（>5 分钟）")
            return null
        }
        lastFailureSelf = null
        return candidate.toReading()
    }

    override fun lastFailure(): LocationFailure? = lastFailureSelf

    override fun compass(): CompassReading? {
        // 真机复验通过（2026-12-31 PLQ110）：方位角实测 196°，旋转矢量接线与精度档映射闭环（原 UNCERTAIN 标已清）。
        if (!wireCompass()) return null
        return synchronized(compassLock) { cachedCompass }
    }

    /** 磁力计惰性接线：仅首次 compass() 调用注册监听；无硬件/注册失败一次性 fail-closed。 */
    private fun wireCompass(): Boolean {
        synchronized(compassLock) {
            if (compassWired) return true
            compassWired = true
            val sm = sensorManager
            if (sm == null) {
                Log.i(TAG, "[LOC] 无传感器服务，compass fail-closed 返回 null")
                return false
            }
            val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            if (sensor == null) {
                Log.i(TAG, "[LOC] 无旋转矢量传感器，compass fail-closed 返回 null")
                return false
            }
            val registered = try {
                sm.registerListener(sensorListener, sensor, SensorManager.SENSOR_DELAY_UI)
            } catch (e: Exception) {
                Log.w(TAG, "[LOC] 磁力计监听注册失败：${e.message}")
                false
            }
            if (!registered) Log.w(TAG, "[LOC] 磁力计监听注册被拒，compass 返回 null")
            return registered
        }
    }

    /** 磁力计配对释放：注销监听并复位接线标记，下次 compass() 会重新接线；
     *  常驻进程下不释放则旋转矢量以 UI 挡位流式回调，持续耗电。 */
    override fun releaseCompass() {
        synchronized(compassLock) {
            if (!compassWired) return
            compassWired = false
            cachedCompass = null
            try {
                sensorManager?.unregisterListener(sensorListener)
            } catch (e: Exception) {
                Log.w(TAG, "[LOC] 磁力计监听注销失败：${e.message}")
            }
        }
    }

    private val sensorListener = object : SensorEventListener {
        private val rotationMatrix = FloatArray(9)
        private val remapped = FloatArray(9)
        private val orientation = FloatArray(3)

        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.remapCoordinateSystem(
                rotationMatrix, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped,
            )
            SensorManager.getOrientation(remapped, orientation)
            val heading = (Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0
            synchronized(compassLock) {
                cachedCompass = CompassReading(heading, accuracyDegrees(event.accuracy))
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
    }

    /** 传感器精度档位 → 角度粒度（度）：HIGH 最细，UNRELIABLE 最粗。 */
    private fun accuracyDegrees(status: Int): Int = when (status) {
        SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> 3
        SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> 10
        SensorManager.SENSOR_STATUS_ACCURACY_LOW -> 30
        else -> 90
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

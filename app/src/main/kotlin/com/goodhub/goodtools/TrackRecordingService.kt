// 轨迹采集前台服务（geo S2，docs/project/geo.md §4.2）：
// - 采集：5s 轮询 LocationSensorProvider；移动 ≥5m 或首点才落（静止不灌点）；
// - 增量落盘：每个有效点即刻经 GeoTrackWriter 持久化（不等 stop）——进程被杀最多丢当前批次；
// - 状态机：RECORDING（采样）/ PAUSED（停采样停落盘）/ 无开放会话（服务自停）；
// - 坐标口径：GPS 原生 WGS-84 经 CoordConvert 一次性转 GCJ-02 入库（与 GeoMarker 同系）；
// - 海拔 fail-closed：传感器无海拔置 null，不估算。
package com.goodhub.goodtools

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.service.GeoTrackWriter
import com.goodhub.goodtools.core.service.TrackMath
import com.goodhub.goodtools.core.service.TrackPoint
import com.goodhub.goodtools.core.service.TrackStatus

/** 采集会话进程级状态（UI 胶囊轮询读取；服务与 UI 同进程）。 */
object TrackRecordingSession {
    enum class State { IDLE, RECORDING, PAUSED }

    @Volatile var state: State = State.IDLE
    @Volatile var openTrackId: String? = null
    /** 最近一次推演快照（UI 胶囊：耗时/里程/点数）。 */
    @Volatile var lastDistanceMeters: Double = 0.0
    @Volatile var lastPointCount: Int = 0
    @Volatile var lastElapsedSec: Long = 0

    fun reset() {
        state = State.IDLE
        openTrackId = null
        lastDistanceMeters = 0.0
        lastPointCount = 0
        lastElapsedSec = 0
    }
}

class TrackRecordingService : Service() {

    private val runtime by lazy { GoodToolsApp.runtime(this) }
    // 采样循环必须跑在后台线程：current() 内部 Tasks.await 为阻塞调用，
    // 主线程执行会每 5s 阻塞数秒引发 ANR（模拟器实测）。
    private val samplerThread = android.os.HandlerThread("track_sampler").apply { start() }
    private val handler = Handler(samplerThread.looper)
    private var lastSampledPoint: TrackPoint? = null
    /** 上次采样尝试时间（暂停期保持轮询心跳，恢复即采样）。 */
    private var ticker: Runnable? = null

    private val sampleRunnable = object : Runnable {
        override fun run() {
            try {
                sample()
            } catch (e: Exception) {
                // 采样单次失败不终止采集循环（下一 tick 重试）；记录原因便于排障。
                Log.w(TAG, "采样失败（下个周期重试）: ${e.message}")
            }
            handler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "轨迹录制",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "GPS 轨迹录制采集保活" }
        manager.createNotificationChannel(channel)
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mcp)
            .setContentTitle("goodTools 轨迹录制")
            .setContentText("GPS 轨迹采集中")
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (ticker == null) {
            ticker = sampleRunnable
            handler.post(sampleRunnable)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
        samplerThread.quitSafely()
        super.onDestroy()
    }

    /** 单次采样：状态机驱动——每 tick 先把会话状态同步为轨迹状态（定位失败也不卡旧态）；
     *  RECORDING 采样追加；PAUSED 跳过采样；无开放会话自停。 */
    private fun sample() {
        val store = runtime.geoTrackStore
        val open = store.listTracks().firstOrNull { it.status != TrackStatus.COMPLETED }
        when {
            open == null -> {
                // 会话已被 stop/delete：服务自停，会话状态复位。
                TrackRecordingSession.reset()
                stopSelf()
                return
            }
            open.status == TrackStatus.PAUSED -> {
                TrackRecordingSession.state = TrackRecordingSession.State.PAUSED
                TrackRecordingSession.openTrackId = open.id
                return
            }
            else -> {
                TrackRecordingSession.state = TrackRecordingSession.State.RECORDING
                TrackRecordingSession.openTrackId = open.id
            }
        }
        val reading = try {
            runtime.locationSensor.current()
        } catch (e: Exception) {
            Log.w(TAG, "[LOC] 读取失败（fail-closed 本 tick 不落点）: ${e.message}")
            null
        } ?: return
        // WGS-84 → GCJ-02 一次性转换入库（与 GeoMarker 同系口径）。
        val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(reading.lat, reading.lng))
        val point = TrackPoint(
            lat = gcj.lat,
            lng = gcj.lng,
            ele = reading.altitude,
            t = reading.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis(),
        )
        // 5m 自适应：与上一落点距离不足 5m 不追加（静止/堵车不灌点）。
        lastSampledPoint?.let { last ->
            val moved = TrackMath.haversineMeters(last.lat, last.lng, point.lat, point.lng)
            if (moved < MIN_MOVE_METERS) return
        }
        val updated = open.copy(points = open.points + point)
        if (!(runtime.geoTrackStore as GeoTrackWriter).updateTrack(updated)) {
            Log.w(TAG, "轨迹落盘失败：id 不存在（会话可能刚被删除）")
            return
        }
        lastSampledPoint = point
        val stats = TrackMath.stats(updated.points)
        TrackRecordingSession.apply {
            state = TrackRecordingSession.State.RECORDING
            openTrackId = updated.id
            lastDistanceMeters = stats.distanceMeters
            lastPointCount = stats.pointCount
            lastElapsedSec = stats.durationSec
        }
    }

    companion object {
        private const val TAG = "TrackRecording"
        private const val CHANNEL_ID = "track_recording"
        private const val NOTIFICATION_ID = 1002
        private const val SAMPLE_INTERVAL_MS = 5_000L
        private const val MIN_MOVE_METERS = 5.0

        fun start(context: Context) {
            context.startForegroundService(Intent(context, TrackRecordingService::class.java))
        }
    }
}

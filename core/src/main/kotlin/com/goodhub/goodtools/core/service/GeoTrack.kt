// GPS 轨迹（geo S2，docs/project/geo.md §4.2）：模型 + 存储 + 纯算推演。
// 口径（设计冻结）：
// - 轨迹点入库 GCJ-02 单一口径（与 GeoMarker 同系；WGS-84 采集入口一次性转换后入库）；
// - 海拔 fail-closed：传感器无海拔（hasAltitude=false）置 null，不估算；
// - 轨迹与标记解耦：marker 挂可选 trackId 引用，删轨迹标记独立存活；
// - 未闭合会话（有 startedAt 无 endedAt）= UNCLOSED，恢复三选一（恢复/保存/丢弃）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.geo.rdpSimplify
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

/** 轨迹 KV 键（GeoTrack JSON 数组）。 */
const val GEO_TRACKS_KV_KEY = "geo_tracks"

/** 轨迹条数硬上限（个人版量级保护）。 */
const val GEO_TRACK_LIMIT = 200

/** 轨迹点采集状态。 */
enum class TrackStatus {
    /** 采集中。 */
    RECORDING,

    /** 中途暂停（服务区/休息）：停采样停落盘，不拆段。 */
    PAUSED,

    /** 未闭合（进程被杀未 stop）：恢复三选一。 */
    UNCLOSED,

    /** 已完成（正常 stop 落定）。 */
    COMPLETED,
}

/** 轨迹采样点；ele 缺失 = null（fail-closed 不估算）。 */
data class TrackPoint(
    val lat: Double,
    val lng: Double,
    val ele: Double? = null,
    /** Unix 毫秒。 */
    val t: Long,
)

/** GPS 轨迹。points 入库 GCJ-02；coordSys 显式防歧义。 */
data class GeoTrack(
    val id: String,
    val title: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val status: TrackStatus = TrackStatus.COMPLETED,
    val points: List<TrackPoint> = emptyList(),
    val coordSys: String = "GCJ-02",
)

/** 轨迹推演结果（TrackMath 纯算输出，可 headless 单测）。 */
data class TrackStats(
    /** 累计里程（米，Haversine 球面累加）。 */
    val distanceMeters: Double,
    /** 采集耗时（秒，首末点时间差）。 */
    val durationSec: Long,
    /** 平均速度（m/s；duration=0 时 0.0）。 */
    val avgSpeedMps: Double,
    /** 海拔爬升（米，累计 ascent，带 5m 噪声阈值过滤）。 */
    val ascentMeters: Double,
    /** 有效点数。 */
    val pointCount: Int,
)

object TrackMath {

    /** Haversine 球面距离（米）——与 geo_distance straight 同公式。 */
    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371008.8
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return 2 * r * Math.asin(Math.sqrt(a))
    }

    /** 海拔爬升噪声阈值：相邻点高差小于阈值不计入爬升（过滤传感器抖动）。 */
    private const val ASCENT_NOISE_M = 5.0

    /** 推演统计：里程/耗时/平均配速/爬升/点数。 */
    fun stats(points: List<TrackPoint>): TrackStats {
        if (points.isEmpty()) {
            return TrackStats(0.0, 0, 0.0, 0.0, 0)
        }
        var meters = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            meters += haversineMeters(a.lat, a.lng, b.lat, b.lng)
        }
        val durationSec = ((points.last().t - points.first().t) / 1000L).coerceAtLeast(0)
        var ascent = 0.0
        var lastEle: Double? = null
        for (p in points) {
            val ele = p.ele ?: continue
            val base = lastEle
            if (base != null && ele - base > ASCENT_NOISE_M) {
                ascent += ele - base
            }
            lastEle = ele
        }
        return TrackStats(
            distanceMeters = meters,
            durationSec = durationSec,
            avgSpeedMps = if (durationSec > 0) meters / durationSec else 0.0,
            ascentMeters = ascent,
            pointCount = points.size,
        )
    }

    /** 出图/导出抽稀：RDP 复用（≤80 点防超长）。 */
    fun simplify(points: List<TrackPoint>, epsilonMeters: Double = 10.0, maxPoints: Int = 80): List<TrackPoint> {
        val geo = points.map { GeoPoint(it.lat, it.lng) }
        val keep = rdpSimplify(geo, epsilonMeters, maxPoints).toSet()
        // rdpSimplify 抽稀后顺序保持；按坐标匹配回原点序（同点多次出现以先到者为准的近似即可）。
        if (keep.size >= geo.size) return points
        val remaining = keep.toMutableSet()
        return points.filter { p ->
            val g = GeoPoint(p.lat, p.lng)
            val hit = remaining.firstOrNull { it.lat == g.lat && it.lng == g.lng }
            if (hit != null) {
                remaining.remove(hit)
                true
            } else {
                false
            }
        }
    }
}

/** 轨迹读端口（R5：UI 经只读聚合层访问）。 */
interface GeoTrackStore {
    fun listTracks(): List<GeoTrack>
}

/** 轨迹写端口（用户侧 Actor / 采集服务持有）。 */
interface GeoTrackWriter {
    /** 新增轨迹，返回 id；超出上限抛 [TrackLimitExceeded]。 */
    fun addTrack(track: GeoTrack): String

    /** 按 id 整条替换更新（采集服务增量落盘用）。 */
    fun updateTrack(track: GeoTrack): Boolean

    /** 按 id 删除；无匹配返回 false。 */
    fun deleteTrack(id: String): Boolean
}

/** 超出轨迹上限（转 `TRACK_LIMIT_EXCEEDED`）。 */
class TrackLimitExceeded(val limit: Int) : Exception("轨迹已达上限 $limit")

/** 内存实现（单测用）。 */
class InMemoryGeoTrackStore : GeoTrackStore, GeoTrackWriter {
    private val tracks = mutableListOf<GeoTrack>()

    override fun listTracks(): List<GeoTrack> = tracks.toList()
    override fun addTrack(track: GeoTrack): String {
        if (tracks.size >= GEO_TRACK_LIMIT) throw TrackLimitExceeded(GEO_TRACK_LIMIT)
        tracks.add(track)
        return track.id
    }

    override fun updateTrack(track: GeoTrack): Boolean {
        val idx = tracks.indexOfFirst { it.id == track.id }
        if (idx < 0) return false
        tracks[idx] = track
        return true
    }

    override fun deleteTrack(id: String): Boolean = tracks.removeAll { it.id == id }
}

/** SettingsKv 持久化实现（非凭证，不走 SecretStore 分流）。 */
class KvGeoTrackStore(
    private val kv: com.goodhub.goodtools.core.mcp.SettingsKv,
) : GeoTrackStore, GeoTrackWriter {
    private val gson = Gson()

    override fun listTracks(): List<GeoTrack> {
        val raw = kv.settingsGet(GEO_TRACKS_KV_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = try {
            gson.fromJson(raw, Array<GeoTrack>::class.java)
        } catch (e: JsonSyntaxException) {
            throw IllegalArgumentException("geo_tracks 解码失败", e)
        }
        return arr.map { t ->
            t.copy(
                title = t.title ?: "",
                points = t.points ?: emptyList(),
                status = t.status ?: TrackStatus.UNCLOSED,
            )
        }
    }

    override fun addTrack(track: GeoTrack): String {
        val all = listTracks()
        if (all.size >= GEO_TRACK_LIMIT) throw TrackLimitExceeded(GEO_TRACK_LIMIT)
        saveTracks(all + track)
        return track.id
    }

    override fun updateTrack(track: GeoTrack): Boolean {
        val all = listTracks()
        val idx = all.indexOfFirst { it.id == track.id }
        if (idx < 0) return false
        saveTracks(all.toMutableList().also { it[idx] = track })
        return true
    }

    override fun deleteTrack(id: String): Boolean {
        val all = listTracks()
        val next = all.filterNot { it.id == id }
        if (next.size == all.size) return false
        saveTracks(next)
        return true
    }

    private fun saveTracks(tracks: List<GeoTrack>) {
        kv.settingsSet(mapOf(GEO_TRACKS_KV_KEY to gson.toJson(tracks)))
    }
}

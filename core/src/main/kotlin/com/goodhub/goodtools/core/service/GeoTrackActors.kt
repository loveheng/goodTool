// 轨迹网关 Actor（geo S2）：track_start/stop/pause/resume/delete（W）+
// track_list/get/export（R）。core 只管状态机与落库；采集服务由 :app 端口承载
// （docs/project/geo.md §4.2）。单开互斥：同一时刻至多一条未闭合轨迹。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.GeoPoint
import com.google.gson.Gson
import java.security.SecureRandom

object GeoTrackActions {
    const val START = "track_start"
    const val STOP = "track_stop"
    const val PAUSE = "track_pause"
    const val RESUME = "track_resume"
    const val LIST = "track_list"
    const val GET = "track_get"
    const val DELETE = "track_delete"
    const val EXPORT = "track_export"
}

/** MCP 工具面 W 档 action 名（供能力页/对账断言）。 */
val GEO_TRACK_WRITE_ACTIONS: Set<String> = setOf(
    GeoTrackActions.START,
    GeoTrackActions.STOP,
    GeoTrackActions.PAUSE,
    GeoTrackActions.RESUME,
    GeoTrackActions.DELETE,
)

class GeoTrackActors(
    private val store: GeoTrackStore,
    private val writer: GeoTrackWriter,
    /** 标记读写端口（同一实例双端口）：track_delete 级联清 marker.trackId 引用。 */
    private val markerStore: GeoMarkerStore,
    private val markerWriter: GeoMarkerWriter,
) {
    private val idChars = "0123456789abcdef"
    private val random = SecureRandom()

    private fun newId(): String = "track_" + buildString {
        repeat(8) { append(idChars[random.nextInt(idChars.length)]) }
    }

    /** 当前未闭合轨迹（RECORDING/PAUSED/UNCLOSED）；至多一条（单开互斥）。 */
    fun openTrack(): GeoTrack? = store.listTracks().firstOrNull { it.status != TrackStatus.COMPLETED }

    /** 登记进网关注册表（W 档 + UI 直派；AI 侧信封同 marker 口径）。 */
    fun register(gateway: com.goodhub.goodtools.core.action.CommandGateway) {
        gateway.register(GeoTrackActions.START) { cmd -> toMcp(trackStart(cmd.payload)) }
        gateway.register(GeoTrackActions.STOP) { cmd -> toMcp(trackStop(cmd.payload)) }
        gateway.register(GeoTrackActions.PAUSE) { cmd -> toMcp(trackPause(cmd.payload)) }
        gateway.register(GeoTrackActions.RESUME) { cmd -> toMcp(trackResume(cmd.payload)) }
        gateway.register(GeoTrackActions.DELETE) { cmd -> toMcp(trackDelete(cmd.payload)) }
        gateway.registerUser(GeoTrackActions.START) { cmd -> trackStart(cmd.payload) }
        gateway.registerUser(GeoTrackActions.STOP) { cmd -> trackStop(cmd.payload) }
        gateway.registerUser(GeoTrackActions.PAUSE) { cmd -> trackPause(cmd.payload) }
        gateway.registerUser(GeoTrackActions.RESUME) { cmd -> trackResume(cmd.payload) }
        gateway.registerUser(GeoTrackActions.DELETE) { cmd -> trackDelete(cmd.payload) }
    }

    /** 类型化结果 → MCP 文本信封（同 GeoMarkerActors.toMcp 口径：失败 JSON 信封对 AI 可见）。 */
    private fun toMcp(r: UserCommandResult): List<Map<String, Any?>> {
        val envelope = if (r.ok) {
            linkedMapOf("success" to true, "data" to r.data)
        } else {
            linkedMapOf(
                "success" to false,
                "error" to linkedMapOf("code" to r.errorCode, "message" to r.message),
            )
        }
        return listOf(linkedMapOf("type" to "text", "text" to Gson().toJson(envelope)))
    }

    fun trackStart(p: Map<String, Any?>): UserCommandResult {
        openTrack()?.let {
            return fail(
                "TRACK_ALREADY_OPEN",
                "已有未闭合轨迹会话（${it.title}，状态 ${it.status}）",
                "先 track_stop / track_resume / track_delete 处置后再开始新录制",
            )
        }
        val title = p["title"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: defaultTitle()
        val now = System.currentTimeMillis()
        val track = GeoTrack(id = newId(), title = title, startedAt = now, status = TrackStatus.RECORDING)
        return try {
            writer.addTrack(track)
            UserCommandResult.success(
                linkedMapOf("id" to track.id, "title" to title, "status" to TrackStatus.RECORDING.name),
            )
        } catch (e: TrackLimitExceeded) {
            fail("TRACK_LIMIT_EXCEEDED", "轨迹已达上限 ${e.limit} 条", "删除不再需要的轨迹后再录制")
        }
    }

    fun trackStop(@Suppress("UNUSED_PARAMETER") p: Map<String, Any?>): UserCommandResult {
        val open = openTrack() ?: return fail("TRACK_NOT_OPEN", "没有进行中的轨迹录制")
        val closed = open.copy(endedAt = System.currentTimeMillis(), status = TrackStatus.COMPLETED)
        writer.updateTrack(closed)
        return UserCommandResult.success(linkedMapOf("id" to closed.id, "status" to TrackStatus.COMPLETED.name))
    }

    fun trackPause(@Suppress("UNUSED_PARAMETER") p: Map<String, Any?>): UserCommandResult {
        val open = openTrack() ?: return fail("TRACK_NOT_OPEN", "没有进行中的轨迹录制")
        if (open.status != TrackStatus.RECORDING) {
            return fail("INVALID_STATE", "仅 RECORDING 状态可暂停（当前 ${open.status}）")
        }
        writer.updateTrack(open.copy(status = TrackStatus.PAUSED))
        return UserCommandResult.success(linkedMapOf("id" to open.id, "status" to TrackStatus.PAUSED.name))
    }

    fun trackResume(@Suppress("UNUSED_PARAMETER") p: Map<String, Any?>): UserCommandResult {
        val open = openTrack() ?: return fail("TRACK_NOT_OPEN", "没有进行中的轨迹录制")
        if (open.status != TrackStatus.PAUSED) {
            return fail("INVALID_STATE", "仅 PAUSED 状态可继续（当前 ${open.status}）")
        }
        writer.updateTrack(open.copy(status = TrackStatus.RECORDING))
        return UserCommandResult.success(linkedMapOf("id" to open.id, "status" to TrackStatus.RECORDING.name))
    }

    fun trackList(@Suppress("UNUSED_PARAMETER") p: Map<String, Any?>): UserCommandResult {
        val tracks = store.listTracks()
        return UserCommandResult.success(
            linkedMapOf(
                "count" to tracks.size,
                "tracks" to tracks.map { trackBrief(it) },
            ),
        )
    }

    fun trackGet(p: Map<String, Any?>): UserCommandResult {
        val id = p["id"]?.toString() ?: return fail("MISSING_ARGUMENT", "缺少必填参数 id")
        val track = store.listTracks().firstOrNull { it.id == id }
            ?: return fail("NOT_FOUND", "轨迹 id 不存在：$id", "先 track_list 取有效 id")
        val stats = TrackMath.stats(track.points)
        // 出图/导出用抽稀点集（≤80 点）；原始点数单列。
        val simplified = TrackMath.simplify(track.points)
        return UserCommandResult.success(
            linkedMapOf(
                "id" to track.id,
                "title" to track.title,
                "startedAt" to track.startedAt,
                "endedAt" to track.endedAt,
                "status" to track.status.name,
                "coordSys" to track.coordSys,
                "stats" to linkedMapOf(
                    "distanceMeters" to stats.distanceMeters,
                    "durationSec" to stats.durationSec,
                    "avgSpeedMps" to stats.avgSpeedMps,
                    "ascentMeters" to stats.ascentMeters,
                    "pointCount" to stats.pointCount,
                ),
                // 抽稀点集（lat,lng 序），供渲染与静态图。
                "points" to simplified.map {
                    linkedMapOf("lat" to it.lat, "lng" to it.lng, "t" to it.t)
                },
            ),
        )
    }

    fun trackDelete(p: Map<String, Any?>): UserCommandResult {
        val id = p["id"]?.toString() ?: return fail("MISSING_ARGUMENT", "缺少必填参数 id")
        if (!store.listTracks().any { it.id == id }) {
            return fail("NOT_FOUND", "轨迹 id 不存在：$id")
        }
        if (!writer.deleteTrack(id)) {
            return fail("NOT_FOUND", "轨迹 id 不存在：$id")
        }
        // 引用完整性：关联标记的 trackId 回落 null（标记独立存活，不删标记）。
        markerStore.listMarkers().filter { it.trackId == id }.forEach { m ->
            markerWriter.updateMarker(m.copy(trackId = null))
        }
        return UserCommandResult.success(linkedMapOf("deleted" to true, "id" to id))
    }

    fun trackExport(p: Map<String, Any?>): UserCommandResult {
        val id = p["id"]?.toString() ?: return fail("MISSING_ARGUMENT", "缺少必填参数 id")
        val track = store.listTracks().firstOrNull { it.id == id }
            ?: return fail("NOT_FOUND", "轨迹 id 不存在：$id")
        return UserCommandResult.success(
            linkedMapOf(
                "id" to track.id,
                "format" to "gpx",
                "content" to exportTrackGpx(track),
            ),
        )
    }

    // -------------------------------------------------------------------
    // 内部
    // -------------------------------------------------------------------

    private fun defaultTitle(): String {
        // 标题缺省 = 开始日期（本地时区 yyyy-MM-dd），同日多轨迹自动加序号。
        val base = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        val n = store.listTracks().count { it.title.startsWith(base) } + 1
        return if (n == 1) base else "$base #$n"
    }

    private fun trackBrief(t: GeoTrack): Map<String, Any?> {
        val stats = TrackMath.stats(t.points)
        return linkedMapOf(
            "id" to t.id,
            "title" to t.title,
            "startedAt" to t.startedAt,
            "endedAt" to t.endedAt,
            "status" to t.status.name,
            "distanceMeters" to stats.distanceMeters,
            "pointCount" to stats.pointCount,
        )
    }

    private fun fail(code: String, msg: String, suggestion: String? = null) =
        UserCommandResult.failure(code, msg, suggestion)
}

/** 导出 GPX `<trk>/<trkseg>`：GCJ-02 → WGS-84 边界转换（同 marker_export 纪律）。 */
fun exportTrackGpx(track: GeoTrack): String {
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    sb.append("<gpx version=\"1.1\" creator=\"goodTools\">\n")
    sb.append("<trk><name>").append(track.title.xmlEscape()).append("</name><trkseg>\n")
    for (pt in track.points) {
        val wgs = CoordConvert.gcj02ToWgs84(GeoPoint(pt.lat, pt.lng))
        sb.append("<trkpt lat=\"%.6f\" lon=\"%.6f\">".format(wgs.lat, wgs.lng))
        pt.ele?.let { sb.append("<ele>").append("%.1f".format(it)).append("</ele>") }
        sb.append("<time>").append(java.time.Instant.ofEpochMilli(pt.t)).append("</time>")
        sb.append("</trkpt>\n")
    }
    sb.append("</trkseg></trk>\n</gpx>\n")
    return sb.toString()
}

private fun String.xmlEscape(): String =
    replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

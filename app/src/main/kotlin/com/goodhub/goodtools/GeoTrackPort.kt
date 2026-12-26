// 轨迹类型化端口（geo S2）：读走 GeoTrackStore（core 类型化快照），
// 写组装命令交 CommandGateway.dispatchUser（唯一写入口，R1）。
// track_start 同时调起 :app 前台采集服务；纯 Kotlin 可 headless 单测。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.service.GeoTrack
import com.goodhub.goodtools.core.service.GeoTrackStore
import com.goodhub.goodtools.core.service.TrackStatus
import com.goodhub.goodtools.core.service.TrackMath

/** 轨迹写结果：结构化失败 + 写后最新快照（standards §5.2）。 */
data class TrackWriteResult(
    val ok: Boolean,
    val tracks: List<GeoTrack> = emptyList(),
    val data: Any? = null,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

class GeoTrackPort(
    private val store: GeoTrackStore,
    private val gateway: CommandGateway,
    /** 前台采集服务调起器（:app 注入）；start 命令成功后拉起服务。 */
    private val serviceStarter: (() -> Unit)? = null,
) {
    fun listTracks(): List<GeoTrack> = store.listTracks()

    /** 单开互斥查询：RECORDING/PAUSED/UNCLOSED 至多一条。 */
    fun openTrack(): GeoTrack? = store.listTracks().firstOrNull { it.status != TrackStatus.COMPLETED }

    fun start(title: String? = null): TrackWriteResult {
        val payload = if (title.isNullOrBlank()) emptyMap() else mapOf("title" to title)
        val r = write("track_start", payload)
        if (r.ok) serviceStarter?.invoke()
        return r
    }

    fun stop(): TrackWriteResult = write("track_stop", emptyMap())

    fun pause(): TrackWriteResult = write("track_pause", emptyMap())

    fun resume(): TrackWriteResult = write("track_resume", emptyMap())

    fun delete(id: String): TrackWriteResult = write("track_delete", mapOf("id" to id))

    fun get(id: String): TrackWriteResult = write("track_get", mapOf("id" to id))

    fun export(id: String): TrackWriteResult = write("track_export", mapOf("id" to id))

    /** 推演快照（UI 胶囊用）。 */
    fun stats(track: GeoTrack) = TrackMath.stats(track.points)

    private fun write(name: String, payload: Map<String, Any?>): TrackWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        return TrackWriteResult(
            ok = result.ok,
            tracks = listTracks(),
            data = result.data,
            errorCode = result.errorCode,
            message = result.message,
            suggestion = result.suggestion,
        )
    }
}

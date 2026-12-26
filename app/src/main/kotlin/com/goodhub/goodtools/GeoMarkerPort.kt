// 地图标记类型化端口（trip-plan S2）：读走 GeoMarkerStore（core 类型化快照），
// 写组装命令交 CommandGateway.dispatchUser（唯一写入口，AI 侧注册表物理分离）。
// 命令名与 :core GeoMarkerActions 同族（marker_add/update/delete + group_add/update/delete）；
// MARKER_DUPLICATE_HINT 属「带数据可继续」的软结果：UI 层以 force=true 重试放行。
// 纯 Kotlin，可 headless 单测；UI 不碰 KV / Command / JSON。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.service.GeoMarker
import com.goodhub.goodtools.core.service.GeoMarkerStore
import com.goodhub.goodtools.core.service.MarkerGroup

/** 写结果：结构化失败 + 写后最新标记/分组快照（standards §5.2）；data 透传动作载荷（导入预览/计数字段）。 */
data class MarkerWriteResult(
    val ok: Boolean,
    val markers: List<GeoMarker> = emptyList(),
    val groups: List<MarkerGroup> = emptyList(),
    val data: Any? = null,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

class GeoMarkerPort(
    /** 只读快照（geo S3 备份打包用）；写仍经 dispatchUser（R1）。 */
    val store: GeoMarkerStore,
    private val gateway: CommandGateway,
) {
    fun listMarkers(): List<GeoMarker> = store.listMarkers()

    fun listGroups(): List<MarkerGroup> = store.listGroups()

    fun add(
        name: String,
        lat: Double,
        lng: Double,
        category: String,
        note: String? = null,
        groupId: String? = null,
        force: Boolean = false,
        rating: Int? = null,
        trackId: String? = null,
    ): MarkerWriteResult = write(
        "marker_add",
        mapOf(
            "name" to name, "lat" to lat, "lng" to lng,
            "category" to category, "note" to note, "groupId" to groupId,
            "rating" to rating, "trackId" to trackId, "force" to force,
        ),
    )

    fun update(id: String, fields: Map<String, Any?>): MarkerWriteResult =
        write("marker_update", mapOf("id" to id) + fields)

    fun delete(id: String): MarkerWriteResult = write("marker_delete", mapOf("id" to id))

    fun groupAdd(name: String): MarkerWriteResult = write("group_add", mapOf("name" to name))

    fun groupUpdate(id: String, name: String): MarkerWriteResult =
        write("group_update", mapOf("id" to id, "name" to name))

    fun groupDelete(id: String): MarkerWriteResult = write("group_delete", mapOf("id" to id))

    /** 导出：返回 format/count/content 全文（GPX 已按 WGS-84 写出；JSON 坐标系显式声明）。 */
    fun export(format: String): MarkerExportResult {
        val result = gateway.dispatchUser(Command("marker_export", mapOf("format" to format)))
        val data = result.data as? Map<*, *>
        return MarkerExportResult(
            ok = result.ok,
            format = format,
            count = (data?.get("count") as? Int) ?: 0,
            content = data?.get("content") as? String ?: "",
            errorCode = result.errorCode,
            message = result.message,
        )
    }

    /** 导入：dryRun=true 只回预览（条数/跳过清单）不落库；逐条校验坏条目跳过。 */
    fun import(
        content: String,
        format: String,
        targetGroupId: String? = null,
        dryRun: Boolean = false,
    ): MarkerWriteResult = write(
        "marker_import",
        mapOf("content" to content, "format" to format, "targetGroupId" to targetGroupId, "dryRun" to dryRun),
    )

    private fun write(name: String, payload: Map<String, Any?>): MarkerWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        return MarkerWriteResult(
            ok = result.ok,
            markers = listMarkers(),
            groups = listGroups(),
            data = result.data,
            errorCode = result.errorCode,
            message = result.message,
            suggestion = result.suggestion,
        )
    }
}

/** 导出结果：全文经分享面板交付（UI 不落盘，系统分享决定去向）。 */
data class MarkerExportResult(
    val ok: Boolean,
    val format: String,
    val count: Int,
    val content: String,
    val errorCode: String? = null,
    val message: String? = null,
)

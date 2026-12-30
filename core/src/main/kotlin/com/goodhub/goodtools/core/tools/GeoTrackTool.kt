// 轨迹网关 action（geo S2）：track_list/get/export（R 档直读）+
// track_start/stop/pause/resume/delete（W 档只 buildCommand，校验下沉 GeoTrackActors——G3/R7）。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.mcp.SubAction
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.service.GeoTrackActions
import com.goodhub.goodtools.core.service.GeoTrackActors

/** W 档基类：execute 恒抛（R 档入口对 W 档物理不可达），isWrite 恒 true。 */
internal abstract class GeoTrackWriteSub : SubAction {
    override val isWrite: Boolean
        get() = true

    override fun execute(params: Map<String, Any?>): SubActionResult =
        throw UnsupportedOperationException("W 档子操作不得直接 execute")
}

/** UserCommandResult → SubActionResult 桥接：成功透传 data，失败渲染 [code] msg。 */
internal fun actorToResult(r: com.goodhub.goodtools.core.action.UserCommandResult): SubActionResult =
    if (r.ok) {
        @Suppress("UNCHECKED_CAST")
        jsonSuccess(r.data as Map<String, Any?>)
    } else {
        SubActionResult.error(r.errorCode ?: "UNKNOWN", "geo.track: ${r.errorCode}：${r.message}")
    }

/** track_start（W）：单开互斥（已有未闭合会话拒绝）。 */
internal class TrackStartSub(private val actors: GeoTrackActors) : GeoTrackWriteSub() {
    override val name = GeoTrackActions.START
    override val description =
        "开始 GPS 轨迹录制（单开互斥：已有未闭合会话返回 TRACK_ALREADY_OPEN）。" +
            "title 缺省 = 开始日期（同日多条自动加序号）；采样由 :app 前台服务承担（5s/5m 自适应，增量落盘）。"
    override val paramSignature = "track_start(title?: string) [全可选]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoTrackActions.START, params)
}

/** track_stop（W）：闭合当前录制（status=COMPLETED）。 */
internal class TrackStopSub(private val actors: GeoTrackActors) : GeoTrackWriteSub() {
    override val name = GeoTrackActions.STOP
    override val description = "结束 GPS 轨迹录制（无进行中会话返回 TRACK_NOT_OPEN）。"
    override val paramSignature = "track_stop() [无入参]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoTrackActions.STOP, params)
}

/** track_pause / track_resume（W）：中途暂停与继续（不拆段）。 */
internal class TrackPauseSub(private val actors: GeoTrackActors) : GeoTrackWriteSub() {
    override val name = GeoTrackActions.PAUSE
    override val description = "暂停轨迹录制（停采样停落盘；RECORDING 状态专用）。"
    override val paramSignature = "track_pause() [无入参]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoTrackActions.PAUSE, params)
}

internal class TrackResumeSub(private val actors: GeoTrackActors) : GeoTrackWriteSub() {
    override val name = GeoTrackActions.RESUME
    override val description = "继续轨迹录制（PAUSED 状态专用）。"
    override val paramSignature = "track_resume() [无入参]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoTrackActions.RESUME, params)
}

/** track_delete（W）：删除轨迹；关联标记 trackId 引用回落 null（标记独立存活）。 */
internal class TrackDeleteSub(private val actors: GeoTrackActors) : GeoTrackWriteSub() {
    override val name = GeoTrackActions.DELETE
    override val description = "删除轨迹：关联标记的 trackId 引用回落 null（标记独立存活，不删标记）。"
    override val paramSignature = "track_delete(id: string) [必填: id]"
    override fun buildCommand(params: Map<String, Any?>) = Command(GeoTrackActions.DELETE, params)
}

/** track_list（R）：轨迹概览（id/标题/起止/状态/里程/点数）。 */
internal class GeoTrackListSub(private val actors: GeoTrackActors) : SubAction {
    override val name = GeoTrackActions.LIST
    override val isWrite = false
    override val description = "读取轨迹概览列表（id/标题/起止时间/状态/里程/点数）。"
    override val paramSignature = "track_list() [无入参]"
    override fun execute(params: Map<String, Any?>): SubActionResult = actorToResult(actors.trackList(params))
}

/** track_get（R）：轨迹全文（stats + 抽稀点集 ≤80 点）。 */
internal class GeoTrackGetSub(private val actors: GeoTrackActors) : SubAction {
    override val name = GeoTrackActions.GET
    override val isWrite = false
    override val description =
        "读取轨迹全文：统计（里程/耗时/平均配速/爬升/点数）+ RDP 抽稀点集（≤80 点，GCJ-02）。"
    override val paramSignature = "track_get(id: string) [必填: id]"
    override fun execute(params: Map<String, Any?>): SubActionResult = actorToResult(actors.trackGet(params))
}

/** track_export（R）：GPX trk/trkseg（WGS-84 边界转换）。 */
internal class GeoTrackExportSub(private val actors: GeoTrackActors) : SubAction {
    override val name = GeoTrackActions.EXPORT
    override val isWrite = false
    override val description = "导出轨迹为 GPX（trk/trkseg，WGS-84 规范坐标，含海拔与时间戳）。"
    override val paramSignature = "track_export(id: string) [必填: id]"
    override fun execute(params: Map<String, Any?>): SubActionResult = actorToResult(actors.trackExport(params))
}

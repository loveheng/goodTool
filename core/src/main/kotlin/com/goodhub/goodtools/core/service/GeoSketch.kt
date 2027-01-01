// 徒手画线持久化（自由标注③）：手指在地图上画的自由折线，用完可存可删。
// 纪律同 GeoMeasure：GeoSketchStore（KV 持久化）+ 用户侧 Actor（写门禁），
// AI 侧不可触达（registerUser 用户侧注册表，不动 MCP 契约冻结）；校验在 Actor 内，
// 失败回结构化机器码 + suggestion；RDP 抽稀在保存链路下沉（core/geo rdpSimplify）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import com.goodhub.goodtools.core.action.parseDouble
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.geo.rdpSimplify
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

/** 已存徒手线：抽稀后点列 + 全长文案（lengthText 由 UI 侧计算传入，内核不重复算）。 */
data class SavedSketch(
    val id: String = "",
    val createdAt: Long = 0L,
    val points: List<MeasurePoint> = emptyList(),
    val lengthText: String = "",
)

/** 徒手线存储（UI 只读与 Actor 写共用同一实例，避免双源漂移）。 */
interface GeoSketchStore {
    fun listSketches(): List<SavedSketch>
    fun addSketch(sketch: SavedSketch): String
    fun deleteSketch(id: String): Boolean
}

/** 徒手线与测距同口径的防膨胀机械约束；点列抽稀后上限 200（画线天然比折线长）。 */
const val SKETCH_LIMIT = 50
const val SKETCH_POINT_LIMIT = 200

class SketchLimitExceeded(val limit: Int) : Exception("徒手画线已达上限 $limit")

class InMemoryGeoSketchStore : GeoSketchStore {
    private val sketches = mutableListOf<SavedSketch>()
    override fun listSketches(): List<SavedSketch> = sketches.toList()
    override fun addSketch(sketch: SavedSketch): String {
        if (sketches.size >= SKETCH_LIMIT) throw SketchLimitExceeded(SKETCH_LIMIT)
        sketches.add(sketch)
        return sketch.id
    }
    override fun deleteSketch(id: String): Boolean = sketches.removeAll { it.id == id }
}

class KvGeoSketchStore(
    private val kv: SettingsKv,
) : GeoSketchStore {
    private val gson = Gson()

    override fun listSketches(): List<SavedSketch> {
        val raw = kv.settingsGet(GEO_SKETCHES_KV_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = try {
            gson.fromJson(raw, Array<SavedSketch>::class.java)
        } catch (e: JsonSyntaxException) {
            throw IllegalArgumentException("geo_sketches 解码失败", e)
        }
        return arr.map { s -> s.copy(id = s.id, createdAt = s.createdAt, points = s.points) }
    }

    override fun addSketch(sketch: SavedSketch): String {
        val all = listSketches()
        if (all.size >= SKETCH_LIMIT) throw SketchLimitExceeded(SKETCH_LIMIT)
        save(all + sketch)
        return sketch.id
    }

    override fun deleteSketch(id: String): Boolean {
        val all = listSketches()
        val next = all.filterNot { it.id == id }
        if (next.size == all.size) return false
        save(next)
        return true
    }

    private fun save(sketches: List<SavedSketch>) {
        kv.settingsSet(mapOf(GEO_SKETCHES_KV_KEY to gson.toJson(sketches)))
    }

    companion object {
        const val GEO_SKETCHES_KV_KEY = "geo_sketches_v1"
    }
}

/** 徒手线用户侧 Actor：save/delete 两命令，AI 侧物理隔离不可触达。 */
class GeoSketchActors(
    private val store: GeoSketchStore,
) {
    fun register(gateway: CommandGateway) {
        gateway.registerUser("user_geo_sketch_save", ::saveSketch)
        gateway.registerUser("user_geo_sketch_delete", ::deleteSketch)
    }

    /** 保存徒手线。载荷 `{points: [{lat, lng}...], lengthText}`；保存前 RDP 抽稀（5m 阈值，上限 200 点）。 */
    fun saveSketch(cmd: Command): UserCommandResult {
        @Suppress("UNCHECKED_CAST")
        val rawPoints = cmd.payload["points"] as? List<Any?>
        if (rawPoints.isNullOrEmpty()) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少必填参数 points（非空点列）")
        }
        if (rawPoints.size < 2) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "points 数量越界（${rawPoints.size}，至少 2 个点）",
                suggestion = "徒手线至少 2 个点",
            )
        }
        val points = rawPoints.mapIndexed { i, p ->
            val lat = parseDouble((p as? Map<*, *>)?.get("lat"))
            val lng = parseDouble((p as? Map<*, *>)?.get("lng"))
            if (lat == null || lng == null || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
                return UserCommandResult.failure(
                    "INVALID_ARGUMENT",
                    "points[$i] 经纬度非法",
                    suggestion = "lat 取 -90~90，lng 取 -180~180（数值）",
                )
            }
            MeasurePoint(lat, lng)
        }
        // RDP 抽稀下沉（自由标注③架构裁决）：指迹采集点是屏幕像素密度级的，
        // 落库前按几何形状降噪，5m 阈值 + 200 点硬上限。
        val simplified = rdpSimplify(
            points.map { GeoPoint(it.lat, it.lng) },
            epsilonMeters = 5.0,
            maxPoints = SKETCH_POINT_LIMIT,
        ).map { MeasurePoint(it.lat, it.lng) }
        val sketch = SavedSketch(
            id = newSketchId(),
            createdAt = System.currentTimeMillis(),
            points = simplified,
            lengthText = (cmd.payload["lengthText"] as? String)?.trim().orEmpty(),
        )
        return try {
            store.addSketch(sketch)
            UserCommandResult.success(
                linkedMapOf<String, Any?>("id" to sketch.id, "count" to store.listSketches().size),
            )
        } catch (e: SketchLimitExceeded) {
            UserCommandResult.failure(
                "SKETCH_LIMIT_EXCEEDED",
                "徒手画线已达上限 ${e.limit} 条",
                suggestion = "删除不再需要的画线后再保存",
            )
        }
    }

    /** 删除徒手线。载荷 `{id}`。 */
    fun deleteSketch(cmd: Command): UserCommandResult {
        val id = cmd.payload["id"]
        if (id !is String || id.trim().isEmpty()) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少必填参数 id（徒手线 id）")
        }
        val deleted = store.deleteSketch(id.trim())
        if (!deleted) {
            return UserCommandResult.failure("NOT_FOUND", "徒手线 id 不存在：${id.trim()}")
        }
        return UserCommandResult.success(linkedMapOf<String, Any?>("deleted" to true, "count" to store.listSketches().size))
    }
}

private var sketchSeq = 0L
fun newSketchId(): String = "sketch_${System.currentTimeMillis()}_$sketchSeq".also { sketchSeq++ }

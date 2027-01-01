// 测距结果持久化（多层同显）：测距是四功能中唯一用完即弃的数据层——
// 本文件补齐「用完可存」：GeoMeasureStore（KV 持久化）+ 用户侧 Actor（写门禁）。
// 纪律同 GeoFavoriteActors：校验在 Actor 内，失败回结构化机器码 + suggestion；
// AI 侧不可触达（registerUser 用户侧注册表）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import com.goodhub.goodtools.core.action.parseDouble
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

/** 已保存测距结果：多点折线 + 距离摘要（distanceText 由 UI 侧计算传入，内核不重复算）。
 *  segTexts = 分段距离文案（与 points-1 对应），折叠列表展开明细用；旧数据缺省空列表。 */
data class SavedMeasure(
    val id: String = "",
    val distanceText: String = "",
    val createdAt: Long = 0L,
    val points: List<MeasurePoint> = emptyList(),
    val segTexts: List<String> = emptyList(),
)

data class MeasurePoint(val lat: Double = 0.0, val lng: Double = 0.0)

/** 测距结果存储（UI 只读与 Actor 写共用同一实例，避免双源漂移）。 */
interface GeoMeasureStore {
    fun listMeasures(): List<SavedMeasure>
    fun addMeasure(measure: SavedMeasure): String
    fun deleteMeasure(id: String): Boolean
}

/** 测距结果上限：与收藏/轨迹同口径的防膨胀机械约束。 */
const val MEASURE_LIMIT = 50
const val MEASURE_POINT_LIMIT = 50

class MeasureLimitExceeded(val limit: Int) : Exception("测距结果已达上限 $limit")

class InMemoryGeoMeasureStore : GeoMeasureStore {
    private val measures = mutableListOf<SavedMeasure>()
    override fun listMeasures(): List<SavedMeasure> = measures.toList()
    override fun addMeasure(measure: SavedMeasure): String {
        if (measures.size >= MEASURE_LIMIT) throw MeasureLimitExceeded(MEASURE_LIMIT)
        measures.add(measure)
        return measure.id
    }
    override fun deleteMeasure(id: String): Boolean = measures.removeAll { it.id == id }
}

class KvGeoMeasureStore(
    private val kv: SettingsKv,
) : GeoMeasureStore {
    private val gson = Gson()

    override fun listMeasures(): List<SavedMeasure> {
        val raw = kv.settingsGet(GEO_MEASURES_KV_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = try {
            gson.fromJson(raw, Array<SavedMeasure>::class.java)
        } catch (e: JsonSyntaxException) {
            throw IllegalArgumentException("geo_measures 解码失败", e)
        }
        return arr.map { m ->
            m.copy(id = m.id, distanceText = m.distanceText, createdAt = m.createdAt, points = m.points)
        }
    }

    override fun addMeasure(measure: SavedMeasure): String {
        val all = listMeasures()
        if (all.size >= MEASURE_LIMIT) throw MeasureLimitExceeded(MEASURE_LIMIT)
        save(all + measure)
        return measure.id
    }

    override fun deleteMeasure(id: String): Boolean {
        val all = listMeasures()
        val next = all.filterNot { it.id == id }
        if (next.size == all.size) return false
        save(next)
        return true
    }

    private fun save(measures: List<SavedMeasure>) {
        kv.settingsSet(mapOf(GEO_MEASURES_KV_KEY to gson.toJson(measures)))
    }

    companion object {
        const val GEO_MEASURES_KV_KEY = "geo_measures_v1"
    }
}

/** 测距结果用户侧 Actor：save/delete 两命令，AI 侧物理隔离不可触达。 */
class GeoMeasureActors(
    private val store: GeoMeasureStore,
) {
    fun register(gateway: CommandGateway) {
        gateway.registerUser("user_geo_measure_save", ::saveMeasure)
        gateway.registerUser("user_geo_measure_delete", ::deleteMeasure)
    }

    /** 保存测距结果。载荷 `{points: [{lat, lng}...], distanceText}`；折线 2~50 点。 */
    fun saveMeasure(cmd: Command): UserCommandResult {
        @Suppress("UNCHECKED_CAST")
        val rawPoints = cmd.payload["points"] as? List<Any?>
        if (rawPoints.isNullOrEmpty()) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少必填参数 points（非空点列）")
        }
        if (rawPoints.size < 2 || rawPoints.size > MEASURE_POINT_LIMIT) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "points 数量越界（${rawPoints.size}，须 2~$MEASURE_POINT_LIMIT）",
                suggestion = "测距折线至少 2 个点，至多 $MEASURE_POINT_LIMIT 个点",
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
        val distanceText = (cmd.payload["distanceText"] as? String)?.trim().orEmpty()
        // 分段距离文案（可选）：点数-1 条，超出按越界拒绝（与 points 同源的展示明细）。
        val rawSegs = cmd.payload["segTexts"] as? List<*>
        val segTexts = rawSegs?.map { it?.toString().orEmpty() } ?: emptyList()
        if (segTexts.size > points.size) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "segTexts 数量（${segTexts.size}）不得超过点数（${points.size}）",
                suggestion = "segTexts 每段一条，至多 points.size - 1 条",
            )
        }
        val measure = SavedMeasure(
            id = newSavedMeasureId(),
            distanceText = distanceText,
            createdAt = System.currentTimeMillis(),
            points = points,
            segTexts = segTexts,
        )
        return try {
            store.addMeasure(measure)
            UserCommandResult.success(
                linkedMapOf<String, Any?>("id" to measure.id, "count" to store.listMeasures().size),
            )
        } catch (e: MeasureLimitExceeded) {
            UserCommandResult.failure(
                "MEASURE_LIMIT_EXCEEDED",
                "测距结果已达上限 ${e.limit} 条",
                suggestion = "删除不再需要的测距结果后再保存",
            )
        }
    }

    /** 删除测距结果。载荷 `{id}`。 */
    fun deleteMeasure(cmd: Command): UserCommandResult {
        val id = cmd.payload["id"]
        if (id !is String || id.trim().isEmpty()) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少必填参数 id（测距结果 id）")
        }
        val deleted = store.deleteMeasure(id.trim())
        if (!deleted) {
            return UserCommandResult.failure("NOT_FOUND", "测距结果 id 不存在：${id.trim()}")
        }
        return UserCommandResult.success(linkedMapOf<String, Any?>("deleted" to true, "count" to store.listMeasures().size))
    }
}

private var measureSeq = 0L
fun newSavedMeasureId(): String = "measure_${System.currentTimeMillis()}_$measureSeq".also { measureSeq++ }

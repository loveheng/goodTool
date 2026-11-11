// 重要事件标记存储（P2-⑤，移植自 lib/service/marker_store.dart）：
// CalendarMarkerStore（读）+ CalendarMarkerWriter（写）端口的双实现。
// 标记是用户私有数据（calendar.md「Markers 一等公民」）。
//
// - [InMemoryMarkerStore]：单测 / Binder isolate——无平台通道依赖，进程重启即失。
// - [KvMarkerStore]：持久化（SettingsKv 端口承载，JSON 字符串列表；
//   Dart 侧对应 SharedPreferences 实现）。
//
// 纪律：写端口**只给命令 Actor 持有**（经装配件注入）；工具层只见读端口。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.calendar.CalendarMarker
import com.goodhub.goodtools.core.calendar.CalendarMarkerStore
import com.goodhub.goodtools.core.calendar.CalendarMarkerWriter
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.encode
import com.goodhub.goodtools.core.mcp.parseToPlain
import java.security.SecureRandom

/** SettingsKv 键（CalendarMarker JSON 字符串列表，Dart 侧同名 SharedPreferences 键）。 */
const val K_CALENDAR_MARKERS_PREF_KEY = "calendar_markers"

/** 编码（两实现共用，避免双写漂移）。 */
fun encodeMarker(m: CalendarMarker): String = encode(m.toJson())

/** 解码；坏行抛异常，由调用方转结构化错误——不静默跳过。 */
@Suppress("UNCHECKED_CAST")
fun decodeMarker(raw: String): CalendarMarker {
    val m = parseToPlain(raw) as Map<String, Any?>
    return CalendarMarker(
        id = m["id"] as String,
        title = m["title"] as String,
        originalDate = m["originalDate"] as String,
        baseYear = (m["baseYear"] as Number).toInt(),
        category = m["category"] as String,
        isAnnual = (m["isAnnual"] as? Boolean) ?: true,
        isLunar = (m["isLunar"] as? Boolean) ?: false,
        leapPolicy = (m["leapPolicy"] as? String) ?: "ignoreLeap",
    )
}

private val idRandom = SecureRandom()

/** `mk_` + 8 位十六进制（进程内足够唯一；删除按 id 精确匹配）。 */
fun newMarkerId(): String {
    val n = idRandom.nextLong() and 0xFFFFFFFFL
    return "mk_${n.toString(16).padStart(8, '0')}"
}

/** 内存实现：进程重启即失（读 + 写端口）。 */
open class InMemoryMarkerStore : CalendarMarkerStore, CalendarMarkerWriter {
    private val items = mutableListOf<CalendarMarker>()

    override fun list(rangeStart: String, rangeEnd: String, category: String?): List<CalendarMarker> =
        items.filter { category == null || it.category == category }

    override fun addMarker(
        originalDate: String,
        title: String,
        category: String,
        baseYear: Int?,
        isAnnual: Boolean,
        isLunar: Boolean,
        leapPolicy: String,
    ): String {
        val m = CalendarMarker(
            id = newMarkerId(),
            title = title,
            originalDate = originalDate.trim(),
            baseYear = baseYear ?: deriveBaseYear(originalDate),
            category = category,
            isAnnual = isAnnual,
            isLunar = isLunar,
            leapPolicy = leapPolicy,
        )
        items.add(m)
        return m.id
    }

    override fun deleteMarker(markerId: String): Boolean {
        val n = items.size
        items.removeAll { it.id == markerId }
        return items.size != n
    }
}

/** SettingsKv 承载的持久化实现（Dart 侧对应 SharedPrefsMarkerStore）。 */
class KvMarkerStore(private val kv: SettingsKv) : CalendarMarkerStore, CalendarMarkerWriter {

    override fun list(rangeStart: String, rangeEnd: String, category: String?): List<CalendarMarker> =
        decode().filter { category == null || it.category == category }

    override fun addMarker(
        originalDate: String,
        title: String,
        category: String,
        baseYear: Int?,
        isAnnual: Boolean,
        isLunar: Boolean,
        leapPolicy: String,
    ): String {
        val m = CalendarMarker(
            id = newMarkerId(),
            title = title,
            originalDate = originalDate.trim(),
            baseYear = baseYear ?: deriveBaseYear(originalDate),
            category = category,
            isAnnual = isAnnual,
            isLunar = isLunar,
            leapPolicy = leapPolicy,
        )
        save(decode() + m)
        return m.id
    }

    override fun deleteMarker(markerId: String): Boolean {
        val all = decode()
        val next = all.filter { it.id != markerId }
        if (next.size == all.size) return false
        save(next)
        return true
    }

    private fun decode(): List<CalendarMarker> {
        val raw = kv.settingsGet(K_CALENDAR_MARKERS_PREF_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = parseToPlain(raw) as? List<*> ?: return emptyList()
        return arr.mapNotNull { e ->
            @Suppress("UNCHECKED_CAST")
            (e as? Map<String, Any?>)?.let { decodeMarkerOf(it) }
        }
    }

    private fun decodeMarkerOf(m: Map<String, Any?>): CalendarMarker = CalendarMarker(
        id = m["id"] as String,
        title = m["title"] as String,
        originalDate = m["originalDate"] as String,
        baseYear = (m["baseYear"] as Number).toInt(),
        category = m["category"] as String,
        isAnnual = (m["isAnnual"] as? Boolean) ?: true,
        isLunar = (m["isLunar"] as? Boolean) ?: false,
        leapPolicy = (m["leapPolicy"] as? String) ?: "ignoreLeap",
    )

    private fun save(markers: List<CalendarMarker>) {
        kv.settingsSet(mapOf(K_CALENDAR_MARKERS_PREF_KEY to encode(markers.map { it.toJson() })))
    }
}

/** 从完整 `YYYY-MM-DD` 派生根年份（无年份格式时抛错——由调用方转结构化错误，
 *  不在此静默兜底为当年）。
 */
fun deriveBaseYear(originalDate: String): Int {
    val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(originalDate.trim())
        ?: throw IllegalArgumentException("originalDate 须为完整 YYYY-MM-DD；无年份格式必须显式传 baseYear")
    return m.groupValues[1].toInt()
}

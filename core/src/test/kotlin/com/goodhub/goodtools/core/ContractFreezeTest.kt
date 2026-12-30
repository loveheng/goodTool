// S1-1 契约冻结机械对账（SSOT = docs/project/contract-freeze.md）：
// 逐节 1:1 对账冻结面——断言挂即契约漂移，改契约须同轮改清单 + 本测试并在 devlog 留痕。
package com.goodhub.goodtools.core

import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.SettingsKv
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContractFreezeTest {

    private val kv: SettingsKv = InMemoryKv()

    /** core 模块根（gradle 测试工作目录 = 模块目录）。 */
    private val coreRoot: File = File("src/main/kotlin/com/goodhub/goodtools/core")

    private fun face() = buildDefaultToolFace(kv = kv)

    @Suppress("UNCHECKED_CAST")
    private fun actionsOf(toolName: String): List<String> {
        val schema = face().schemas().first { it["name"] == toolName }
        val props = (schema["inputSchema"] as Map<String, Any?>)["properties"] as Map<String, Any?>
        return (props["action"] as Map<String, Any?>)["enum"] as List<String>
    }

    /** 递归收集 core 源码中的引号字符串字面量。 */
    private fun literalsIn(root: File): Set<String> {
        require(root.exists()) { "源码目录不存在: ${root.absolutePath}" }
        val rx = Regex("\"([A-Za-z0-9_]+)\"")
        return root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { rx.findAll(it.readText()).map { m -> m.groupValues[1] } }
            .toSet()
    }

    // ---------------- §1 MCP 工具面：47 action 1:1 ----------------

    @Test
    fun `冻结①47 action 名单与契约清单逐项一致`() {
        val all = actionsOf("math_utility") + actionsOf("geo") + actionsOf("weather") + actionsOf("system_pim")
        assertEquals(
            setOf(
                "calc_eval", "unit_convert", "unit_list", "list_stats",
                "geo_compass", "geo_current", "geo_distance", "geo_geocode", "geo_ip_locate",
                "geo_reverse", "geo_route", "geo_search_poi", "geo_static_map",
                // trip-plan S1：标记/分组 CRUD（W）+ marker_list（R）。
                "marker_add", "marker_update", "marker_delete", "marker_list",
                "group_add", "group_update", "group_delete",
                // geo S1：本地检索（search 全文 / near 距离排序）。
                "marker_search", "marker_near",
                // geo S2：轨迹录制 8 action。
                "track_start", "track_stop", "track_pause", "track_resume",
                "track_list", "track_get", "track_delete", "track_export",
                "weather_air", "weather_forecast",
                "time_now", "calendar_date_calc", "calendar_date_diff", "calendar_feeds",
                "calendar_marker_add", "calendar_marker_delete", "calendar_marker_list",
                "calendar_month_grid", "calendar_query", "calendar_refresh", "calendar_resolve_date",
                "calendar_subscribe", "calendar_tz_convert", "calendar_unsubscribe", "calendar_workdays_between",
            ),
            all.toSet(),
            "47 action 全集漂移（含意外重复：all.size 应为 47）",
        )
        assertEquals(47, all.size)
    }

    @Test
    fun `冻结①b W 档 5 命令等于 CALENDAR_WRITE_ACTIONS`() {
        assertEquals(
            setOf(
                "calendar_subscribe", "calendar_unsubscribe", "calendar_refresh",
                "calendar_marker_add", "calendar_marker_delete",
            ),
            CALENDAR_WRITE_ACTIONS,
        )
    }

    // ---------------- §2 错误码两族 ----------------

    @Test
    fun `冻结②域错误码 ERR_ 全集在源码中一一在册`() {
        val frozen = setOf(
            "ERR_INVALID_URL", "ERR_INVALID_ARGUMENT", "ERR_PARSE_FAILED", "ERR_RATE_LIMITED",
            "ERR_NETWORK", "ERR_LOCATION_UNAVAILABLE", "ERR_CITY_NOT_FOUND", "ERR_FEED_NOT_FOUND",
            "ERR_CALENDAR_UNKNOWN", "ERR_CALENDAR_PERMISSION", "ERR_CALENDAR_SOURCE_UNAVAILABLE",
            "ERR_MARKER_NOT_FOUND", "ERR_RANGE_TOO_WIDE", "ERR_AMAP_KEY_MISSING", "ERR_AMAP_API",
            "ERR_AMAP_TIMEOUT", "ERR_AMAP_NETWORK", "ERR_WEATHER_UNKNOWN", "ERR_WEATHER_KEY_MISSING",
            "ERR_WEATHER_UNAUTHORIZED", "ERR_WEATHER_HOST_MISSING", "ERR_WEATHER_HOST_INVALID",
        )
        val inSource = literalsIn(coreRoot).filter { it.startsWith("ERR_") }.toSet()
        assertEquals(frozen, inSource, "源码 ERR_ 码与冻结清单不一致（多出或缺失都算漂移）")
    }

    @Test
    fun `冻结②b 通用结果码全集在源码中一一在册`() {
        val frozen = setOf(
            "INVALID_ARGUMENT", "MISSING_ARGUMENT", "PERMISSION_DENIED", "NOT_FOUND",
            "DIVISION_BY_ZERO", "MATH_DOMAIN_ERROR", "UNKNOWN_UNIT", "UNMATCHED_PARENTHESIS",
            "UNEXPECTED_TOKEN", "PII_MASK_PHONE_EMAIL",
        )
        val inSource = literalsIn(coreRoot).intersect(frozen)
        assertEquals(frozen, inSource, "源码通用结果码与冻结清单不一致")
    }

    // ---------------- §3 Binder 帧协议（协议面由 app 层承载，此处锚定常量存在性） ----------------

    @Test
    fun `冻结③协议面三方法在内核 schemas 面（initialize tools_list tools_call 由 SDK 承载）`() {
        val names = face().schemas().map { it["name"] }
        // Binder 帧透传 handleJsonRpc，协议面 = initialize / tools/list / tools/call；
        // 工具面收敛 4 域即透传面的 tools/list 结果面，锁 4 域防协议面扩张。
        assertEquals(listOf("math_utility", "geo", "weather", "system_pim"), names)
    }

    // ---------------- §4 端口面 9 Port ----------------

    @Test
    fun `冻结④ports 目录恰为 9 个冻结 Port 文件`() {
        assertEquals(
            setOf(
                "BinderStatusPort.kt",
                "CalculatorPort.kt", "CalendarPort.kt", "CalendarSnapshotPort.kt",
                "GeoLbsPort.kt", "GeoPort.kt", "GeoLastLocationPort.kt", "WeatherPort.kt",
                "OfflineMapPort.kt",
            ),
            File(coreRoot, "ports").listFiles()!!.filter { it.isFile }.map { it.name }.toSet(),
        )
    }

    // ---------------- §5 版本源 ----------------

    @Test
    fun `冻结⑤仓库根 version properties 两键存在`() {
        val props = java.util.Properties().apply {
            File("../version.properties").inputStream().use { load(it) }
        }
        assertTrue(props.getProperty("versionName")?.isNotBlank() == true, "versionName 缺失")
        assertTrue(props.getProperty("versionCode")?.isNotBlank() == true, "versionCode 缺失")
    }
}

// geo S1 单测：marker_search（全文子串）/ marker_near（Haversine 排序 + 半径截断）。
package com.goodhub.goodtools.core

import com.goodhub.goodtools.core.service.GeoMarker
import com.goodhub.goodtools.core.service.InMemoryGeoMarkerStore
import com.goodhub.goodtools.core.tools.GeoMarkerNearSub
import com.goodhub.goodtools.core.tools.GeoMarkerSearchSub
import com.google.gson.Gson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoMarkerSearchNearTest {

    private val gson = Gson()

    private fun store() = InMemoryGeoMarkerStore().apply {
        addMarker(GeoMarker(id = "m1", name = "宝藏咖啡馆", lat = 30.6570, lng = 104.0430,
            note = "适合办公", createdAt = 0L, updatedAt = 0L, rating = 5))
        addMarker(GeoMarker(id = "m2", name = "露营基地", lat = 30.7000, lng = 104.1000,
            note = "Watch Tower 日落", createdAt = 0L, updatedAt = 0L))
        addMarker(GeoMarker(id = "m3", name = "停车场", lat = 30.6571, lng = 104.0431,
            createdAt = 0L, updatedAt = 0L))
    }

    /** R 档成功出参：content[0].text 为 JSON 信封，解析回 Map 断言。 */
    private fun payload(r: com.goodhub.goodtools.core.mcp.SubActionResult): Map<*, *> =
        gson.fromJson(r.content.single()["text"].toString(), Map::class.java)

    private fun errCode(r: com.goodhub.goodtools.core.mcp.SubActionResult): String =
        r.content.single()["text"].toString().substringBefore("：").substringAfter("[").substringBefore("]")

    @Test
    fun `marker_search 标题与备注子串命中 大小写不敏感`() {
        val sub = GeoMarkerSearchSub(store())
        val r = sub.execute(mapOf("keywords" to "咖啡"))
        assertTrue(!r.isError) { "搜索应成功" }
        val d = payload(r)
        assertEquals(1.0, d["count"]) { "标题命中 1 条" }
        val r2 = sub.execute(mapOf("keywords" to "watch"))
        assertTrue(!r2.isError && (payload(r2)["count"] == 1.0)) { "备注大小写不敏感命中" }
    }

    @Test
    fun `marker_search 缺参与空词报错`() {
        val sub = GeoMarkerSearchSub(store())
        assertTrue(sub.execute(emptyMap()).isError) { "缺 keywords 报 MISSING_ARGUMENT" }
        assertTrue(sub.execute(mapOf("keywords" to "  ")).isError) { "空词报 INVALID_ARGUMENT" }
    }

    @Test
    fun `marker_near 距离升序且半径截断`() {
        val sub = GeoMarkerNearSub(store())
        val r = sub.execute(mapOf("lat" to 30.6570, "lng" to 104.0430))
        assertTrue(!r.isError) { "near 应成功" }
        val d = payload(r)
        assertEquals(3.0, d["count"]) { "无半径 = 全量排序" }
        val markers = d["markers"] as List<*>
        // 升序：宝藏咖啡馆与定点重合（0m）在前，露营基地（最远）在后。
        assertEquals("宝藏咖啡馆", (markers[0] as Map<*, *>)["name"])
        assertEquals("露营基地", (markers[2] as Map<*, *>)["name"])
        // 每条带 distanceMeters 出参。
        assertTrue((markers[0] as Map<*, *>)["distanceMeters"] != null) { "带距离出参" }
        // 半径截断：500m 内 = 重合点 + 停车场（约 14m），露营基地（数 km）被截。
        val r2 = sub.execute(mapOf("lat" to 30.6570, "lng" to 104.0430, "radiusMeters" to 500.0))
        assertEquals(2.0, payload(r2)["count"]) { "500m 半径截断" }
    }

    @Test
    fun `marker_near 越界坐标与非法半径报错`() {
        val sub = GeoMarkerNearSub(store())
        assertTrue(sub.execute(mapOf("lat" to 999.0, "lng" to 120.0)).isError) { "越界坐标报错" }
        assertTrue(sub.execute(mapOf("lat" to 30.0, "lng" to 120.0, "radiusMeters" to -1.0)).isError) { "负半径报错" }
        assertTrue(sub.execute(mapOf("lng" to 120.0)).isError) { "缺 lat 报错" }
    }
}

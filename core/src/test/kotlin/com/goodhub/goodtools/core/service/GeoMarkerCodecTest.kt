// trip-plan S3 单测：标记导入导出编解码（JSON/GPX 坐标边界转换、坏文件拒、部分成功、dryRun）。
package com.goodhub.goodtools.core.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class GeoMarkerCodecTest {

    private fun marker(id: String, name: String, lat: Double, lng: Double, groupId: String? = null) =
        GeoMarker(
            id = id, name = name, lat = lat, lng = lng,
            category = MarkerCategory.OTHER, groupId = groupId,
            createdAt = 0L, updatedAt = 0L,
        )

    // -----------------------------------------------------------------
    // JSON 往返（全量保真）
    // -----------------------------------------------------------------

    @Test
    fun `JSON 导出带 coordSys 声明且导入保真`() {
        val group = MarkerGroup(id = "g1", name = "成都", createdAt = 0L)
        val markers = listOf(
            marker("m1", "宽窄巷子", 30.6600, 104.0500, "g1").copy(note = "备注"),
        )
        val json = exportMarkersJson(markers, listOf(group))
        assertTrue(json.contains("\"coordSys\":\"GCJ-02\"")) { "JSON 必须显式声明坐标系" }
        val parsed = importMarkersJson(json)
        assertTrue(parsed.entries.size == 1) { "往返应还原 1 条" }
        val e = parsed.entries.single()
        assertTrue(e.name == "宽窄巷子" && e.lat == 30.6600 && e.lng == 104.0500) { "坐标/名称保真" }
        assertTrue(e.groupName == "成都") { "分组按名保真" }
        assertTrue(e.note == "备注") { "备注保真" }
    }

    @Test
    fun `JSON 结构坏抛 FORMAT_INVALID`() {
        assertThrows<MarkerImportFormatException> {
            importMarkersJson("{not json")
        }
        assertThrows<MarkerImportFormatException> {
            importMarkersJson("{\"coordSys\":\"WGS84\"}")
        }
    }

    @Test
    fun `JSON 全坏条目逐条越界报跳过`() {
        val parsed = importMarkersJson(
            """{"coordSys":"GCJ-02","markers":[
                {"name":"a","lat":999.0,"lng":120.0},
                {"name":"b","lat":30.0,"lng":120.0}
            ]}""",
        )
        assertTrue(parsed.entries.size == 1 && parsed.skipped.size == 1) { "越界条目跳过、合法条目保留" }
        assertTrue(parsed.skipped.single().reason.contains("坐标越界")) { "跳过原因可读" }
    }

    // -----------------------------------------------------------------
    // GPX：WGS-84 边界转换
    // -----------------------------------------------------------------

    @Test
    fun `GPX 导出坐标为 WGS-84 且与入库 GCJ-02 有偏移`() {
        val gpx = exportMarkersGpx(listOf(marker("m1", "锦里", 30.6570, 104.0430)))
        val parsed = importMarkersGpx(gpx)
        val e = parsed.entries.single()
        // 往返后应回到入库 GCJ-02 口径（允许 ±1e-4 舍入差）。
        assertEquals(30.6570, e.lat, 1e-4)
        assertEquals(104.0430, e.lng, 1e-4)
        // 导出文本里的 wpt 坐标（WGS-84）须与入库 GCJ-02 有可测偏移（几十至几百米量级）。
        val wgsLat = Regex("lat=\"([^\"]+)\"").find(gpx)!!.groupValues[1].toDouble()
        assertTrue(Math.abs(wgsLat - 30.6570) > 1e-4) { "GPX 文本应为 WGS-84 坐标，与 GCJ-02 有偏移" }
    }

    @Test
    fun `GPX 非法坐标跳过并给原因`() {
        val gpx = "<gpx><wpt lat=\"999.0\" lon=\"120.0\"><name>坏点</name></wpt>" +
            "<wpt lat=\"-31.0\" lon=\"121.0\"><name>好点</name></wpt></gpx>"
        val parsed = importMarkersGpx(gpx)
        assertTrue(parsed.entries.size == 1 && parsed.skipped.size == 1) { "坏条目跳过、好条目保留" }
        assertTrue(parsed.skipped.single().reason.contains("坐标越界")) { "跳过原因可读" }
    }

    @Test
    fun `GPX 无航点报 EMPTY_FILE 语义（零条目）`() {
        val parsed = importMarkersGpx("<gpx></gpx>")
        assertTrue(parsed.entries.isEmpty()) { "零航点 = 空文件语义（上层转 EMPTY_FILE）" }
    }

    // -----------------------------------------------------------------
    // Actor：dryRun 预览 / 部分成功 / 上限熔断
    // -----------------------------------------------------------------

    // -----------------------------------------------------------------
    // KML：WGS-84 边界转换（coordinates 为 lng,lat 序）
    // -----------------------------------------------------------------

    @Test
    fun `KML 导出坐标为 WGS-84 且往返回 GCJ-02`() {
        val kml = exportMarkersKml(listOf(marker("m1", "杜甫草堂", 30.6600, 104.0300)))
        assertTrue(kml.contains("<kml") && kml.contains("<Placemark>")) { "KML 结构完整" }
        val parsed = importMarkersKml(kml)
        val e = parsed.entries.single()
        assertEquals(30.6600, e.lat, 1e-4) { "往返后回到入库 GCJ-02 口径" }
        assertEquals(104.0300, e.lng, 1e-4) { "往返后回到入库 GCJ-02 口径" }
        // 导出文本里的 coordinates 是 lng,lat 序且为 WGS-84（与入库 GCJ-02 有可测偏移）。
        val lngLat = Regex("<coordinates>([^<]+)</coordinates>").find(kml)!!.groupValues[1].trim()
        val wgsLng = lngLat.split(",")[0].toDouble()
        assertTrue(Math.abs(wgsLng - 104.0300) > 1e-4) { "KML 文本应为 WGS-84，与 GCJ-02 有偏移" }
    }

    @Test
    fun `KML 零地标为空文件语义 非法坐标跳过`() {
        assertTrue(importMarkersKml("<kml><Document></Document></kml>").entries.isEmpty()) { "零地标 = 空文件语义" }
        val bad = importMarkersKml(
            "<kml><Placemark><name>坏</name><Point><coordinates>999.0,120.0</coordinates></Point></Placemark>" +
                "<Placemark><name>好</name><Point><coordinates>120.1,30.1</coordinates></Point></Placemark></kml>",
        )
        assertTrue(bad.entries.size == 1 && bad.skipped.size == 1) { "坏条目跳过、好条目保留" }
    }

    // -----------------------------------------------------------------
    // visited 轻属性（差异化②a）：JSON 往返保真
    // -----------------------------------------------------------------

    @Test
    fun `visited 字段 JSON 往返保真`() {
        val visitedMarker = marker("m1", "已去", 30.0, 120.0).copy(visited = true)
        val parsed = importMarkersJson(exportMarkersJson(listOf(visitedMarker), emptyList()))
        assertTrue(parsed.entries.single().visited) { "visited=true 应往返保真" }
    }

    @Test
    fun `GPX 导入 visited 默认 false`() {
        val parsed = importMarkersGpx("<gpx><wpt lat=\"30.0\" lon=\"120.0\"><name>点</name></wpt></gpx>")
        assertTrue(!parsed.entries.single().visited) { "GPX 无 visited 概念，默认 false" }
    }

    // -----------------------------------------------------------------
    // rating 星级（geo S1）：JSON/GPX/KML 三格式往返保真
    // -----------------------------------------------------------------

    @Test
    fun `rating JSON 往返保真`() {
        val rated = marker("m1", "五颗星", 30.0, 120.0).copy(rating = 5)
        val parsed = importMarkersJson(exportMarkersJson(listOf(rated), emptyList()))
        assertTrue(parsed.entries.single().rating == 5) { "rating=5 JSON 往返保真" }
    }

    @Test
    fun `rating GPX 往返保真`() {
        val rated = marker("m1", "三星", 30.0, 120.0).copy(rating = 3)
        val gpx = exportMarkersGpx(listOf(rated))
        assertTrue(gpx.contains("<rating>3</rating>")) { "GPX 导出带 rating 扩展元素" }
        val parsed = importMarkersGpx(gpx)
        assertTrue(parsed.entries.single().rating == 3) { "GPX rating 往返保真" }
    }

    @Test
    fun `rating KML 往返保真`() {
        val rated = marker("m1", "四星", 30.0, 120.0).copy(rating = 4)
        val parsed = importMarkersKml(exportMarkersKml(listOf(rated)))
        assertTrue(parsed.entries.single().rating == 4) { "KML rating 往返保真" }
    }

    @Test
    fun `外部导入无 rating 默认 null 越界值丢弃`() {
        // 外部标准 GPX（无扩展字段）导入 → rating 默认 null，不编造。
        assertTrue(importMarkersGpx("<gpx><wpt lat=\"30.0\" lon=\"120.0\"><name>点</name></wpt></gpx>")
            .entries.single().rating == null) { "外部导入 rating 默认 null" }
        // 越界 rating（非 1~5）丢弃不落值。
        val bad = importMarkersGpx("<gpx><wpt lat=\"30.0\" lon=\"120.0\"><name>点</name><rating>9</rating></wpt></gpx>")
        assertTrue(bad.entries.single().rating == null) { "越界 rating 丢弃" }
    }

    // -----------------------------------------------------------------
    // GeoJSON 导出（geo S1）：RFC 7946 FeatureCollection，WGS-84 [lng,lat]
    // -----------------------------------------------------------------

    @Test
    fun `GeoJSON 导出为 FeatureCollection 且坐标 WGS-84 lng,lat 序`() {
        val geojson = exportMarkersGeoJson(listOf(marker("m1", "锦里", 30.6570, 104.0430).copy(rating = 3)))
        assertTrue(geojson.contains("\"type\":\"FeatureCollection\"") && geojson.contains("\"type\":\"Feature\"")) {
            "GeoJSON 结构完整"
        }
        // coordinates = [lng, lat] 序且为 WGS-84（与入库 GCJ-02 有可测偏移）。
        val coords = Regex("\"coordinates\":\\[([^\\]]+)\\]").find(geojson)!!.groupValues[1].split(",").map { it.trim().toDouble() }
        assertEquals(2, coords.size) { "coordinates 数组 [lng, lat]" }
        assertTrue(Math.abs(coords[1] - 30.6570) > 1e-4) { "GeoJSON 坐标应为 WGS-84，与 GCJ-02 有偏移" }
        assertTrue(geojson.contains("\"name\":\"锦里\"") && geojson.contains("\"rating\":3")) { "属性保真" }
    }

    @Test
    fun `GeoJSON 导出空标记池仍是合法 FeatureCollection`() {
        val geojson = exportMarkersGeoJson(emptyList())
        assertTrue(geojson.contains("\"type\":\"FeatureCollection\"")) { "空池 = 零 feature 的 FeatureCollection" }
        assertTrue(geojson.contains("\"features\":[]")) { "features 空数组" }
    }
}

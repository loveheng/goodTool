// geo S2 单测：TrackMath 纯算（里程/耗时/配速/爬升/抽稀）+ 轨迹存储。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.geo.GeoPoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoTrackTest {

    private fun pt(lat: Double, lng: Double, ele: Double? = null, t: Long) =
        TrackPoint(lat, lng, ele, t)

    @Test
    fun `TrackMath 里程累加与耗时配速`() {
        // 纬度 1 度 ≈ 111.32km：北向两点间隔约 111km。
        val pts = listOf(
            pt(30.0, 120.0, t = 0),
            pt(30.5, 120.0, t = 500_000),
        )
        val s = TrackMath.stats(pts)
        assertEquals(2, s.pointCount) { "点数 = 2" }
        assertTrue(s.distanceMeters > 50_000) { "两点里程应 >50km，实际 ${s.distanceMeters}" }
        assertEquals(500L, s.durationSec) { "耗时 = 首末点差" }
        assertTrue(s.avgSpeedMps > 100) { "平均速度 = 里程/耗时" }
    }

    @Test
    fun `TrackMath 空轨迹零值`() {
        val s = TrackMath.stats(emptyList())
        assertEquals(0.0, s.distanceMeters)
        assertEquals(0L, s.durationSec)
        assertEquals(0, s.pointCount)
    }

    @Test
    fun `TrackMath 爬升带噪声阈值过滤`() {
        // 6m 上升 ×2 计入爬升；3m 抖动不计。
        val pts = listOf(
            pt(30.0, 120.0, ele = 100.0, t = 0),
            pt(30.0, 120.0, ele = 106.0, t = 1_000),
            pt(30.0, 120.0, ele = 103.0, t = 2_000),
            pt(30.0, 120.0, ele = 109.0, t = 3_000),
        )
        val s = TrackMath.stats(pts)
        assertTrue(s.ascentMeters == 12.0) { "两段 6m 上升（>5m 阈值）各计入，实际 ${s.ascentMeters}" }
    }

    @Test
    fun `TrackMath 无海拔全程 null 爬升为零`() {
        val pts = listOf(pt(30.0, 120.0, t = 0), pt(30.001, 120.0, t = 1_000))
        assertEquals(0.0, TrackMath.stats(pts).ascentMeters) { "海拔缺失不估算（fail-closed）" }
    }

    @Test
    fun `TrackMath simplify 保序且压缩点数`() {
        val pts = (0 until 100).map { pt(30.0 + it * 0.0001, 120.0, t = it * 1000L) }
        val simplified = TrackMath.simplify(pts)
        assertTrue(simplified.size <= 80) { "抽稀 ≤80 点，实际 ${simplified.size}" }
        assertTrue(simplified.first().t == 0L) { "保序：首点保留" }
        assertTrue(simplified.last().t == 99_000L) { "保序：末点保留" }
    }

    @Test
    fun `KvGeoTrackStore 往返保真与状态归位`() {
        val kv = mutableMapOf<String, String>()
        val fake = object : com.goodhub.goodtools.core.mcp.SettingsKv {
            override fun settingsGet(key: String): String? = kv[key]
            override fun settingsSet(values: Map<String, String>) = kv.putAll(values)
        }
        val store = KvGeoTrackStore(fake)
        val id = store.addTrack(
            GeoTrack(
                id = "t1", title = "川西线", startedAt = 0, endedAt = null,
                status = TrackStatus.RECORDING,
                points = listOf(pt(30.0, 120.0, ele = 500.0, t = 0)),
            ),
        )
        assertEquals("t1", id)
        val loaded = store.listTracks().single()
        assertEquals(TrackStatus.RECORDING, loaded.status)
        assertEquals("GCJ-02", loaded.coordSys)
        assertEquals(1, loaded.points.size)
        assertEquals(500.0, loaded.points.single().ele)
    }

    @Test
    fun `轨迹删除后标记 trackId 引用回落 由调用方处理`() {
        // 引用完整性口径：track_delete 返回 deleted=true 后，调用方（Actor）负责清理 marker.trackId。
        val store = InMemoryGeoTrackStore()
        store.addTrack(GeoTrack(id = "t1", title = "x", startedAt = 0))
        assertTrue(store.deleteTrack("t1")) { "删除命中" }
        assertTrue(!store.deleteTrack("t1")) { "重复删除返回 false" }
    }
}

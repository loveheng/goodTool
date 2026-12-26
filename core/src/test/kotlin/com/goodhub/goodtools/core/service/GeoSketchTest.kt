// 徒手画线内核单测：保存（RDP 抽稀 + 点上限）与删除往返 + 入参校验。
// 纪律同 GeoMeasure 内核测试：纯 JVM，InMemory store，不碰 KV 与 Android。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoSketchTest {

    private fun actors(): Pair<GeoSketchActors, InMemoryGeoSketchStore> {
        val store = InMemoryGeoSketchStore()
        return GeoSketchActors(store) to store
    }

    private fun saveCommand(points: List<Pair<Double, Double>>, lengthText: String = "1.2 km") =
        Command(
            "user_geo_sketch_save",
            linkedMapOf(
                "points" to points.map { linkedMapOf<String, Any?>("lat" to it.first, "lng" to it.second) },
                "lengthText" to lengthText,
            ),
        )

    @Test
    fun `save 与 delete 往返`() {
        val (actors, store) = actors()
        val gateway = CommandGateway().also { actors.register(it) }
        val r = gateway.dispatchUser(
            saveCommand(listOf(30.0 to 120.0, 30.001 to 120.0, 30.002 to 120.0)),
        )
        assertTrue(r.ok, "保存应成功：${r.errorCode}:${r.message}")
        assertEquals(1, store.listSketches().size)
        val id = (r.data as? Map<*, *>)?.get("id").toString()
        val d = gateway.dispatchUser(Command("user_geo_sketch_delete", mapOf("id" to id)))
        assertTrue(d.ok)
        assertEquals(0, store.listSketches().size)
    }

    @Test
    fun `save 落库前 RDP 抽稀与点上限`() {
        val (a, s) = actors()
        // 2000 个共线密集点（间距 ~0.0001°）：抽稀后应只剩首末两端共线点，远小于 200。
        val dense = List(2000) { (30.0 + it * 0.0001) to 120.0 }
        val r = a.saveSketch(saveCommand(dense))
        assertTrue(r.ok, "抽稀后保存应成功：${r.errorCode}:${r.message}")
        val sketch = s.listSketches().single()
        assertTrue(sketch.points.size <= SKETCH_POINT_LIMIT, "点数不得超过硬上限")
        assertTrue(sketch.points.size < dense.size, "密集共线指迹应被抽稀降噪")
    }

    @Test
    fun `save 少于 2 点与坐标越界拒绝`() {
        val (actors, store) = actors()
        val single = actors.saveSketch(saveCommand(listOf(30.0 to 120.0)))
        assertFalse(single.ok)
        assertEquals("INVALID_ARGUMENT", single.errorCode)
        val illegal = actors.saveSketch(saveCommand(listOf(30.0 to 120.0, 99.0 to 120.0)))
        assertFalse(illegal.ok, "纬度越界应拒绝")
        assertEquals("INVALID_ARGUMENT", illegal.errorCode)
        assertEquals(0, store.listSketches().size)
    }

    @Test
    fun `delete 不存在 id NOT_FOUND`() {
        val (actors, _) = actors()
        val r = actors.deleteSketch(Command("user_geo_sketch_delete", mapOf("id" to "sketch_none")))
        assertFalse(r.ok)
        assertEquals("NOT_FOUND", r.errorCode)
    }
}

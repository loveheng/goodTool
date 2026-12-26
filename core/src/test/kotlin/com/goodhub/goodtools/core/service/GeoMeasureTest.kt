// 测距结果持久化闭环单测（headless）：存储增删 + Actor 校验与用户侧命令路径。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.InMemoryKv
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoMeasureTest {

    private fun samplePoints(): List<MeasurePoint> = listOf(
        MeasurePoint(39.9042, 116.4074),
        MeasurePoint(39.9100, 116.4100),
        MeasurePoint(39.9150, 116.4150),
    )

    @Test
    fun `store - add list delete 闭环`() {
        val store = InMemoryGeoMeasureStore()
        val id = store.addMeasure(SavedMeasure(id = "m1", distanceText = "500 m", createdAt = 1L, points = samplePoints()))
        assertEquals("m1", id)
        assertEquals(1, store.listMeasures().size)
        assertTrue(store.deleteMeasure("m1"))
        assertFalse(store.deleteMeasure("m1"))
        assertEquals(0, store.listMeasures().size)
    }

    @Test
    fun `kv store - gson 序列化往返`() {
        val kv = InMemoryKv()
        val store = KvGeoMeasureStore(kv)
        store.addMeasure(SavedMeasure(id = "m1", distanceText = "500 m", createdAt = 1L, points = samplePoints(), segTexts = listOf("第1段 250 m", "第2段 250 m")))
        val reread = KvGeoMeasureStore(kv).listMeasures()
        assertEquals(1, reread.size)
        assertEquals("m1", reread[0].id)
        assertEquals("500 m", reread[0].distanceText)
        assertEquals(3, reread[0].points.size)
        assertEquals(2, reread[0].segTexts.size)
        assertEquals(39.9042, reread[0].points[0].lat, 1e-9)
        assertTrue(store.deleteMeasure("m1"))
        assertEquals(0, KvGeoMeasureStore(kv).listMeasures().size)
    }

    @Test
    fun `actor - save 校验与成功路径`() {
        val store = InMemoryGeoMeasureStore()
        val actors = GeoMeasureActors(store)
        val gateway = CommandGateway()
        actors.register(gateway)

        // 缺 points
        val missing = gateway.dispatchUser(Command("user_geo_measure_save", emptyMap()))
        assertFalse(missing.ok)
        assertEquals("MISSING_ARGUMENT", missing.errorCode)

        // 点数不足
        val tooFew = gateway.dispatchUser(
            Command("user_geo_measure_save", mapOf("points" to listOf(mapOf("lat" to 39.0, "lng" to 116.0)))),
        )
        assertFalse(tooFew.ok)
        assertEquals("INVALID_ARGUMENT", tooFew.errorCode)

        // 经纬度越界
        val outOfRange = gateway.dispatchUser(
            Command(
                "user_geo_measure_save",
                mapOf(
                    "points" to listOf(
                        mapOf("lat" to 200.0, "lng" to 116.0),
                        mapOf("lat" to 39.0, "lng" to 116.0),
                    ),
                ),
            ),
        )
        assertFalse(outOfRange.ok)
        assertEquals("INVALID_ARGUMENT", outOfRange.errorCode)

        // 成功路径
        val ok = gateway.dispatchUser(
            Command(
                "user_geo_measure_save",
                mapOf(
                    "points" to samplePoints().map { mapOf("lat" to it.lat, "lng" to it.lng) },
                    "distanceText" to "1.2 km",
                ),
            ),
        )
        assertTrue(ok.ok)
        assertEquals(1, store.listMeasures().size)
        assertEquals("1.2 km", store.listMeasures()[0].distanceText)
    }

    @Test
    fun `actor - delete 未存在回 NOT_FOUND`() {
        val gateway = CommandGateway()
        GeoMeasureActors(InMemoryGeoMeasureStore()).register(gateway)
        val r = gateway.dispatchUser(Command("user_geo_measure_delete", mapOf("id" to "nope")))
        assertFalse(r.ok)
        assertEquals("NOT_FOUND", r.errorCode)
    }
}

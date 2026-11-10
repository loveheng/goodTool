// 收藏地点测试，移植自 test/geo_favorite_test.dart：
// FavoritePlaceStore 闭环 / GeoFavoriteActors 用户侧校验 / 收藏夹分组 /
// 老数据迁移 / GeoMapPort 静态图 / FavoritePlaceView 映射。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.ports.FavoritePlaceView
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.groupFavoritesByFolder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.math.abs

class GeoFavoriteTest {

    // ------------------------------------------------------------------
    // FavoritePlaceStore（InMemory 双实现）
    // ------------------------------------------------------------------

    @Test
    fun `store - add list delete 闭环`() {
        val store = InMemoryFavoritePlaceStore()
        val id = store.addPlace(
            FavoritePlace(id = "geo_fav_00000001", name = "公司", lat = 39.9, lng = 116.4, address = "某地"),
        )
        assertEquals("geo_fav_00000001", id)
        val list = store.list()
        assertEquals(1, list.size)
        assertEquals("公司", list.single().name)
        assertEquals("GCJ02", list.single().coordSystem)
        assertTrue(store.deletePlace(id))
        assertTrue(store.list().isEmpty())
        // 重复删除：无匹配回 false（Actor 转 NOT_FOUND）。
        assertFalse(store.deletePlace(id))
    }

    @Test
    fun `store - 超上限抛 FavoriteLimitExceeded 不静默挤掉旧条目`() {
        val store = InMemoryFavoritePlaceStore()
        repeat(FAVORITE_PLACE_LIMIT) { i ->
            store.addPlace(
                FavoritePlace(id = "geo_fav_" + i.toString().padStart(8, '0'), name = "地点$i", lat = 0.0, lng = 0.0),
            )
        }
        assertThrows<FavoriteLimitExceeded> {
            store.addPlace(FavoritePlace(id = "geo_fav_overflow", name = "超出", lat = 0.0, lng = 0.0))
        }
        assertEquals(FAVORITE_PLACE_LIMIT, store.list().size)
    }

    // ------------------------------------------------------------------
    // GeoFavoriteActors（用户侧校验收口）
    // ------------------------------------------------------------------

    private fun newActors(): Triple<InMemoryFavoritePlaceStore, GeoFavoriteActors, CommandGateway> {
        val store = InMemoryFavoritePlaceStore()
        val actors = GeoFavoriteActors(store = store, writer = store)
        val gateway = CommandGateway()
        actors.register(gateway)
        return Triple(store, actors, gateway)
    }

    @Test
    fun `actor - 成功新增回 id 加条数确认（standards 轻量快照）`() {
        val (store, _, gateway) = newActors()
        val r = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "公司", "lat" to 39.9, "lng" to "116.4")),
        )
        assertTrue(r.ok)
        val data = r.data as Map<*, *>
        assertEquals(1, data["count"])
        assertEquals("公司", data["name"])
        assertEquals(data["id"], store.list().single().id)
    }

    @Test
    fun `actor - 缺 name 或空白 name - MISSING_ARGUMENT`() {
        val (_, _, gateway) = newActors()
        assertEquals(
            "MISSING_ARGUMENT",
            gateway.dispatchUser(Command("user_geo_favorite_add", mapOf("lat" to 1, "lng" to 2))).errorCode,
        )
        assertEquals(
            "MISSING_ARGUMENT",
            gateway.dispatchUser(Command("user_geo_favorite_add", mapOf("name" to "  ", "lat" to 1, "lng" to 2))).errorCode,
        )
    }

    @Test
    fun `actor - name 超 40 字符 - INVALID_ARGUMENT`() {
        val (_, _, gateway) = newActors()
        val r = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "长".repeat(41), "lat" to 1, "lng" to 2)),
        )
        assertEquals("INVALID_ARGUMENT", r.errorCode)
    }

    @Test
    fun `actor - 经纬度越界 - INVALID_ARGUMENT 不静默 clamp`() {
        val (_, _, gateway) = newActors()
        assertEquals(
            "INVALID_ARGUMENT",
            gateway.dispatchUser(Command("user_geo_favorite_add", mapOf("name" to "x", "lat" to 91, "lng" to 2))).errorCode,
        )
        assertEquals(
            "INVALID_ARGUMENT",
            gateway.dispatchUser(Command("user_geo_favorite_add", mapOf("name" to "x", "lat" to 1, "lng" to 181))).errorCode,
        )
    }

    @Test
    fun `actor - 未知 coordSystem 拒绝 WGS84 合法`() {
        val (store, _, gateway) = newActors()
        val bad = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "x", "lat" to 1, "lng" to 2, "coordSystem" to "BD09")),
        )
        assertEquals("INVALID_ARGUMENT", bad.errorCode)
        val good = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "x", "lat" to 1, "lng" to 2, "coordSystem" to "WGS84")),
        )
        assertTrue(good.ok)
        assertEquals("WGS84", store.list().single().coordSystem)
    }

    @Test
    fun `actor - 超上限 - FAVORITE_LIMIT_EXCEEDED`() {
        val (store, _, gateway) = newActors()
        repeat(FAVORITE_PLACE_LIMIT) { i ->
            store.addPlace(
                FavoritePlace(id = "geo_fav_" + i.toString().padStart(8, '0'), name = "地点$i", lat = 0.0, lng = 0.0),
            )
        }
        val r = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "超出", "lat" to 1, "lng" to 2)),
        )
        assertEquals("FAVORITE_LIMIT_EXCEEDED", r.errorCode)
    }

    @Test
    fun `actor - 删除成功回确认 id 不存在 NOT_FOUND 不静默成功`() {
        val (store, _, gateway) = newActors()
        val id = store.addPlace(FavoritePlace(id = "geo_fav_aa", name = "公司", lat = 1.0, lng = 2.0))
        val del = gateway.dispatchUser(Command("user_geo_favorite_delete", mapOf("id" to id)))
        assertTrue(del.ok)
        val delData = del.data as Map<*, *>
        assertEquals(true, delData["deleted"])
        assertEquals(0, delData["count"])
        val miss = gateway.dispatchUser(Command("user_geo_favorite_delete", mapOf("id" to "geo_fav_xx")))
        assertEquals("NOT_FOUND", miss.errorCode)
    }

    @Test
    fun `actor - AI 侧不可触达 AI dispatch 通道无 user_geo 命令 fail-closed`() {
        val (store, _, gateway) = newActors()
        // AI 侧派发按未登记拒绝（文本信封），绝不落到用户侧 Actor。
        val aiResult = gateway.dispatch(
            Command("user_geo_favorite_add", mapOf("name" to "x", "lat" to 1, "lng" to 2)),
        )
        assertTrue(aiResult.single()["text"].toString().contains("未开放给 AI"))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `actor - folder 缺省未分类 合法夹名落库并回显`() {
        val (store, _, gateway) = newActors()
        val noFolder = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "家", "lat" to 1, "lng" to 2)),
        )
        assertTrue(noFolder.ok)
        assertEquals("", (noFolder.data as Map<*, *>)["folder"])
        assertEquals("", store.list().single().folder)

        val withFolder = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "公司", "lat" to 3, "lng" to 4, "folder" to " 通勤 ")),
        )
        assertTrue(withFolder.ok)
        assertEquals("通勤", (withFolder.data as Map<*, *>)["folder"])
        assertEquals("通勤", store.list().single { it.name == "公司" }.folder)
    }

    @Test
    fun `actor - folder 超 20 字符拒绝 空白归未分类`() {
        val (store, _, gateway) = newActors()
        val long = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "x", "lat" to 1, "lng" to 2, "folder" to "夹".repeat(21))),
        )
        assertEquals("INVALID_ARGUMENT", long.errorCode)
        val blank = gateway.dispatchUser(
            Command("user_geo_favorite_add", mapOf("name" to "x", "lat" to 1, "lng" to 2, "folder" to "   ")),
        )
        assertTrue(blank.ok)
        assertEquals("", store.list().single().folder)
    }

    // ------------------------------------------------------------------
    // 收藏夹分组（groupFavoritesByFolder）
    // ------------------------------------------------------------------

    private fun v(id: String, folder: String) = FavoritePlaceView(
        id = id, name = "地点$id", lat = 0.0, lng = 0.0, coordSystem = "GCJ02", folder = folder,
    )

    @Test
    fun `分组 - 非空夹名字典序在前未分类恒最后组内保序`() {
        val groups = groupFavoritesByFolder(listOf(v("1", ""), v("2", "美食"), v("3", ""), v("4", "通勤"), v("5", "美食")))
        assertEquals(listOf("美食", "通勤", ""), groups.map { it.folder })
        assertEquals(listOf("2", "5"), groups[0].places.map { it.id })
        assertEquals(listOf("4"), groups[1].places.map { it.id })
        assertEquals(listOf("1", "3"), groups[2].places.map { it.id })
    }

    @Test
    fun `分组 - 全未分类单组空列表空分组`() {
        val all = groupFavoritesByFolder(listOf(v("1", ""), v("2", "")))
        assertEquals(1, all.size)
        assertEquals("", all.single().folder)
        assertTrue(groupFavoritesByFolder(emptyList()).isEmpty())
    }

    // ------------------------------------------------------------------
    // 老数据迁移（Gson 缺字段）
    // ------------------------------------------------------------------

    @Test
    fun `迁移 - KvStore 缺 folder 坐标系字段归位未分类与 GCJ02`() {
        // Gson 绕过构造器默认值：历史数据无 folder / coordSystem 须显式归位。
        val kv = InMemoryKv()
        kv.settingsSet(
            mapOf(
                GEO_FAVORITES_KV_KEY to
                    """[{"id":"geo_fav_old","name":"老收藏","lat":39.9,"lng":116.4}]""",
            ),
        )
        val p = KvFavoritePlaceStore(kv).list().single()
        assertEquals("", p.folder)
        assertEquals("GCJ02", p.coordSystem)
        assertEquals("老收藏", p.name)
    }

    // ------------------------------------------------------------------
    // GeoMapPort（静态图 URL）
    // ------------------------------------------------------------------

    @Test
    fun `GeoMapPort - 未配置 Key fail-closed 返 ERR_AMAP_KEY_MISSING`() {
        val port = GeoMapPort(readKey = { null }, readSecret = { null })
        val view = port.staticMapUrl(lat = 39.9, lng = 116.4)
        assertFalse(view.ok)
        assertEquals("ERR_AMAP_KEY_MISSING", view.errorCode)
        assertNull(view.url)
    }

    @Test
    fun `GeoMapPort - 配 Key 产出 https 静态图 URL 含标记与 key`() {
        val port = GeoMapPort(readKey = { "test-key" }, readSecret = { null })
        val view = port.staticMapUrl(lat = 39.9, lng = 116.4, label = "A")
        assertTrue(view.ok)
        val url = view.url!!
        assertTrue(url.startsWith("https://restapi.amap.com/v3/staticmap"))
        assertTrue(url.contains("key=test-key"))
        assertTrue(url.contains("116.400000%2C39.900000") || url.contains("116.400000,39.900000"))
    }

    @Test
    fun `GeoMapPort - WGS84 入参自动归一化到 GCJ-02 偏移可见`() {
        val port = GeoMapPort(readKey = { "k" }, readSecret = { null })
        val wgs = port.staticMapUrl(lat = 39.908722, lng = 116.397499, coordSystem = "WGS84")
        val gcj = port.staticMapUrl(lat = 39.908722, lng = 116.397499, coordSystem = "GCJ02")
        assertTrue(wgs.ok)
        assertTrue(gcj.ok)
        // WGS-84 → GCJ-02 在北京有数百米偏移，location 参数应不同。
        assertTrue(extractParam(wgs.url!!, "location") != extractParam(gcj.url!!, "location"))
    }

    // ------------------------------------------------------------------
    // FavoritePlaceView（类型化视图）
    // ------------------------------------------------------------------

    @Test
    fun `视图 - 域模型映射 address 缺省透传坐标格式化 6 位`() {
        val view = FavoritePlaceView.fromFavorite(
            FavoritePlace(id = "geo_fav_1", name = "公司", lat = 39.908722, lng = 116.397499),
        )
        assertNull(view.address)
        assertEquals("39.908722, 116.397499", view.formatted)
        assertEquals("GCJ02", view.coordSystem)
        val list = FavoritePlaceView.listFrom(
            listOf(
                FavoritePlace(id = "a", name = "a", lat = 0.0, lng = 0.0),
                FavoritePlace(id = "b", name = "b", lat = 0.0, lng = 0.0, address = "x"),
            ),
        )
        assertEquals(2, list.size)
        assertEquals("x", list[1].address)
    }

    @Test
    fun `视图 - WGS84 收藏点坐标可经内核归一化（内核件共用）`() {
        val g = CoordConvert.wgs84ToGcj02(GeoPoint(39.908722, 116.397499))
        assertTrue(abs(g.lat - 39.91) < 0.01)
        assertTrue(abs(g.lng - 116.40) < 0.01)
    }

    /** 从手动 URLEncoder 的 query 串提取参数（+ 号即空格，先还原再比对）。 */
    private fun extractParam(url: String, key: String): String? =
        url.substringAfter('?', "").split('&')
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')?.replace("%2C", ",")
}

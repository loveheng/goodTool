// trip-plan S1 单测：GeoMarker 模型 / 收藏幂等迁移 / Actor 校验与去重 / 网关 W 档派发。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.InMemoryKv
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class GeoMarkerTest {

    private fun marker(
        id: String = "geo_mk_t1",
        name: String = "测试点",
        lat: Double = 30.0,
        lng: Double = 120.0,
    ) = GeoMarker(id = id, name = name, lat = lat, lng = lng, createdAt = 0L, updatedAt = 0L)

    private fun favorite(id: String, name: String, folder: String = "") = FavoritePlace(
        id = id, name = name, lat = 31.0, lng = 121.0, folder = folder,
    )

    // -----------------------------------------------------------------
    // 幂等迁移（纯函数）
    // -----------------------------------------------------------------

    @Test
    fun `迁移一次生成标记且 folder 派生分组`() {
        val outcome = migrateFavorites(
            favorites = listOf(favorite("geo_fav_a", "甲", "成都之行"), favorite("geo_fav_b", "乙")),
            existingMarkers = emptyList(),
            existingGroups = emptyList(),
            migratedMap = emptyMap(),
        )
        assertTrue(outcome.migrated == 2) { "应新迁移 2 条，实际 ${'$'}{outcome.migrated}" }
        assertTrue(outcome.markers.size == 2) { "标记池应 2 条" }
        val grouped = outcome.markers.first { it.migratedFrom == "geo_fav_a" }
        assertTrue(outcome.groups.any { it.id == grouped.groupId && it.name == "成都之行" }) {
            "folder 应派生同名分组"
        }
        assertTrue(outcome.markers.first { it.migratedFrom == "geo_fav_b" }.groupId == null) {
            "无 folder 收藏应回落未分组"
        }
    }

    @Test
    fun `迁移重入幂等跳过已完成条目`() {
        val first = migrateFavorites(
            listOf(favorite("geo_fav_a", "甲")),
            emptyList(), emptyList(), emptyMap(),
        )
        val second = migrateFavorites(
            listOf(favorite("geo_fav_a", "甲"), favorite("geo_fav_b", "乙")),
            first.markers, first.groups, first.migratedMap,
        )
        assertTrue(second.migrated == 1) { "重入只应补迁 1 条，实际 ${'$'}{second.migrated}" }
        assertTrue(second.markers.size == 2) { "标记池不重复堆积" }
    }

    @Test
    fun `同源迁移 markerId 稳定`() {
        val outcome = migrateFavorites(
            listOf(favorite("geo_fav_a", "甲")),
            emptyList(), emptyList(), emptyMap(),
        )
        assertTrue(outcome.markers.single().id == "geo_mk_a") { "markerId 应由源收藏 id 稳定派生" }
    }

    @Test
    fun `待迁移超上限拒并报条数`() {
        // GEO_MARKER_LIMIT=500：501 条待迁必溢出（标记池为空，pending=501 > 500）。
        val favs = (1..(GEO_MARKER_LIMIT + 1)).map { favorite("geo_fav_$it", "点$it") }
        assertThrows<MarkerMigrationOverflow> {
            migrateFavorites(favs, emptyList(), emptyList(), emptyMap())
        }
    }

    // -----------------------------------------------------------------
    // KV 包装：重入不堆积
    // -----------------------------------------------------------------

    @Test
    fun `KV 迁移包装重入幂等`() {
        val kv = InMemoryKv()
        val store = KvGeoMarkerStore(kv)
        val favs = listOf(favorite("geo_fav_a", "甲"))
        val r1 = migrateFavoritesInto(store, kv, favs)
        val r2 = migrateFavoritesInto(store, kv, favs)
        assertTrue(r1 == 1 && r2 == 0) { "首次迁 1 条、重入 0 条，实际 r1=$r1 r2=$r2" }
        assertTrue(store.listMarkers().size == 1) { "标记池不重复" }
    }

    // -----------------------------------------------------------------
    // Actor 校验与去重
    // -----------------------------------------------------------------

    private fun actors(): GeoMarkerActors {
        // 同实例双端口：读与写必须同一 store（单测口径与生产装配一致）。
        val store = InMemoryGeoMarkerStore()
        return GeoMarkerActors(store, store)
    }

    @Test
    fun `marker_add 缺类别报 INVALID_ARGUMENT 不默认兜底`() {
        val r = actors().markerAdd(
            mapOf("name" to "无类别", "lat" to 30.0, "lng" to 120.0),
        )
        assertTrue(!r.ok && r.errorCode == "INVALID_ARGUMENT") { "缺 category 应拒绝，实际 $r" }
    }

    @Test
    fun `marker_add 显式 null rating 视为未传不拒（模拟器回归）`() {
        // GeoMarkerPort 恒带 rating 键（null 值）；显式 null 须视为未传，不得判非法。
        val a = actors()
        val r = a.markerAdd(
            mapOf("name" to "null评分", "lat" to 30.0, "lng" to 120.0, "category" to "OTHER", "rating" to null),
        )
        assertTrue(r.ok) { "显式 null rating 应成功，实际 $r" }
        val m = a.listMarkers().single()
        assertTrue(m.rating == null) { "rating 应为 null（未评）" }
    }

    @Test
    fun `marker_add 非法 category 拒绝`() {
        val r = actors().markerAdd(
            mapOf("name" to "x", "lat" to 30.0, "lng" to 120.0, "category" to "RESTAURANT"),
        )
        assertTrue(!r.ok && r.errorCode == "INVALID_ARGUMENT") { "未知 category 应拒绝" }
    }

    @Test
    fun `50m 同名命中去重提示 force 后成功`() {
        val a = actors().also {
            it.markerAdd(
                mapOf("name" to "宽窄巷子", "lat" to 30.6600, "lng" to 104.0500, "category" to "SCENIC"),
            )
        }
        val dup = a.markerAdd(
            mapOf("name" to "宽窄巷子", "lat" to 30.6601, "lng" to 104.0501, "category" to "FOOD"),
        )
        assertTrue(!dup.ok && dup.errorCode == "MARKER_DUPLICATE_HINT") { "50m 同名应命中去重提示" }
        val forced = a.markerAdd(
            mapOf(
                "name" to "宽窄巷子", "lat" to 30.6601, "lng" to 104.0501,
                "category" to "FOOD", "force" to true,
            ),
        )
        assertTrue(forced.ok) { "force=true 应放行，实际 $forced" }
    }

    @Test
    fun `marker_update 部分字段替换且未知 id NOT_FOUND`() {
        val a = actors().also {
            it.markerAdd(mapOf("name" to "旧名", "lat" to 30.0, "lng" to 120.0, "category" to "OTHER"))
        }
        val id = a.listMarkerIds().single()
        val r = a.markerUpdate(mapOf("id" to id, "name" to "新名"))
        assertTrue(r.ok) { "更新应成功：$r" }
        val nf = a.markerUpdate(mapOf("id" to "geo_mk_none", "name" to "x"))
        assertTrue(!nf.ok && nf.errorCode == "NOT_FOUND") { "未知 id 应 NOT_FOUND" }
    }

    @Test
    fun `group_delete 组内标记回落未分组`() {
        val a = actors()
        val g = a.groupAdd(mapOf("name" to "组一"))
        assertTrue(g.ok) { "建组应成功：$g" }
        val groupId = (g.data as Map<*, *>)["id"] as String
        val m = a.markerAdd(mapOf("name" to "点", "lat" to 30.0, "lng" to 120.0, "category" to "OTHER", "groupId" to groupId))
        assertTrue(m.ok) { "带组建标应成功：$m" }
        val del = a.groupDelete(mapOf("id" to groupId))
        assertTrue(del.ok) { "删组应成功：$del" }
        val released = (del.data as Map<*, *>)["releasedMarkers"] as Int
        assertTrue(released == 1) { "应释放 1 条标记，实际 $released" }
        assertTrue(a.listMarkers().single().groupId == null) { "组内标记应回落未分组" }
    }

    @Test
    fun `group 同名拒绝 MARKER_GROUP_EXISTS`() {
        val a = actors()
        a.groupAdd(mapOf("name" to "重复"))
        val r = a.groupAdd(mapOf("name" to "重复"))
        assertTrue(!r.ok && r.errorCode == "MARKER_GROUP_EXISTS") { "同名分组应拒绝" }
    }

    // -----------------------------------------------------------------
    // 网关 W 档派发（CategoryTool buildCommand → gateway → Actor）
    // -----------------------------------------------------------------

    @Test
    fun `marker_add 经网关派发成功`() {
        val store = InMemoryGeoMarkerStore()
        val gateway = CommandGateway()
        GeoMarkerActors(store, store).register(gateway)
        val result = gateway.dispatch(
            Command(
                "marker_add",
                mapOf("name" to "网关点", "lat" to 30.0, "lng" to 120.0, "category" to "SCENIC"),
            ),
        )
        assertTrue(result.first()["type"] == "text") { "AI 侧返回文本信封" }
        assertTrue((result.first()["text"] as String).contains("网关点")) { "写后回显名称" }
        assertTrue(store.listMarkers().size == 1) { "落库 1 条" }
    }

    @Test
    fun `未登记命令网关拒绝`() {
        val gateway = CommandGateway()
        val result = gateway.dispatch(Command("marker_add", emptyMap()))
        assertTrue((result.first()["text"] as String).contains("未开放给 AI")) { "未登记即拒" }
    }

    /** 测试辅助：经 Actor 建标后收集 id。 */
    private fun GeoMarkerActors.listMarkerIds(): List<String> =
        listMarkers().map { it.id }
}

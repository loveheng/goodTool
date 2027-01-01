// markerUpdate 显式 null / 键存在语义钉子（C3 方案 A 重写保真）：
// note/groupId「键存在即动，显式 null = 清除」；visited 显式 null = 非法；
// rating 显式 null = 不动。存量 GeoMarkerTest 只覆盖部分字段替换，未钉 null 清除语义。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.mcp.InMemoryKv
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoMarkerUpdateNullClearTest {

    private fun actors(): GeoMarkerActors {
        val store = InMemoryGeoMarkerStore()
        return GeoMarkerActors(store, store)
    }

    private fun seed(a: GeoMarkerActors): String {
        a.markerAdd(
            mapOf(
                "name" to "旧名", "lat" to 30.0, "lng" to 120.0, "category" to "OTHER",
                "note" to "旧备注", "rating" to 3,
            ),
        )
        return a.listMarkers().single().id
    }

    @Test
    fun `note 显式null清除 空串保留`() {
        val a = actors()
        val id = seed(a)
        val r = a.markerUpdate(mapOf("id" to id, "note" to null))
        assertTrue(r.ok) { "显式 null note 应清除成功：$r" }
        assertNull(a.listMarkers().single().note)
        val r2 = a.markerUpdate(mapOf("id" to id, "note" to ""))
        assertTrue(r2.ok) { "空串 note 原样保留（update 无 ifEmpty 归一）：$r2" }
        assertEquals("", a.listMarkers().single().note)
    }

    @Test
    fun `groupId 显式null清除 非法类型拒`() {
        val a = actors()
        val g = a.groupAdd(mapOf("name" to "组一"))
        val groupId = (g.data as Map<*, *>)["id"] as String
        val id = seed(a)
        assertTrue(a.markerUpdate(mapOf("id" to id, "groupId" to groupId)).ok) { "挂组成功" }
        assertEquals(groupId, a.listMarkers().single().groupId)
        val clear = a.markerUpdate(mapOf("id" to id, "groupId" to null))
        assertTrue(clear.ok) { "显式 null groupId 应解除分组：$clear" }
        assertNull(a.listMarkers().single().groupId)
        val bad = a.markerUpdate(mapOf("id" to id, "groupId" to 42))
        assertFalse(bad.ok) { "类型错拒" }
        assertEquals("INVALID_ARGUMENT", bad.errorCode)
        assertEquals("groupId 须为非空字符串或 null", bad.message)
    }

    @Test
    fun `visited 显式null拒 rating显式null不动`() {
        val a = actors()
        val id = seed(a)
        val visitedNull = a.markerUpdate(mapOf("id" to id, "visited" to null))
        assertFalse(visitedNull.ok) { "update 显式 null visited 应拒（无 null 分支）" }
        assertEquals("INVALID_ARGUMENT", visitedNull.errorCode)
        val ratingNull = a.markerUpdate(mapOf("id" to id, "rating" to null))
        assertTrue(ratingNull.ok) { "显式 null rating 视为未传不动" }
        assertEquals(3, a.listMarkers().single().rating)
    }

    @Test
    fun `部分字段替换与越界检查保真`() {
        val a = actors()
        val id = seed(a)
        val r = a.markerUpdate(mapOf("id" to id, "name" to "新名", "visited" to true))
        assertTrue(r.ok) { "合并更新成功：$r" }
        val m = a.listMarkers().single()
        assertEquals("新名", m.name)
        assertTrue(m.visited) { "visited 宽容解析生效" }
        assertEquals(30.0, m.lat) { "未提供字段保留旧值" }
        val oob = a.markerUpdate(mapOf("id" to id, "lat" to 95.0))
        assertEquals("INVALID_ARGUMENT", oob.errorCode) { "合并后越界拒" }
    }

    @Test
    fun `kv 装配下 marker_update 等价可用`() {
        val store = KvGeoMarkerStore(InMemoryKv())
        val a = GeoMarkerActors(store, store)
        val id = seed(a)
        assertTrue(a.markerUpdate(mapOf("id" to id, "name" to "KV名")).ok)
    }
}

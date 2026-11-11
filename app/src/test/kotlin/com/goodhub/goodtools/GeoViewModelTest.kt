// 地图页 ViewModel 单测：相机/导航/路线态持久化（SavedStateHandle）、fitToPoints 估算。
package com.goodhub.goodtools

import androidx.lifecycle.SavedStateHandle
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.ports.PlaceView
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoViewModelTest {

    private fun vm() = GeoViewModel(SavedStateHandle())

    @Test
    fun `相机 setter 即时更新 StateFlow`() {
        val v = vm()
        v.setLat("31.2304")
        v.setLng("121.4737")
        v.setZoom(10f)
        assertEquals("31.2304", v.lat.value)
        assertEquals("121.4737", v.lng.value)
        assertEquals(10f, v.zoom.value)
    }

    @Test
    fun `tab 与路线态 setter 即时更新 StateFlow`() {
        val v = vm()
        v.setTab("route")
        v.setRouteMode("walking")
        v.setRouteCity("上海")
        assertEquals("route", v.tab.value)
        assertEquals("walking", v.routeMode.value)
        assertEquals("上海", v.routeCity.value)
    }

    @Test
    fun `起终点 setter 接收 PlaceView`() {
        val v = vm()
        v.setOrigin(PlaceView(name = "我的位置", lat = 39.9, lng = 116.4, address = null))
        v.setDestination(PlaceView(name = "目的地", lat = 31.2, lng = 121.4, address = null))
        assertNotNull(v.origin.value)
        assertEquals("我的位置", v.origin.value?.name)
        assertNotNull(v.destination.value)
        assertEquals("目的地", v.destination.value?.name)
    }

    @Test
    fun `fitToPoints 单点保持中心、空跨度给默认 15 缩放`() {
        val v = vm()
        v.fitToPoints(listOf(GeoPoint(39.9042, 116.4074)))
        assertEquals("39.904200", v.lat.value)
        assertEquals("116.407400", v.lng.value)
        assertEquals(15f, v.zoom.value)
    }

    @Test
    fun `fitToPoints 多点收敛中心并把缩放夹紧到合法区间`() {
        val v = vm()
        v.fitToPoints(
            listOf(
                GeoPoint(39.0, 116.0),
                GeoPoint(41.0, 118.0),
            ),
        )
        // 中心为两点中点。
        assertEquals("40.000000", v.lat.value)
        assertEquals("117.000000", v.lng.value)
        // 跨度约 2 度 → 缩放应在合理区间且被夹紧。
        assertTrue(v.zoom.value >= 3f && v.zoom.value <= 18f)
        assertTrue(v.zoom.value < 15f)
    }
}

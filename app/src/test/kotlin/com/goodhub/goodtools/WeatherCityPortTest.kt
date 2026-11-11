// 城市写路径回归：写必须经用户侧网关、写后回最新列表、失败 fail-closed。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.service.InMemoryWeatherCityStore
import com.goodhub.goodtools.core.service.WeatherCityActors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WeatherCityPortTest {

    private class Fixture {
        val store = InMemoryWeatherCityStore()
        val gateway = CommandGateway()
        val port = WeatherCityPort(store, gateway)
    }

    private fun wired(): Fixture = Fixture().also {
        WeatherCityActors(it.store, it.store).register(it.gateway)
    }

    @Test
    fun `添加城市写经用户网关并回最新列表`() {
        val f = wired()
        val r = f.port.add("北京", 39.9, 116.4, "101010100")
        assertTrue(r.ok)
        assertEquals(1, r.cities.size)
        assertEquals("北京", r.cities.first().name)
        assertEquals("101010100", r.cities.first().locationId)
    }

    @Test
    fun `删除城市回空列表`() {
        val f = wired()
        val added = f.port.add("上海", 31.2, 121.5)
        val removed = f.port.delete(added.cities.first().id)
        assertTrue(removed.ok)
        assertTrue(removed.cities.isEmpty())
    }

    @Test
    fun `未登记命令 fail-closed 且列表不变`() {
        val f = Fixture()
        val r = f.port.add("北京", 39.9, 116.4)
        assertFalse(r.ok)
        assertEquals("USER_COMMAND_NOT_REGISTERED", r.errorCode)
        assertTrue(r.cities.isEmpty())
    }

    @Test
    fun `越界纬度由 Actor 拒绝`() {
        val f = wired()
        val r = f.port.add("北极圈外", 91.0, 0.0)
        assertFalse(r.ok)
        assertEquals("INVALID_ARGUMENT", r.errorCode)
        assertTrue(r.cities.isEmpty())
    }

    @Test
    fun `重名城市由 Actor 拒绝`() {
        val f = wired()
        assertTrue(f.port.add("北京", 39.9, 116.4).ok)
        val r = f.port.add("北京", 40.0, 116.5)
        assertFalse(r.ok)
        assertEquals("WEATHER_CITY_DUPLICATE", r.errorCode)
        assertEquals(1, r.cities.size)
    }

    @Test
    fun `删除不存在 id 回 NOT_FOUND`() {
        val f = wired()
        val r = f.port.delete("wx_city_none")
        assertFalse(r.ok)
        assertEquals("NOT_FOUND", r.errorCode)
    }
}

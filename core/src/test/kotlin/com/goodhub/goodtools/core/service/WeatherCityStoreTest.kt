// 天气城市存储与用户侧命令校验测试（移植自 test/weather_city_store_test.dart）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@Suppress("UNCHECKED_CAST")
private fun castData(r: UserCommandResult): Map<String, Any?>? = r.data as? Map<String, Any?>

class WeatherCityStoreTest {

    // ---------------- WeatherCityStore · 内存实现 ----------------

    @Test
    fun `新增后可读回 按 id 精确删除`() {
        val store = InMemoryWeatherCityStore()
        val id = store.addCity(
            WeatherCity(
                id = "wx_city_a",
                name = "北京市 朝阳区",
                lat = 39.92,
                lng = 116.43,
                locationId = "101010300",
            ),
        )
        assertEquals("wx_city_a", id)
        assertEquals("北京市 朝阳区", store.list().single().name)

        assertTrue(store.deleteCity("wx_city_a"))
        assertTrue(store.list().isEmpty())
        assertFalse(store.deleteCity("wx_city_a"))
    }

    @Test
    fun `重名（trim 后全等）拒绝且不静默覆盖`() {
        val store = InMemoryWeatherCityStore()
        store.addCity(WeatherCity(id = "wx_city_a", name = "北京市 朝阳区", lat = 1.0, lng = 2.0))
        assertThrows(WeatherCityDuplicate::class.java) {
            store.addCity(WeatherCity(id = "wx_city_b", name = " 北京市 朝阳区 ", lat = 3.0, lng = 4.0))
        }
        assertEquals(1, store.list().size)
    }

    @Test
    fun `达到上限后拒绝新增（不挤掉旧条目）`() {
        val store = InMemoryWeatherCityStore()
        for (i in 0 until WEATHER_CITY_LIMIT) {
            store.addCity(WeatherCity(id = "wx_city_$i", name = "城市$i", lat = i.toDouble(), lng = 0.0))
        }
        assertThrows(WeatherCityLimitExceeded::class.java) {
            store.addCity(WeatherCity(id = "wx_city_x", name = "溢出城", lat = 0.0, lng = 0.0))
        }
        assertEquals(WEATHER_CITY_LIMIT, store.list().size)
    }

    // ---------------- WeatherCityActors · 用户侧命令校验 ----------------

    @Test
    fun `缺 name 或坐标 MISSING_ARGUMENT`() {
        val store = InMemoryWeatherCityStore()
        val actors = WeatherCityActors(store = store, writer = store)
        val r1 = actors.addCity(UserWeatherCityAddCommand(linkedMapOf("lat" to 1, "lng" to 2)))
        assertEquals("MISSING_ARGUMENT", r1.errorCode)
        val r2 = actors.addCity(UserWeatherCityAddCommand(linkedMapOf("name" to "北京")))
        assertEquals("MISSING_ARGUMENT", r2.errorCode)
    }

    @Test
    fun `坐标越界 INVALID_ARGUMENT`() {
        val store = InMemoryWeatherCityStore()
        val actors = WeatherCityActors(store = store, writer = store)
        val r = actors.addCity(UserWeatherCityAddCommand(linkedMapOf("name" to "北京", "lat" to 91, "lng" to 0)))
        assertEquals("INVALID_ARGUMENT", r.errorCode)
    }

    @Test
    fun `成功写入回确认（id 加 count）`() {
        val store = InMemoryWeatherCityStore()
        val actors = WeatherCityActors(store = store, writer = store)
        val r = actors.addCity(
            UserWeatherCityAddCommand(
                linkedMapOf(
                    "name" to "北京市 朝阳区",
                    "lat" to 39.92,
                    "lng" to 116.43,
                    "locationId" to "101010300",
                ),
            ),
        )
        assertTrue(r.ok)
        assertEquals(1, castData(r)?.get("count"))
        assertEquals("北京市 朝阳区", castData(r)?.get("name"))
    }

    @Test
    fun `重名 WEATHER_CITY_DUPLICATE 上限 WEATHER_CITY_LIMIT_EXCEEDED`() {
        val store = InMemoryWeatherCityStore()
        val actors = WeatherCityActors(store = store, writer = store)
        actors.addCity(UserWeatherCityAddCommand(linkedMapOf("name" to "北京", "lat" to 1, "lng" to 2)))
        val dup = actors.addCity(UserWeatherCityAddCommand(linkedMapOf("name" to "北京", "lat" to 3, "lng" to 4)))
        assertEquals("WEATHER_CITY_DUPLICATE", dup.errorCode)

        for (i in 0 until WEATHER_CITY_LIMIT - 1) {
            actors.addCity(UserWeatherCityAddCommand(linkedMapOf("name" to "城市$i", "lat" to 1, "lng" to 2)))
        }
        val full = actors.addCity(UserWeatherCityAddCommand(linkedMapOf("name" to "溢出城", "lat" to 1, "lng" to 2)))
        assertEquals("WEATHER_CITY_LIMIT_EXCEEDED", full.errorCode)
    }

    @Test
    fun `删除不存在 id NOT_FOUND 删除成功回 deleted 加 count`() {
        val store = InMemoryWeatherCityStore()
        val actors = WeatherCityActors(store = store, writer = store)
        val nf = actors.deleteCity(UserWeatherCityDeleteCommand(linkedMapOf("id" to "wx_city_none")))
        assertEquals("NOT_FOUND", nf.errorCode)

        val add = actors.addCity(UserWeatherCityAddCommand(linkedMapOf("name" to "北京", "lat" to 1, "lng" to 2)))
        val id = castData(add)?.get("id") as String
        val del = actors.deleteCity(UserWeatherCityDeleteCommand(linkedMapOf("id" to id)))
        assertTrue(del.ok)
        assertEquals(true, castData(del)?.get("deleted"))
        assertEquals(0, castData(del)?.get("count"))
    }

    @Test
    fun `网关登记后可派发（用户侧注册表生效）`() {
        val store = InMemoryWeatherCityStore()
        val actors = WeatherCityActors(store = store, writer = store)
        val gateway = CommandGateway()
        actors.register(gateway)
        val r = gateway.dispatchUser(
            UserWeatherCityAddCommand(
                linkedMapOf(
                    "name" to "上海市 浦东新区",
                    "lat" to 31.22,
                    "lng" to 121.54,
                ),
            ),
        )
        assertTrue(r.ok)
    }
}

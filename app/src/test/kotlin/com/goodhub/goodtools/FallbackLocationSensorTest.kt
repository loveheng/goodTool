// FallbackLocationSensor 失败分级聚合（ui-rewrite #9）：权限/开关优先，双源明细合并。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.mcp.CompassReading
import com.goodhub.goodtools.core.mcp.LocationFailure
import com.goodhub.goodtools.core.mcp.LocationFailureReason
import com.goodhub.goodtools.core.mcp.LocationReading
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FallbackLocationSensorTest {

    /** 可编程假源：读数与失败记录均可注入。 */
    private class FakeSensor(
        private val reading: LocationReading?,
        failure: LocationFailure?,
    ) : LocationSensorProvider {
        val failure: LocationFailure? = failure
        override fun current(): LocationReading? = reading
        override fun lastFailure(): LocationFailure? = failure
        override fun compass(): CompassReading? = null
    }

    private fun reading() = LocationReading(39.9, 116.4, 30.0, "WGS84", 0L, null)

    @Test
    fun `双源均失败时权限原因最优先`() {
        val primary = FakeSensor(null, LocationFailure(LocationFailureReason.NO_FIX, "主源超时"))
        val fallback = FakeSensor(null, LocationFailure(LocationFailureReason.NO_PERMISSION, null))
        val sensor = FallbackLocationSensor(primary, fallback)
        assertNull(sensor.current(), "双源均无读数应返回 null")
        assertEquals(LocationFailureReason.NO_PERMISSION, sensor.lastFailure()?.reason, "权限原因应胜出（可自愈优先）")
    }

    @Test
    fun `开关关闭原因次优先`() {
        val primary = FakeSensor(null, LocationFailure(LocationFailureReason.SWITCH_OFF, null))
        val fallback = FakeSensor(null, LocationFailure(LocationFailureReason.NO_FIX, "回落超时"))
        val sensor = FallbackLocationSensor(primary, fallback)
        assertNull(sensor.current())
        assertEquals(LocationFailureReason.SWITCH_OFF, sensor.lastFailure()?.reason, "开关原因应胜过 NO_FIX")
    }

    @Test
    fun `无高优原因时取回落源原因并合并明细`() {
        val primary = FakeSensor(null, LocationFailure(LocationFailureReason.UNAVAILABLE, "无GMS"))
        val fallback = FakeSensor(null, LocationFailure(LocationFailureReason.NO_FIX, "回落超时"))
        val sensor = FallbackLocationSensor(primary, fallback)
        assertNull(sensor.current())
        assertEquals(LocationFailureReason.NO_FIX, sensor.lastFailure()?.reason, "应取回落源原因")
        assertEquals("主源:无GMS ｜ 回落:回落超时", sensor.lastFailure()?.detail, "明细应合并双源")
    }

    @Test
    fun `任一源成功即清空失败记录`() {
        val primary = FakeSensor(null, LocationFailure(LocationFailureReason.NO_PERMISSION, null))
        val fallback = FakeSensor(reading(), null)
        val sensor = FallbackLocationSensor(primary, fallback)
        assertEquals(reading(), sensor.current(), "回落源成功应返回读数")
        assertNull(sensor.lastFailure(), "成功后失败记录应清空")
    }
}

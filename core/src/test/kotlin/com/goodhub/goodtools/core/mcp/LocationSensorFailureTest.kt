// LocationSensorProvider.lastFailure 契约（ui-rewrite #9）：默认 null、Null 源恒 UNAVAILABLE。
package com.goodhub.goodtools.core.mcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LocationSensorFailureTest {

    /** 不记录失败的裸实现：验证默认方法口径。 */
    private class NeverRecording : LocationSensorProvider {
        override fun current(): LocationReading? = null
        override fun compass(): CompassReading? = null
    }

    @Test
    fun `默认实现未记录失败返回 null`() {
        assertNull(NeverRecording().lastFailure(), "默认 lastFailure 应为 null")
    }

    @Test
    fun `Null 源恒报 UNAVAILABLE`() {
        val f = NullLocationSensorProvider().lastFailure()
        assertEquals(LocationFailureReason.UNAVAILABLE, f?.reason, "无源实现应报 UNAVAILABLE")
    }
}

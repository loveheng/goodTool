// P2-② 时区投影测试（移植自 test/tz_math_test.dart「TzMath 纯函数」组）。
// 工具面组（calendar_tz_convert 经 buildSystemPimTool）随模块 #8 移植。
package com.goodhub.goodtools.core.calendar

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TzMathTest {

    @Test
    fun `resolveLocation 合法 IANA 名通过，非法名抛 TzMathException（不静默回退）`() {
        assertEquals("Asia/Shanghai", TzMath.resolveLocation("Asia/Shanghai").id)
        assertThrows(TzMathException::class.java) {
            TzMath.resolveLocation("Not/AZone")
        }
    }

    @Test
    fun `显式 offset 入参按声明时刻投影（B3：出参带显式 offset）`() {
        val from = TzMath.resolveLocation("Asia/Shanghai")
        val to = TzMath.resolveLocation("UTC")
        val instant = TzMath.parseInput("2026-10-20T12:00:00+08:00", from)
        val out = TzMath.project(instant, to)
        assertEquals("2026-10-20T04:00:00+00:00", out.target)
        assertEquals("+00:00", out.offset)
        assertEquals(0, out.offsetMinutes)
        assertFalse(out.dstActive)
        assertEquals("UTC", out.timezone)
    }

    @Test
    fun `无时区信息的墙钟按 fromTz 解释（B2：浮动时间不落本机时区）`() {
        val from = TzMath.resolveLocation("Asia/Shanghai")
        val to = TzMath.resolveLocation("America/New_York")
        val instant = TzMath.parseInput("2026-07-15T12:00:00", from)
        val out = TzMath.project(instant, to)
        // 上海 12:00 = UTC 04:00 = 纽约 00:00（7 月处 EDT，UTC−4）
        assertEquals("2026-07-15T00:00:00-04:00", out.target)
        assertTrue(out.dstActive)
        assertEquals("EDT", out.abbreviation)
    }

    @Test
    fun `DST 边界两侧（B4）：夏令时内 EDT−4，冬令时 EST−5`() {
        val to = TzMath.resolveLocation("America/New_York")
        val summer = TzMath.project(Instant.parse("2026-07-15T12:00:00Z"), to)
        val winter = TzMath.project(Instant.parse("2026-01-15T12:00:00Z"), to)
        assertEquals("-04:00", summer.offset)
        assertTrue(summer.dstActive)
        assertEquals("-05:00", winter.offset)
        assertFalse(winter.dstActive)
    }

    @Test
    fun `纯日期入参按 fromTz 当日 0 点解释`() {
        val from = TzMath.resolveLocation("UTC")
        val instant = TzMath.parseInput("2026-10-20", from)
        val out = TzMath.project(instant, from)
        assertEquals("2026-10-20T00:00:00+00:00", out.target)
    }

    @Test
    fun `非法 datetime 抛 TzMathException（不静默兜底）`() {
        val from = TzMath.resolveLocation("UTC")
        assertThrows(TzMathException::class.java) { TzMath.parseInput("not-a-time", from) }
        assertThrows(TzMathException::class.java) { TzMath.parseInput(null, from) }
    }
}

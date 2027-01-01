// ParamReader 契约钉子：解析边界行为 + 2027-01-01 trim 统一口径（原 tools 层不 trim → 统一 trim）。
package com.goodhub.goodtools.core.action

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ParamReaderTest {

    // ---- parseDouble ----

    @Test
    fun `parseDouble Number 各型直取`() {
        assertEquals(1.5, parseDouble(1.5))
        assertEquals(2.0, parseDouble(2))
        assertEquals(3.0, parseDouble(3L))
    }

    @Test
    fun `parseDouble 字符串 trim 后解析`() {
        assertEquals(1.5, parseDouble("1.5"))
        // trim 统一口径钉子：带空白数字串合法（宽松超集，合并前 tools 层拒绝）。
        assertEquals(1.5, parseDouble(" 1.5 "))
        assertNull(parseDouble("abc"))
        assertNull(parseDouble(""))
        assertNull(parseDouble("  "))
        assertNull(parseDouble(null))
        assertNull(parseDouble(listOf(1)))
    }

    // ---- parseInt ----

    @Test
    fun `parseInt 各型与越界拒`() {
        assertEquals(5, parseInt(5))
        assertEquals(5, parseInt("5"))
        assertEquals(5, parseInt(5L))
        assertEquals(5, parseInt(5.0))
        // Double 截断语义（保留原口径，非四舍五入）。
        assertEquals(2, parseInt(2.7))
        // Long 超 Int 界拒：不静默截断。
        assertNull(parseInt(Long.MAX_VALUE))
        assertNull(parseInt(Long.MIN_VALUE))
        // trim 统一口径钉子：带空白数字串合法（宽松超集，合并前 tools 层拒绝）。
        assertEquals(7, parseInt(" 7 "))
        assertNull(parseInt("abc"))
        assertNull(parseInt(null))
    }

    // ---- parseBool ----

    @Test
    fun `parseBool 宽容大小写与 trim`() {
        assertEquals(true, parseBool(true))
        assertEquals(true, parseBool("TRUE"))
        assertEquals(true, parseBool(" true "))
        assertEquals(false, parseBool("False"))
        assertEquals(false, parseBool("false"))
        assertNull(parseBool("yes"))
        assertNull(parseBool(1))
        assertNull(parseBool(null))
    }

    // ---- optStr ----

    @Test
    fun `optStr trim 非空提取`() {
        assertEquals("成都", optStr(mapOf("city" to " 成都 "), "city"))
        assertNull(optStr(mapOf("city" to "  "), "city"))
        // 类型错 = null（调用方转 INVALID_ARGUMENT，禁默认值兜底）。
        assertNull(optStr(mapOf("city" to 42), "city"))
        assertNull(optStr(emptyMap(), "city"))
    }
}

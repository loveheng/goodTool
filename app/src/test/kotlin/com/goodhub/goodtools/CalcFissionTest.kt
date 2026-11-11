// 粘贴裂变纯逻辑单测：拆行判定 / 确认阈值 / 列表应用（对齐 block_canvas.dart spec §3）。
package com.goodhub.goodtools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalcFissionTest {

    // ---- split：多行判定 ----

    @Test
    fun `单行文本不走裂变`() {
        assertNull(CalcFission.split("1+2"))
        assertNull(CalcFission.split(""))
    }

    @Test
    fun `含换行按行拆分`() {
        assertEquals(listOf("1+2", "3*4", "5"), CalcFission.split("1+2\n3*4\n5"))
    }

    @Test
    fun `空行保留为空串行`() {
        assertEquals(listOf("a", "", "b"), CalcFission.split("a\n\nb"))
    }

    // ---- needsConfirm：>30 行确认阈值 ----

    @Test
    fun `三十行以内免确认`() {
        assertFalse(CalcFission.needsConfirm(1))
        assertFalse(CalcFission.needsConfirm(30))
    }

    @Test
    fun `三十一行起需确认`() {
        assertTrue(CalcFission.needsConfirm(31))
        assertTrue(CalcFission.needsConfirm(100))
    }

    // ---- apply：裂变事务 ----

    @Test
    fun `目标块取首行其余依次插入其后`() {
        val applied = CalcFission.apply(listOf("old1", "old2"), 0, listOf("a", "b", "c"))
        assertEquals(listOf("a", "b", "c", "old2"), applied.lines)
        assertEquals(2, applied.focusIndex) // 最后一个新块行
    }

    @Test
    fun `中段裂变不扰动后续块`() {
        val applied = CalcFission.apply(listOf("x", "old", "y"), 1, listOf("p", "q"))
        assertEquals(listOf("x", "p", "q", "y"), applied.lines)
        assertEquals(2, applied.focusIndex)
    }

    @Test
    fun `ghost 越界即追加`() {
        val applied = CalcFission.apply(listOf("a"), 5, listOf("m", "n"))
        assertEquals(listOf("a", "m", "n"), applied.lines)
        assertEquals(2, applied.focusIndex)
    }

    @Test
    fun `单行裂变等价于替换该块`() {
        val applied = CalcFission.apply(listOf("old"), 0, listOf("new"))
        assertEquals(listOf("new"), applied.lines)
        assertEquals(0, applied.focusIndex)
    }

    @Test
    fun `空表 ghost 追加`() {
        val applied = CalcFission.apply(emptyList(), 0, listOf("a", "b"))
        assertEquals(listOf("a", "b"), applied.lines)
        assertEquals(1, applied.focusIndex)
    }
}

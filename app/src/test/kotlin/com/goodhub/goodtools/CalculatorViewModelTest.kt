// CalculatorViewModel 纯逻辑单测（S2-2 地基）：状态转移 + 裂变事务 + 草稿恢复。
// 不依赖 Android（SavedStateHandle 传 null），验证 UDF 入口正确性。
package com.goodhub.goodtools

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.goodhub.goodtools.core.ports.CalculatorPort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalculatorViewModelTest {
    private fun vm() = CalculatorViewModel(CalculatorPort(), null, null)

    @Test
    fun seedAndEvaluate() {
        val v = vm()
        assertEquals(4, v.lines.value.size)
        val r = v.results.value.map { it?.numeric }
        assertEquals("1020", r[0]) // 1200 * 85%
        assertEquals("0.3", r[3]) // 0.1 + 0.2
        assertTrue(v.results.value[1]?.ok == true) // 10 km to mi 成功
        assertTrue(v.results.value[2]?.ok == true) // ans + 50 引上一成功块
    }

    @Test
    fun upstreamErrorTagsRootCauseLine() {
        val v = vm()
        // 种子第 2 行（10 km to mi）是成功行会恢复 ans 链——先把前两行都打失败，
        // 再断言引用 ans 的行拿到指向根因行的 UPSTREAM_ERROR。
        v.onValueChange(0, TextFieldValue("bad +"))
        v.onValueChange(1, TextFieldValue("oops"))
        val r = v.results.value
        assertTrue(r[0]?.ok == false)
        assertTrue(r[1]?.ok == false)
        assertEquals("UPSTREAM_ERROR (Line 2)", r[2]?.errorCode) // ans + 50，根因 = 第 2 行
        assertTrue(r[2]?.ok == false)
    }

    @Test
    fun upstreamErrorClearsAfterSuccessfulLine() {
        val v = vm()
        v.onValueChange(0, TextFieldValue("bad +")) // 首行失败
        v.onValueChange(1, TextFieldValue("7 * 7")) // 后续成功行恢复 ans 链
        assertEquals("49", v.results.value[1]?.numeric)
        assertEquals("99", v.results.value[2]?.numeric) // ans+50 用恢复后的 ans，不爆红
    }

    @Test
    fun editLineUpdatesLinesAndResults() {
        val v = vm()
        v.onValueChange(0, TextFieldValue("2 + 3"))
        assertEquals("2 + 3", v.lines.value[0])
        assertEquals("5", v.results.value[0]?.numeric)
        assertTrue(v.userEdited.value)
    }

    @Test
    fun removeBlockSetsUndoSnapshot() {
        val v = vm()
        v.removeBlock(0)
        assertEquals(3, v.lines.value.size)
        assertEquals(4, v.undoSnapshot.value?.size)
        v.undo()
        assertEquals(4, v.lines.value.size)
    }

    @Test
    fun onEnterSplitsBlockAtCursor() {
        val v = vm()
        // 块 0 设为 "12+34"、光标在中段（第 2 位）后回车 → 拆为 "12" / "+34"，焦点落新块行头。
        v.onValueChange(0, TextFieldValue("12+34", TextRange(2)))
        v.onEnter(0)
        assertEquals(listOf("12", "+34", "10 km to mi", "ans + 50", "0.1 + 0.2"), v.lines.value)
        assertEquals(1, v.focused.value)
        assertEquals(1, v.focusTarget.value)
        assertTrue(v.undoSnapshot.value?.size == 4) // 拆块留撤销快照
    }

    @Test
    fun onEnterAtTailJumpsAndCreatesOnLast() {
        val v = vm()
        v.onEnter(0) // 行尾回车 → 跳下一块（不新建）
        assertEquals(4, v.lines.value.size)
        assertEquals(1, v.focused.value)
        v.onEnter(3) // 末块行尾回车 → 新建空块
        assertEquals(5, v.lines.value.size)
        assertEquals("", v.lines.value[4])
        assertEquals(4, v.focused.value)
    }

    @Test
    fun onBackspaceAtStartMergesIntoPrev() {
        val v = vm()
        // 非空块光标在行头回退格 → 并入上一块，焦点回上一块接缝（原上一块长度处）。
        v.onValueChange(1, TextFieldValue("10 km to mi", TextRange(0)))
        v.onBackspaceAtStart(1)
        assertEquals(3, v.lines.value.size)
        assertEquals("1200 * 85%10 km to mi", v.lines.value[0])
        assertEquals(0, v.focused.value)
    }

    @Test
    fun onBackspaceAtStartIgnoredWhenNotApplicable() {
        val v = vm()
        v.onBackspaceAtStart(0) // 无上一块 → 不动
        assertEquals(4, v.lines.value.size)
        // 光标不在行头 → 不合块
        v.onValueChange(1, TextFieldValue("10 km to mi", TextRange(5)))
        v.onBackspaceAtStart(1)
        assertEquals(4, v.lines.value.size)
    }

    @Test
    fun fissionBelowConfirmThresholdIsImmediate() {
        val v = vm()
        v.requestFission(0, listOf("1", "2", "3"))
        // 目标块被首行替换，其余 2 行插入其后：4 + (3-1) = 6
        assertEquals(6, v.lines.value.size)
        assertNull(v.pendingFission.value)
    }

    @Test
    fun fissionAboveConfirmThresholdNeedsConfirm() {
        val v = vm()
        val big = List(40) { "1" }
        v.requestFission(0, big)
        assertEquals(4, v.lines.value.size) // 未确认前不变
        assertEquals(0 to big, v.pendingFission.value)
        v.confirmFission()
        assertEquals(43, v.lines.value.size) // 4 + (40-1)
    }

    @Test
    fun insertValueBelowAddsLine() {
        val v = vm()
        v.insertValueBelow(0, "99")
        assertEquals(5, v.lines.value.size)
        assertEquals("99", v.lines.value[1])
        assertEquals(1, v.focusTarget.value)
    }

    @Test
    fun restoreFromDraftOverridesSeed() {
        val v = vm()
        v.restoreFromDraft("a\nb\nc")
        assertEquals(listOf("a", "b", "c"), v.lines.value)
    }

    @Test
    fun editBlocksFurtherRestore() {
        val v = vm()
        v.onValueChange(0, TextFieldValue("7"))
        v.restoreFromDraft("x") // userEdited 后不应覆盖
        assertEquals("7", v.lines.value[0])
        assertFalse(v.lines.value.contains("x"))
    }
}

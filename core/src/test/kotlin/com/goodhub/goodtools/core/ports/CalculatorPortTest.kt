// 移植自 test/calculator_port_test.dart：行内调度器（空行 / 百分号 / 全角 /
// ans / 单位换算分流）与表达式精确性，全部纯 JVM 无设备可跑。
package com.goodhub.goodtools.core.ports

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalculatorPortTest {
    private val port = CalculatorPort()

    @Test
    fun `空行返回 null`() {
        assertNull(port.evalLine(""))
        assertNull(port.evalLine("   "))
    }

    @Test
    fun `注释分节行返回 null 不触发求值`() {
        assertNull(port.evalLine("# 第一季度汇总"))
        assertNull(port.evalLine("// 备注说明"))
        assertNull(port.evalLine("   # 缩进注释"))
        // 注释优先于 ans 判定：含 ans 字样的注释行不触发 ANS_UNAVAILABLE。
        assertNull(port.evalLine("# ans 引用说明", ans = null))
    }

    @Test
    fun `usesAnsRef 与 isCommentLine 判定口径`() {
        assertTrue(CalculatorPort.usesAnsRef("ans + 50"))
        assertTrue(CalculatorPort.usesAnsRef("ANS * 2"))
        assertFalse(CalculatorPort.usesAnsRef("1200 * 85%"))
        assertTrue(CalculatorPort.isCommentLine("# 标题"))
        assertTrue(CalculatorPort.isCommentLine("// 备注"))
        assertTrue(CalculatorPort.isCommentLine("  # 缩进"))
        assertFalse(CalculatorPort.isCommentLine("1 + 2"))
    }

    @Test
    fun `百分号后缀归一 1200 乘 85 百分比等于 1020`() {
        val view = port.evalLine("1200 * 85%")
        assertTrue(view!!.ok)
        assertEquals("1020", view.numeric)
    }

    @Test
    fun `中文全角符号归一 括号 1 加 2 乘 3 等于 9`() {
        val view = port.evalLine("（1+2）×3")
        assertTrue(view!!.ok)
        assertEquals("9", view.numeric)
    }

    @Test
    fun `单位换算 10 km to mi 成功且回显规范单位`() {
        val view = port.evalLine("10 km to mi")
        assertTrue(view!!.ok)
        assertTrue(view.text!!.contains("mi"))
        assertNotNull(view.formula)
    }

    @Test
    fun `中文单位与英文别名等值`() {
        val zh = port.evalLine("10 公里 to mi")
        val en = port.evalLine("10 km to mi")
        assertTrue(zh!!.ok)
        assertEquals(en!!.numeric, zh.numeric)
    }

    @Test
    fun `中文连接字换算等值`() {
        val zh = port.evalLine("10 公里 换算 英里")
        val en = port.evalLine("10 km to mi")
        assertTrue(zh!!.ok)
        assertEquals(en!!.numeric, zh.numeric)
        assertTrue(zh.text!!.contains("mi"))
    }

    @Test
    fun `换算数值部分支持表达式`() {
        val expr = port.evalLine("2*10 km to mi")
        val expected = port.evalLine("20 km to mi")
        assertTrue(expr!!.ok)
        assertEquals(expected!!.numeric, expr.numeric)
    }

    @Test
    fun `ans 引用上一行结果`() {
        val view = port.evalLine("ans + 50", ans = "1020")
        assertTrue(view!!.ok)
        assertEquals("1070", view.numeric)
    }

    @Test
    fun `ans 大小写不敏感`() {
        val view = port.evalLine("ANS + 1", ans = "9")
        assertTrue(view!!.ok)
        assertEquals("10", view.numeric)
    }

    @Test
    fun `ans 缺失带机器码不静默`() {
        val view = port.evalLine("ans + 50")
        assertFalse(view!!.ok)
        assertEquals("ANS_UNAVAILABLE", view.errorCode)
    }

    @Test
    fun `非法表达式透传内核错误码`() {
        val view = port.evalLine("1 +")
        assertFalse(view!!.ok)
        assertNotNull(view.errorCode)
    }

    @Test
    fun `除零透传 DIVISION_BY_ZERO`() {
        val view = port.evalLine("1 / 0")
        assertFalse(view!!.ok)
        assertEquals("DIVISION_BY_ZERO", view.errorCode)
    }

    @Test
    fun `直接求值 0 点 1 加 0 点 2 精确等于 0 点 3`() {
        val view = port.eval("0.1 + 0.2")
        assertTrue(view.ok)
        assertEquals("0.3", view.numeric)
    }

    @Test
    fun `跨量纲换算回机器码`() {
        val view = port.convert(1.0, "km", "kg")
        assertFalse(view.ok)
        assertNotNull(view.errorCode)
    }
}

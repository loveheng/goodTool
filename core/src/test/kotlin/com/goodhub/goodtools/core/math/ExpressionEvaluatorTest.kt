package com.goodhub.goodtools.core.math

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 移植自 `test/expression_evaluator_test.dart`（Decimal 精确性 + 运算符语义 + 超越函数 + 内联 to 换算 + 错误码 + EVAL_STEP_LIMIT）。 */
class ExpressionEvaluatorTest {

    private fun evalStr(src: String): String {
        val r = ExpressionEvaluator.evalExpression(src)
        assertTrue(r.ok, "应求值成功：$src → ${r.error}")
        return formatDecimal(r.value!!)
    }

    private fun evalResult(src: String, maxSteps: Int = 100000): EvalResult =
        ExpressionEvaluator.evalExpression(src, maxSteps)

    // —— Decimal 精确性（核心诉求）——
    @Test
    fun zeroOnePlusZeroTwo() {
        assertEquals("0.3", evalStr("0.1 + 0.2"))
    }

    @Test
    fun twoThousandFiveHundredEighty() {
        assertEquals("2064", evalStr("2580 * 0.8"))
    }

    @Test
    fun chainedNoDrift() {
        assertEquals("0.6", evalStr("0.1 + 0.2 + 0.3"))
    }

    @Test
    fun oneThird() {
        assertEquals("0.333333333333", evalStr("1 / 3"))
    }

    // —— 运算符语义 ——
    @Test
    fun precedence() {
        assertEquals("14", evalStr("2 + 3 * 4"))
    }

    @Test
    fun paren() {
        assertEquals("20", evalStr("(2 + 3) * 4"))
    }

    @Test
    fun powRightAssoc() {
        assertEquals("512", evalStr("2 ^ 3 ^ 2"))
    }

    @Test
    fun unaryBelowPow() {
        assertEquals("-4", evalStr("-2 ^ 2"))
    }

    @Test
    fun negBasePow() {
        assertEquals("4", evalStr("(-2) ^ 2"))
    }

    @Test
    fun negBasePowOdd() {
        assertEquals("-8", evalStr("(-2) ^ 3"))
    }

    @Test
    fun negExp() {
        assertEquals("0.25", evalStr("2 ^ -2"))
    }

    @Test
    fun percent() {
        assertEquals("0.5", evalStr("50%"))
    }

    @Test
    fun mulPercent() {
        assertEquals("20", evalStr("200 * 10%"))
    }

    @Test
    fun twoPi() {
        val s = evalStr("2pi")
        assertTrue(s.startsWith("6.2831853071"), s)
    }

    @Test
    fun implicitSqrt() {
        assertEquals("15", evalStr("5sqrt(9)"))
    }

    // —— 超越函数 ——
    @Test
    fun sqrtNine() {
        assertEquals("3", evalStr("sqrt(9)"))
    }

    @Test
    fun sqrtTwo() {
        assertTrue(evalStr("sqrt(2)").startsWith("1.4142135623"))
    }

    @Test
    fun abs() {
        assertEquals("7", evalStr("abs(-7)"))
    }

    @Test
    fun min() {
        assertEquals("3", evalStr("min(3, 8)"))
    }

    @Test
    fun max() {
        assertEquals("8", evalStr("max(3, 8)"))
    }

    @Test
    fun mod() {
        assertEquals("1", evalStr("mod(10, 3)"))
    }

    @Test
    fun pow() {
        assertEquals("1024", evalStr("pow(2, 10)"))
    }

    @Test
    fun sinZero() {
        assertEquals("0", evalStr("sin(0)"))
    }

    @Test
    fun lnE() {
        assertEquals("1", evalStr("ln(2.718281828459045)"))
    }

    // —— 内联 to 换算 ——
    @Test
    fun convertKmh() {
        assertTrue(evalStr("320 km/h to m/s").startsWith("88.8888888888"))
    }

    @Test
    fun convertJin() {
        assertEquals("50", evalStr("100 斤 to kg"))
    }

    // —— 错误模型 ——
    @Test
    fun divByZero() {
        val r = evalResult("1 / 0")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("DIVISION_BY_ZERO", err.code)
    }

    @Test
    fun unknownFunction() {
        val r = evalResult("sqr(2)")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNKNOWN_FUNCTION", err.code)
        assertTrue(err.candidates!!.isNotEmpty())
    }

    @Test
    fun undefinedVariable() {
        val r = evalResult("x")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNDEFINED_VARIABLE", err.code)
    }

    @Test
    fun sqrtNegativeDomain() {
        val r = evalResult("sqrt(-1)")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("MATH_DOMAIN_ERROR", err.code)
    }

    @Test
    fun argCountMismatch() {
        val r = evalResult("sqrt(1, 2)")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("ARGUMENT_COUNT_MISMATCH", err.code)
    }

    @Test
    fun evalStepLimit() {
        val r = evalResult("1 + 1", maxSteps = 2)
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("EVAL_STEP_LIMIT", err.code)
    }

    @Test
    fun tooLongPassthrough() {
        val r = evalResult("1 + ".repeat(600))
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("EXPR_TOO_LONG", err.code)
    }
}

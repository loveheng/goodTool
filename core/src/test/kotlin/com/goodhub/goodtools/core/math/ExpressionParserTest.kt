package com.goodhub.goodtools.core.math

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 移植自 `test/expression_parser_test.dart`（优先级/结合性 + 隐式乘法 + 百分比语义 + 函数调用 + 内联 to + 错误模型 + 位移回填）。仅验证 AST 结构与错误/告警模型，数值求值由 ExpressionEvaluatorTest 覆盖。 */
class ExpressionParserTest {

    private fun parse(src: String): ParseResult = ExpressionParser.parse(ExpressionLexer.lex(src))

    // —— 优先级与结合性 ——
    @Test
    fun addMul() {
        val bin = parse("2+3*4").ast as BinaryNode
        assertEquals("+", bin.op)
        assertEquals(2.0, (bin.left as NumberNode).value)
        val r = bin.right as BinaryNode
        assertEquals("*", r.op)
        assertEquals(3.0, (r.left as NumberNode).value)
        assertEquals(4.0, (r.right as NumberNode).value)
    }

    @Test
    fun parenMul() {
        val bin = parse("(2+3)*4").ast as BinaryNode
        assertEquals("*", bin.op)
        assertEquals("+", (bin.left as BinaryNode).op)
        assertEquals(4.0, (bin.right as NumberNode).value)
    }

    @Test
    fun powRightAssoc() {
        val bin = parse("2^3^2").ast as BinaryNode
        assertEquals("^", bin.op)
        assertEquals(2.0, (bin.left as NumberNode).value)
        val r = bin.right as BinaryNode
        assertEquals("^", r.op)
        assertEquals(3.0, (r.left as NumberNode).value)
        assertEquals(2.0, (r.right as NumberNode).value)
    }

    @Test
    fun unaryBelowPow() {
        val un = parse("-2^2").ast as UnaryNode
        assertEquals("-", un.op)
        val bin = un.operand as BinaryNode
        assertEquals("^", bin.op)
        assertEquals(2.0, (bin.left as NumberNode).value)
        assertEquals(2.0, (bin.right as NumberNode).value)
    }

    @Test
    fun mulUnary() {
        val bin = parse("2*-3").ast as BinaryNode
        assertEquals("*", bin.op)
        assertEquals(2.0, (bin.left as NumberNode).value)
        val un = bin.right as UnaryNode
        assertEquals("-", un.op)
        assertEquals(3.0, (un.operand as NumberNode).value)
    }

    @Test
    fun negateParen() {
        val un = parse("-(3+2)").ast as UnaryNode
        assertEquals("+", (un.operand as BinaryNode).op)
    }

    // —— 隐式乘法 ——
    @Test
    fun implicitMulTwoPi() {
        val bin = parse("2pi").ast as BinaryNode
        assertEquals("*", bin.op)
        assertEquals(2.0, (bin.left as NumberNode).value)
        assertEquals("pi", (bin.right as IdentNode).name)
    }

    @Test
    fun implicitMulSqrt() {
        val bin = parse("5sqrt(9)").ast as BinaryNode
        assertEquals("*", bin.op)
        assertEquals(5.0, (bin.left as NumberNode).value)
        val call = bin.right as CallNode
        assertEquals("sqrt", call.name)
        assertEquals(9.0, (call.args[0] as NumberNode).value)
    }

    @Test
    fun implicitMulParens() {
        val outer = parse("2(3)(4)").ast as BinaryNode
        assertEquals("*", outer.op)
        val inner = outer.left as BinaryNode
        assertEquals("*", inner.op)
        assertEquals(2.0, (inner.left as NumberNode).value)
        assertEquals(3.0, (inner.right as NumberNode).value)
        assertEquals(4.0, (outer.right as NumberNode).value)
    }

    @Test
    fun implicitMulParenExpr() {
        val bin = parse("2(3+4)").ast as BinaryNode
        assertEquals("*", bin.op)
        assertEquals("+", (bin.right as BinaryNode).op)
    }

    @Test
    fun twoNumbersNoImplicit() {
        val r = parse("2 3")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
    }

    // —— 百分比语义 ——
    @Test
    fun percentNode() {
        val pct = parse("50%").ast as PostfixPercentNode
        assertEquals(50.0, (pct.operand as NumberNode).value)
    }

    @Test
    fun mulPercent() {
        val bin = parse("200*10%").ast as BinaryNode
        assertEquals("*", bin.op)
        assertEquals(200.0, (bin.left as NumberNode).value)
        assertTrue((bin.right as PostfixPercentNode).operand is NumberNode)
    }

    @Test
    fun percentAmbiguityWarning() {
        val r = parse("100 + 10%")
        assertTrue(r.ok)
        assertTrue(r.warnings.isNotEmpty())
        assertEquals("PERCENT_AMBIGUITY", r.warnings.first().code)
    }

    // —— 函数调用 ——
    @Test
    fun callSum() {
        val call = parse("sum(1,2,3)").ast as CallNode
        assertEquals("sum", call.name)
        assertEquals(3, call.args.size)
    }

    @Test
    fun callMod() {
        val call = parse("mod(10,3)").ast as CallNode
        assertEquals("mod", call.name)
        assertEquals(2, call.args.size)
    }

    // —— 内联 to 换算 ——
    @Test
    fun convertNode() {
        val c = parse("320 km/h to m/s").ast as ConvertNode
        assertEquals(320.0, (c.value as NumberNode).value)
        assertEquals("km/h", c.fromUnit)
        assertEquals("m/s", c.toUnit)
    }

    @Test
    fun convertInExpr() {
        val bin = parse("320 km/h to m/s * 2").ast as BinaryNode
        assertEquals("*", bin.op)
        assertEquals("m/s", (bin.left as ConvertNode).toUnit)
        assertEquals(2.0, (bin.right as NumberNode).value)
    }

    // —— 错误模型 ——
    @Test
    fun unmatchedParen() {
        val r = parse("((2+3)")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNMATCHED_PARENTHESIS", err.code)
    }

    @Test
    fun operatorSequence() {
        val r = parse("2 + * 2")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
        assertTrue(err.message.contains("*"))
    }

    @Test
    fun incomplete() {
        val r = parse("2 +")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
    }

    @Test
    fun orphanUnit() {
        val r = parse("km/h to m/s")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
    }

    @Test
    fun orphanTo() {
        val r = parse("to m/s")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
    }

    @Test
    fun nestingTooDeep() {
        val deep = "(".repeat(51) + "1" + ")".repeat(51)
        val r = parse(deep)
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("NESTING_TOO_DEEP", err.code)
    }

    // —— 位移回填 ——
    @Test
    fun fullWidthErrorOffset() {
        val r = parse("１＋＊２")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
        assertEquals(2, err.offset)
    }
}

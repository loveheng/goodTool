package com.goodhub.goodtools.core.math

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 移植自 `test/expression_lexer_test.dart`（Sanitizer 全角/千分位/币种/位移回填 + Lexer 数字/隐式乘法/to 确认/错误阈值）。 */
class ExpressionLexerTest {

    private fun types(ts: List<Token>): List<TokenType> = ts.map { it.type }

    // —— Sanitizer · 全角→半角 ——
    @Test
    fun fullWidthToHalf() {
        val r = ExpressionLexer.lex("（２＋３）×４")
        assertTrue(r.ok)
        assertEquals("(2+3)*4", r.sanitized.text)
        assertTrue(r.sanitized.notes.contains("全角→半角"))
        assertEquals(
            listOf(TokenType.lparen, TokenType.number, TokenType.plus, TokenType.number,
                TokenType.rparen, TokenType.star, TokenType.number),
            types(r.tokens),
        )
    }

    // —— Sanitizer · 千分位（保守，不误伤参数分隔）——
    @Test
    fun thousandsStripped() {
        val r = ExpressionLexer.lex("1,000,000 + 1")
        assertEquals("1000000 + 1", r.sanitized.text)
        assertTrue(r.sanitized.notes.contains("千分位逗号规整"))
    }

    @Test
    fun sumCommasNotStripped() {
        val r = ExpressionLexer.lex("sum(1,2,3)")
        assertEquals("sum(1,2,3)", r.sanitized.text)
        assertFalse(r.sanitized.notes.contains("千分位逗号规整"))
        assertEquals(2, r.tokens.count { it.type == TokenType.comma })
    }

    @Test
    fun decimalGroupNotStripped() {
        val r = ExpressionLexer.lex("1,5 + 2")
        assertEquals("1,5 + 2", r.sanitized.text)
    }

    // —— Sanitizer · 币种符剔除 ——
    @Test
    fun currencyStripped() {
        val r = ExpressionLexer.lex("¥2580 * 0.8")
        assertEquals("2580 * 0.8", r.sanitized.text)
        assertTrue(r.sanitized.notes.contains("剔除货币符"))
    }

    @Test
    fun dollarStripped() {
        assertEquals("100", ExpressionLexer.lex("$100").sanitized.text)
    }

    // —— Sanitizer · 位移回填到原始输入 ——
    @Test
    fun offsetAfterCurrency() {
        val r = ExpressionLexer.lex("¥2580 * * 2")
        assertTrue(r.ok)
        val stars = r.tokens.filter { it.type == TokenType.star }
        assertEquals(2, stars.size)
        assertEquals(8, r.sanitized.originalOffset(stars[1].start))
        assertEquals(6, r.sanitized.originalOffset(stars[0].start))
    }

    @Test
    fun illegalSymbolOffset() {
        val r = ExpressionLexer.lex("￥1 & 2")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
        assertEquals(3, err.offset)
        assertTrue(err.message.contains("非法符号"))
        assertNotNull(err.candidates)
    }

    @Test
    fun fullWidthIllegalOffset() {
        val r = ExpressionLexer.lex("１＋＆２")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals(2, err.offset)
    }

    // —— Lexer · 数字 ——
    @Test
    fun numberForms() {
        for (lit in listOf("2", "2.5", ".5", "1e3", "2E5", "1.5e-3", "0.0000001")) {
            val r = ExpressionLexer.lex(lit)
            assertTrue(r.ok, lit)
            assertEquals(listOf(TokenType.number), types(r.tokens), lit)
            assertEquals(lit.toDouble(), r.tokens.first().value!!, lit)
        }
    }

    @Test
    fun eNotScientific() {
        val r = ExpressionLexer.lex("5e")
        assertEquals(listOf(TokenType.number, TokenType.ident), types(r.tokens))
        assertEquals("e", r.tokens[1].text)
    }

    // —— Lexer · 隐式乘法边界（不得误判为单位）——
    @Test
    fun twoPi() {
        val r = ExpressionLexer.lex("2pi")
        assertEquals(listOf(TokenType.number, TokenType.ident), types(r.tokens))
        assertEquals("pi", r.tokens[1].text)
    }

    @Test
    fun fiveSqrt() {
        val r = ExpressionLexer.lex("5sqrt(9)")
        assertEquals(
            listOf(TokenType.number, TokenType.ident, TokenType.lparen, TokenType.number,
                TokenType.rparen),
            types(r.tokens),
        )
    }

    @Test
    fun parenRun() {
        val r = ExpressionLexer.lex("2(3)(4)")
        assertEquals(
            listOf(TokenType.number, TokenType.lparen, TokenType.number, TokenType.rparen,
                TokenType.lparen, TokenType.number, TokenType.rparen),
            types(r.tokens),
        )
    }

    @Test
    fun piSlashNotUnit() {
        val r = ExpressionLexer.lex("2 pi/2")
        assertEquals(
            listOf(TokenType.number, TokenType.ident, TokenType.slash, TokenType.number),
            types(r.tokens),
        )
    }

    // —— Lexer · 内联 to 换算 ——
    @Test
    fun chineseConvertKeyword() {
        val r = ExpressionLexer.lex("10 公里 换算 英里")
        assertTrue(r.ok)
        assertEquals(
            listOf(TokenType.number, TokenType.unit, TokenType.to, TokenType.unit),
            types(r.tokens),
        )
        assertEquals("公里", r.tokens[1].text)
        assertEquals("英里", r.tokens[3].text)
    }

    @Test
    fun convertKeywordEquivalent() {
        val r = ExpressionLexer.lex("320 km/h 换算 m/s")
        assertTrue(r.ok)
        assertEquals(
            listOf(TokenType.number, TokenType.unit, TokenType.to, TokenType.unit),
            types(r.tokens),
        )
    }

    @Test
    fun toConvert() {
        val r = ExpressionLexer.lex("320 km/h to m/s")
        assertEquals(
            listOf(TokenType.number, TokenType.unit, TokenType.to, TokenType.unit),
            types(r.tokens),
        )
        assertEquals("km/h", r.tokens[1].text)
        assertEquals("m/s", r.tokens[3].text)
    }

    @Test
    fun toNoSlashUnit() {
        val r = ExpressionLexer.lex("320 km to m")
        assertEquals(
            listOf(TokenType.number, TokenType.unit, TokenType.to, TokenType.unit),
            types(r.tokens),
        )
        assertEquals("km", r.tokens[1].text)
    }

    @Test
    fun chineseUnit() {
        val r = ExpressionLexer.lex("100 斤 to kg")
        assertEquals(
            listOf(TokenType.number, TokenType.unit, TokenType.to, TokenType.unit),
            types(r.tokens),
        )
        assertEquals("斤", r.tokens[1].text)
    }

    @Test
    fun tomatoNotTo() {
        val r = ExpressionLexer.lex("tomato")
        assertEquals(listOf(TokenType.ident), types(r.tokens))
        assertEquals("tomato", r.tokens.first().text)
    }

    @Test
    fun tomatoAfterUnit() {
        val r = ExpressionLexer.lex("320 km/h tomato")
        assertEquals(0, r.tokens.count { it.type == TokenType.unit })
        assertEquals(0, r.tokens.count { it.type == TokenType.to })
    }

    // —— Lexer · 错误与阈值 ——
    @Test
    fun emptyExpression() {
        val r = ExpressionLexer.lex("   ")
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("UNEXPECTED_TOKEN", err.code)
        assertEquals("表达式为空", err.message)
    }

    @Test
    fun tooLong() {
        val r = ExpressionLexer.lex("1+".repeat(ExpressionLexer.maxExpressionLength / 2 + 1))
        assertFalse(r.ok)
        val err = r.error!!
        assertEquals("EXPR_TOO_LONG", err.code)
        assertNotNull(err.suggestion)
    }

    @Test
    fun operatorSequenceLexes() {
        val r = ExpressionLexer.lex("1 + * 2")
        assertTrue(r.ok)
        assertEquals(
            listOf(TokenType.number, TokenType.plus, TokenType.star, TokenType.number),
            types(r.tokens),
        )
    }
}

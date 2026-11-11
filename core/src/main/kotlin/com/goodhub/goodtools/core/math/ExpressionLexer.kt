package com.goodhub.goodtools.core.math

/** 词法单元类型。 */
enum class TokenType {
    number,   // 数字字面量（Token.value 为解析值）
    ident,    // 标识符：常量（pi/e）/ 函数名 / 变量名
    unit,     // 单位串（仅当其后紧跟 to 关键字时确认）
    to,       // 内联换算关键字（<值> <单位> to <单位>）
    plus, minus, star, slash, percent, caret, lparen, rparen, comma,
}

/** 词法单元。[start]/[end] 为**清洗后字符串**中的偏移；回原始串用
 *  [SanitizeResult.originalOffset]。
 */
data class Token(
    val type: TokenType,
    val start: Int,
    val end: Int,
    val value: Double? = null, // number 的数值
    val text: String? = null,  // ident / unit / to 的原文
)

/** 词法分析结果。失败时 [tokens] 为空、[error] 非空——**永不返回 null**。 */
class LexResult(
    val tokens: List<Token>,
    val error: MathError?,
    val sanitized: SanitizeResult,
) {
    val ok: Boolean get() = error == null

    companion object {
        fun ok(tokens: List<Token>, sanitized: SanitizeResult) = LexResult(tokens, null, sanitized)
        fun fail(error: MathError, sanitized: SanitizeResult) = LexResult(emptyList(), error, sanitized)
    }
}

/** 表达式词法分析器（纯 Kotlin，无头可跑）。
 *
 *  设计要点：
 *  - **位移在清洗后空间**：所有 offset 先按清洗后串计算，再由 [SanitizeResult.originalOffset]
 *    回填到原始输入（UI 标红 / Agent 自愈）。
 *  - **单位确认规则**：数字后的标识符串**仅当其后紧跟 `to`** 时才判为 [TokenType.unit]。
 *    否则按普通标识符处理——`2pi`→`2*pi`（隐式乘法）、`2 pi/2`→`2*(pi/2)` 都不会被误判
 *    成单位；裸单位参与四则的 `UNEXPECTED_UNIT_IN_EXPR` 由求值层在查不到变量时升级上报
 *    （那里才持有单位注册表），词法层保持零注册表依赖。
 */
object ExpressionLexer {

    /** 表达式最大字符长度（calculator.md「DoS 防御」硬阈值）。 */
    const val maxExpressionLength = 1000

    /** 合法算子候选（`UNEXPECTED_TOKEN` 自愈用）。 */
    private val operators = listOf("+", "-", "*", "/", "%", "^", "(", ")", ",")

    fun lex(raw: String): LexResult {
        val s = ExpressionSanitizer.sanitize(raw)
        val text = s.text

        if (text.length > maxExpressionLength) {
            return LexResult.fail(
                MathError(
                    code = "EXPR_TOO_LONG",
                    offset = s.originalOffset(maxExpressionLength),
                    message = "表达式长度 ${text.length} 超过上限 $maxExpressionLength",
                    suggestion = "拆分为多次调用，或经 calc_eval 的 context 注入中间变量",
                ),
                s,
            )
        }

        val tokens = ArrayList<Token>()
        var i = 0

        while (i < text.length) {
            val ch = text[i]

            if (isSpace(ch)) {
                i++
                continue
            }

            // —— 数字（含 `.5` 前缀形式与科学计数法）——
            if (isDigit(ch) || (ch == '.' && i + 1 < text.length && isDigit(text[i + 1]))) {
                val start = i
                while (i < text.length && isDigit(text[i])) i++
                if (i < text.length && text[i] == '.') {
                    i++
                    while (i < text.length && isDigit(text[i])) i++
                }
                // 科学计数法：仅当 e/E 后紧跟（可选符号 +）数字时才吞入，
                // 否则 `5e` 保持 `5` + ident `e`（隐式乘法）。
                if (i < text.length && (text[i] == 'e' || text[i] == 'E')) {
                    var j = i + 1
                    if (j < text.length && (text[j] == '+' || text[j] == '-')) j++
                    if (j < text.length && isDigit(text[j])) {
                        i = j
                        while (i < text.length && isDigit(text[i])) i++
                    }
                }
                val lit = text.substring(start, i)
                val v = lit.toDoubleOrNull()
                if (v == null) {
                    return LexResult.fail(
                        MathError("UNEXPECTED_TOKEN", s.originalOffset(start), "无法解析数字 \"$lit\""),
                        s,
                    )
                }
                tokens.add(Token(TokenType.number, start, i, value = v, text = lit))
                continue
            }

            // —— 单位 run：两种确认来源 ────────────────────────────
            //   ① 前置 `to` 关键字（换算**目标**单位，已确认）；
            //   ② 数字后紧跟 `to`（换算**源**单位，需前瞻确认）。
            // 其余位置的标识符串一律按普通 ident 处理。
            val prev = tokens.lastOrNull()
            if ((prev?.type == TokenType.number || prev?.type == TokenType.to) && isIdentStart(ch)) {
                val start = i
                var j = i
                while (j < text.length && isUnitChar(text[j])) j++
                var confirmed = prev.type == TokenType.to
                if (!confirmed) {
                    var k = j
                    while (k < text.length && isSpace(text[k])) k++
                    confirmed = k + 2 <= text.length &&
                        isConvertKeyword(text.substring(k, k + 2)) &&
                        (k + 2 == text.length || !isIdentPart(text[k + 2]))
                }
                if (confirmed) {
                    tokens.add(Token(TokenType.unit, start, j, text = text.substring(start, j)))
                    i = j
                    continue
                }
                // 未确认 → 落到普通标识符分支（隐式乘法由 Parser 处理）
            }

            // —— 标识符 / `to` 关键字 ——
            if (isIdentStart(ch)) {
                val start = i
                while (i < text.length && isIdentPart(text[i])) i++
                val name = text.substring(start, i)
                tokens.add(
                    Token(if (isConvertKeyword(name)) TokenType.to else TokenType.ident, start, i, text = name),
                )
                continue
            }

            // —— 算子 / 括号 / 逗号 ——
            val single = singleChar(ch)
            if (single != null) {
                tokens.add(Token(single, i, i + 1))
                i++
                continue
            }

            val off = s.originalOffset(i)
            return LexResult.fail(
                MathError(
                    code = "UNEXPECTED_TOKEN",
                    offset = off,
                    message = "在位置 $off 发现非法符号 \"$ch\"",
                    suggestion = "检查是否出现多余算子或未支持符号，例如将 \"5 + * 2\" 修改为 \"5 * 2\"",
                    candidates = operators,
                ),
                s,
            )
        }

        if (tokens.isEmpty()) {
            return LexResult.fail(
                MathError(
                    "UNEXPECTED_TOKEN", 0, "表达式为空",
                    suggestion = "输入算式，如 \"2580 * 0.8\" 或 \"320 km/h to m/s\"",
                ),
                s,
            )
        }

        return LexResult.ok(tokens, s)
    }

    /** 内联换算连接字：`to` 与中文 `换算` 同义（均为 2 字符，前瞻边界检查共用长度）。 */
    private fun isConvertKeyword(word: String) = word == "to" || word == "换算"

    private fun isSpace(c: Char) =
        c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u3000'

    private fun isDigit(c: Char): Boolean {
        val u = c.code
        return u in 48..57
    }

    private fun isAsciiLetter(c: Char): Boolean {
        val u = c.code
        return u in 65..90 || u in 97..122
    }

    /** 标识符首字符：ASCII 字母 / 下划线 / 中文（单位别名含中文）。 */
    private fun isIdentStart(c: Char) = isAsciiLetter(c) || c == '_' || isCjk(c)

    /** 标识符后续字符：首字符集 + 数字。 */
    private fun isIdentPart(c: Char) = isIdentStart(c) || isDigit(c)

    /** 单位串字符：标识符字符集 + `/`（`km/h`、`l/100km`、`m/s`）。
     *  注意不含 `.`——`2 pi/2` 不得被并成一个单位串。 */
    private fun isUnitChar(c: Char) = isIdentPart(c) || c == '/'

    private fun isCjk(c: Char): Boolean {
        val u = c.code
        return u in 0x4e00..0x9fff
    }

    private fun singleChar(c: Char): TokenType? = when (c) {
        '+' -> TokenType.plus
        '-' -> TokenType.minus
        '*' -> TokenType.star
        '/' -> TokenType.slash
        '%' -> TokenType.percent
        '^' -> TokenType.caret
        '(' -> TokenType.lparen
        ')' -> TokenType.rparen
        ',' -> TokenType.comma
        else -> null
    }
}

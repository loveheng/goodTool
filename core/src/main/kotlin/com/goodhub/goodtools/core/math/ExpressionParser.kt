package com.goodhub.goodtools.core.math

// —— AST 节点（源无关；求值层据此遍历求值）——

/** 抽象语法树节点（sealed：求值层可穷尽分派）。 */
sealed class AstNode

/** 数字字面量。[raw] 为 cleaned 串中的原样文本，供 Decimal 精确解析
 *  （避免 double 预先污染，如 `0.1+0.2`）。 */
class NumberNode(val raw: String) : AstNode() {
    /** double 视图（调试/兼容）。 */
    val value: Double = raw.toDouble()
}

/** 标识符：常量（`pi`/`e`）、变量名或函数名（由求值层消解）。 */
class IdentNode(val name: String) : AstNode()

/** 一元前缀：`-(x)` / `+(x)`。一元负号优先级**低于** `^`（故 `-2^2 = -(2^2)`）。 */
class UnaryNode(val op: String, val operand: AstNode) : AstNode()

/** 后缀百分率：`x%` ≡ `x / 100`。 */
class PostfixPercentNode(val operand: AstNode) : AstNode()

/** 二元运算：`+ - * / ^`。 */
class BinaryNode(val op: String, val left: AstNode, val right: AstNode) : AstNode()

/** 函数调用：`name(args...)`。 */
class CallNode(val name: String, val args: List<AstNode>) : AstNode()

/** 内联单位换算：`<值> <单位> to <单位>`。求值层据此调用 [com.goodhub.goodtools.core.units.UnitConverter]。 */
class ConvertNode(val value: AstNode, val fromUnit: String, val toUnit: String) : AstNode()

// —— 解析期告警 ——

/** 解析期非致命告警（如 `A + B%` 歧义诊断）。 */
data class ParserWarning(
    val code: String,
    val message: String,
    val offset: Int, // 出错字符在**原始输入串**中的偏移（UI 标红 / Agent 自愈用）
)

// —— 解析结果 ——

/** 解析结果。失败时 [ast] 为 null、[error] 非空——**永不返回 null**。 */
class ParseResult(
    val ast: AstNode?,
    val error: MathError?,
    val sanitized: SanitizeResult,
    val warnings: List<ParserWarning>,
) {
    val ok: Boolean get() = error == null
}

// —— 解析器 ——

/** 表达式解析器（递归下降；calculator.md 显式裁定优先级/结合性）。
 *
 *  优先级（由高到低）：`^`(右结合) > 一元 `-`/`+` > `* /`(左结合) > `+ -`(左结合)。
 *  隐式乘法在 `term` 层按「值结束 token ⊣ 值起始 token」相邻插入 `*`
 *  （排除 `NUMBER NUMBER` 以避免 `2 3` 被静默当 `2*3`）。
 */
object ExpressionParser {

    /** 括号嵌套深度硬上限（calculator.md「DoS 防御」）。 */
    const val maxNestingDepth = 50

    fun parse(lex: LexResult): ParseResult {
        if (!lex.ok) {
            // 词法层已失败（EXPR_TOO_LONG / UNEXPECTED_TOKEN 等），直接透传。
            return ParseResult(null, lex.error!!, lex.sanitized, emptyList())
        }
        val p = Parser(lex.tokens, lex.sanitized)
        return try {
            val ast = p.parseExpr()
            if (!p.atEnd) {
                val t = p.tokens[p.pos]
                ParseResult(
                    null,
                    MathError(
                        code = "UNEXPECTED_TOKEN",
                        offset = p.sanitized.originalOffset(t.start),
                        message = "无法解析的多余符号 \"${p.literal(t)}\"",
                        suggestion = "检查是否漏写运算符，或在多余符号前补 \")\"",
                    ),
                    p.sanitized,
                    p.warnings,
                )
            } else {
                ParseResult(ast, null, p.sanitized, p.warnings)
            }
        } catch (e: ParserError) {
            ParseResult(null, e.error, p.sanitized, p.warnings)
        }
    }
}

private class ParserError(val error: MathError) : RuntimeException()

private class Parser(
    val tokens: List<Token>,
    val sanitized: SanitizeResult,
) {
    var pos = 0
        private set
    private var depth = 0
    val warnings = ArrayList<ParserWarning>()

    /** 上一个已消费 token 的类型（隐式乘法判定用）。 */
    private var prevType: TokenType? = null

    val atEnd: Boolean get() = pos >= tokens.size
    val current: Token get() = tokens[pos]

    fun advance() {
        prevType = tokens[pos].type
        pos++
    }

    /** 上一个产出是否为「值结束」（隐式乘法左边界）。 */
    private val endsValue: Boolean
        get() {
            val t = prevType
            return t == TokenType.number || t == TokenType.ident || t == TokenType.rparen ||
                t == TokenType.percent || t == TokenType.unit
        }

    fun fail(
        code: String,
        cleanedOffset: Int,
        message: String,
        suggestion: String? = null,
        candidates: List<String>? = null,
    ): Nothing {
        throw ParserError(
            MathError(code, sanitized.originalOffset(cleanedOffset), message, suggestion, candidates),
        )
    }

    fun literal(t: Token): String = t.text ?: symbol(t.type)

    private fun symbol(ty: TokenType): String = when (ty) {
        TokenType.plus -> "+"
        TokenType.minus -> "-"
        TokenType.star -> "*"
        TokenType.slash -> "/"
        TokenType.caret -> "^"
        TokenType.percent -> "%"
        TokenType.lparen -> "("
        TokenType.rparen -> ")"
        TokenType.comma -> ","
        TokenType.to -> "to"
        else -> "?"
    }

    // —— 文法自顶向下 ──────────────────────────────────────────────
    // expr   := term (('+'|'-') term)*
    // term   := unary (('*'|'/') unary | 隐式乘法 unary)*
    // unary  := ('-'|'+') unary | power
    // power  := postfix ('^' unary)?          （^ 右结合，指数可含一元负号）
    // postfix:= primary ('%')*
    // primary:= NUMBER[<单位> to <单位>] | IDENT['(' args ')'] | '(' expr ')'

    fun parseExpr(): AstNode {
        var left = parseTerm()
        while (!atEnd && (current.type == TokenType.plus || current.type == TokenType.minus)) {
            val opTok = current
            advance()
            val right = parseTerm()
            val node = BinaryNode(if (opTok.type == TokenType.plus) "+" else "-", left, right)
            // A + B% / A - B% 歧义诊断（非致命 warning，不阻断求值）
            if (right is PostfixPercentNode) {
                warnings.add(
                    ParserWarning(
                        "PERCENT_AMBIGUITY",
                        "检测到 \"A ${if (opTok.type == TokenType.plus) "+" else "-"} B%\" 形式：" +
                            "严格语义为 A + (B/100)；若意图为 \"(A+B)%\" 请加括号",
                        sanitized.originalOffset(opTok.start),
                    ),
                )
            }
            left = node
        }
        return left
    }

    fun parseTerm(): AstNode {
        var left = parseUnary()
        while (!atEnd) {
            val t = current
            if (t.type == TokenType.star || t.type == TokenType.slash) {
                advance()
                left = BinaryNode(if (t.type == TokenType.star) "*" else "/", left, parseUnary())
            } else if (isImplicitMul(t)) {
                // 触发 token（ident/number/lparen）即右操作数起始，交给 parseUnary
                // 自行消费——此处**不 advance**，否则会吞掉右操作数首 token。
                left = BinaryNode("*", left, parseUnary())
            } else {
                break
            }
        }
        return left
    }

    /** 隐式乘法：上一个产出是「值结束」且当前 token 是「值起始」时插入 `*`；
     *  排除 `NUMBER NUMBER`（避免 `2 3` 被静默当 `2*3`）。 */
    private fun isImplicitMul(t: Token): Boolean {
        if (!endsValue) return false
        if (t.type == TokenType.number) {
            return prevType != TokenType.number
        }
        return t.type == TokenType.ident || t.type == TokenType.lparen
    }

    fun parseUnary(): AstNode {
        if (atEnd) {
            fail("UNEXPECTED_TOKEN", tokens.last().end, "表达式意外结束（缺少操作数）",
                suggestion = "在运算符后补上操作数")
        }
        val t = current
        if (t.type == TokenType.minus || t.type == TokenType.plus) {
            advance()
            // 允许 --5 / +-3；一元负号优先级低于 ^（由 parsePower 结构保证）
            return UnaryNode(if (t.type == TokenType.minus) "-" else "+", parseUnary())
        }
        return parsePower()
    }

    fun parsePower(): AstNode {
        val base = parsePostfix()
        if (!atEnd && current.type == TokenType.caret) {
            advance()
            // 指数部分直接调 parseUnary：既允许一元负号（-2^2 = -(2^2)），
            // 又让 ^ 右结合（2^3^2 = 2^(3^2)）。
            val exp = parseUnary()
            return BinaryNode("^", base, exp)
        }
        return base
    }

    fun parsePostfix(): AstNode {
        var node = parsePrimary()
        while (!atEnd && current.type == TokenType.percent) {
            advance() // 消费 %，_prevType 记为 percent（值结束）
            node = PostfixPercentNode(node)
        }
        return node
    }

    fun parsePrimary(): AstNode {
        if (atEnd) {
            fail("UNEXPECTED_TOKEN", if (tokens.isEmpty()) 0 else tokens.last().end,
                "表达式意外结束", suggestion = "补充缺失的操作数或运算符")
        }
        val t = current
        return when (t.type) {
            TokenType.number -> {
                val raw = sanitized.text.substring(t.start, t.end)
                advance()
                if (!atEnd && current.type == TokenType.unit) {
                    // 单位换算：<数值> <单位> to <单位>（词法层已保证 UNIT 必随 to）
                    parseConvert(NumberNode(raw))
                } else {
                    NumberNode(raw)
                }
            }

            TokenType.ident -> {
                val name = t.text!!
                advance()
                if (!atEnd && current.type == TokenType.lparen) {
                    advance() // 消费 '('
                    val args = ArrayList<AstNode>()
                    if (!atEnd && current.type != TokenType.rparen) {
                        args.add(parseExpr())
                        while (!atEnd && current.type == TokenType.comma) {
                            advance()
                            args.add(parseExpr())
                        }
                    }
                    if (atEnd || current.type != TokenType.rparen) {
                        fail("UNMATCHED_PARENTHESIS", t.start,
                            "函数 \"$name(\" 缺少匹配的 \")\"", suggestion = "在参数后补 \")\"")
                    }
                    advance()
                    CallNode(name, args)
                } else {
                    IdentNode(name)
                }
            }

            TokenType.lparen -> {
                advance()
                depth++
                if (depth > ExpressionParser.maxNestingDepth) {
                    fail("NESTING_TOO_DEEP", t.start,
                        "括号嵌套深度超过 ${ExpressionParser.maxNestingDepth}",
                        suggestion = "拆分表达式或移除多余括号")
                }
                val inner = parseExpr()
                if (atEnd || current.type != TokenType.rparen) {
                    fail("UNMATCHED_PARENTHESIS", t.start, "缺少匹配的 \")\"",
                        suggestion = "在相应位置补 \")\"")
                }
                advance()
                depth--
                inner
            }

            TokenType.unit -> fail("UNEXPECTED_TOKEN", t.start, "单位 \"${t.text}\" 未跟随数值",
                suggestion = "换算须写作 \"<数值> <单位> to <单位>\"")

            TokenType.to -> fail("UNEXPECTED_TOKEN", t.start,
                "关键字 \"to\" 前缺少 \"<数值> <单位>\"",
                suggestion = "换算须写作 \"<数值> <单位> to <单位>\"")

            else -> fail("UNEXPECTED_TOKEN", t.start,
                "孤立符号 \"${literal(t)}\" 出现在表达式起始/运算符位置",
                suggestion = "检查是否多写或漏写操作数")
        }
    }

    /** 当前 token 为 UNIT（from unit），消费 `UNIT to UNIT` 产出 [ConvertNode]。 */
    private fun parseConvert(value: AstNode): AstNode {
        val fromUnit = current.text!!
        advance()
        if (atEnd || current.type != TokenType.to) {
            fail("UNEXPECTED_TOKEN", current.start, "单位 \"$fromUnit\" 后缺少 \"to\"",
                suggestion = "换算须写作 \"<数值> $fromUnit to <目标单位>\"")
        }
        advance() // 消费 to
        if (atEnd || current.type != TokenType.unit) {
            fail("UNEXPECTED_TOKEN", current.start, "\"to\" 后缺少目标单位",
                suggestion = "补充目标单位，如 \"m/s\"")
        }
        val toUnit = current.text!!
        advance()
        return ConvertNode(value, fromUnit, toUnit)
    }
}

package com.goodhub.goodtools.core.math

import com.goodhub.goodtools.core.units.UnitConverter
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** 求值结果。失败带 [MathError]——**永不返回 null**。 */
class EvalResult(
    val value: Decimal?,
    val error: MathError?,
) {
    val ok: Boolean get() = error == null

    companion object {
        fun ok(value: Decimal) = EvalResult(value, null)
        fun fail(error: MathError) = EvalResult(null, error)
    }
}

/** 表达式求值器（Decimal 主链路，calculator.md「精度 / 健壮性」）。
 *
 *  - 四则、百分比、整数幂在 [Decimal] 上精确求值（`0.1 + 0.2 == 0.3`）；
 *  - 超越函数（`sqrt`/`sin`/`ln`/…）与单位换算因固有非精确性走 `double`，
 *    结果回装 [Decimal]（换算因子本就是近似常量，属设计内，非静默降级）；
 *  - DoS 防御：[ExpressionEvaluator.MAX_STEPS] 限制求值步数，配合 Lexer 的
 *    `EXPR_TOO_LONG` 与 Parser 的 `NESTING_TOO_DEEP`。
 */
object ExpressionEvaluator {

    /** 单表达式最大求值步数（AST 节点访问次数），超出即 `EVAL_STEP_LIMIT`。 */
    const val MAX_STEPS = 100000

    fun evaluate(node: AstNode, maxSteps: Int = MAX_STEPS): EvalResult {
        val ev = Evaluator(maxSteps)
        return try {
            EvalResult.ok(ev.eval(node))
        } catch (err: EvalError) {
            EvalResult.fail(err.error)
        }
    }

    /** 一站式：词法 → 语法 → 求值。任一层失败透传其错误。 */
    fun evalExpression(src: String, maxSteps: Int = MAX_STEPS): EvalResult {
        val lex = ExpressionLexer.lex(src)
        if (!lex.ok) return EvalResult.fail(lex.error!!)
        val parsed = ExpressionParser.parse(lex)
        if (!parsed.ok) return EvalResult.fail(parsed.error!!)
        return evaluate(parsed.ast!!, maxSteps)
    }
}

private class EvalError(val error: MathError) : RuntimeException()

private class Evaluator(private val maxSteps: Int) {
    private var steps = 0

    private fun fail(
        code: String,
        message: String,
        suggestion: String? = null,
        candidates: List<String>? = null,
    ): Nothing {
        throw EvalError(MathError(code, 0, message, suggestion, candidates))
    }

    fun eval(node: AstNode): Decimal {
        steps++
        if (steps > maxSteps) {
            fail("EVAL_STEP_LIMIT", "表达式求值步数超过 $maxSteps",
                suggestion = "拆分表达式或降低嵌套层数")
        }
        return when (node) {
            is NumberNode -> Decimal.parse(node.raw)
            is IdentNode -> evalIdent(node.name)
            is UnaryNode -> {
                val v = eval(node.operand)
                if (node.op == "-") -v else v
            }
            is PostfixPercentNode -> (eval(node.operand) / Decimal.fromInt(100)).toDecimal()
            is BinaryNode -> evalBinary(node.op, node.left, node.right)
            is CallNode -> evalCall(node.name, node.args)
            is ConvertNode -> evalConvert(node)
        }
    }

    private fun evalIdent(name: String): Decimal = when (name) {
        // 与 Dart `math.pi.toString()` / `math.e.toString()` 完全一致的十进制字面量。
        "pi" -> Decimal.parse("3.141592653589793")
        "e" -> Decimal.parse("2.718281828459045")
        else -> fail("UNDEFINED_VARIABLE",
            "未定义标识符 '$name'（仅支持常量 pi / e 与函数调用）",
            candidates = similarName(name, listOf("pi", "e")))
    }

    private fun evalBinary(op: String, left: AstNode, right: AstNode): Decimal {
        val l = eval(left)
        val r = eval(right)
        return when (op) {
            "+" -> l + r
            "-" -> l - r
            "*" -> l * r
            "/" -> {
                if (r == Decimal.zero) {
                    fail("DIVISION_BY_ZERO", "除数不能为 0", suggestion = "检查分母是否为 0")
                }
                (l / r).toDecimal(Decimal.NON_TERMINATING_SCALE)
            }
            "^" -> pow(l, r)
            else -> fail("UNEXPECTED_TOKEN", "未知运算符 \"$op\"")
        }
    }

    /** `base^exp`：整数指数走 Decimal 精确幂；否则走 double（超越运算固有近似）。 */
    private fun pow(base: Decimal, exp: Decimal): Decimal {
        if (isWhole(exp)) {
            val e = exp.round().toInt()
            if (e < 0 && base == Decimal.zero) {
                fail("DIVISION_BY_ZERO", "0 的负数次幂无定义", suggestion = "检查底数与指数")
            }
            return intPow(base, e)
        }
        val d = base.toDouble().pow(exp.toDouble())
        if (d.isNaN() || d.isInfinite()) {
            fail("MATH_DOMAIN_ERROR", "幂运算结果未定义（如负数开分数次幂）")
        }
        return toDecimal(d)
    }

    /** 自实现整数幂：正确处理负底数（符号随奇偶）与负指数（= 1 / |base|^|e|），
     *  避免依赖 Decimal.pow 的符号行为。 */
    private fun intPow(base: Decimal, e: Int): Decimal {
        if (e == 0) return Decimal.fromInt(1)
        val sign = if (base < Decimal.zero && e % 2 != 0) -1 else 1
        var b = base.abs()
        var res = Decimal.fromInt(1)
        var exp = abs(e)
        while (exp > 0) {
            if (exp % 2 != 0) res = res * b
            b = b * b
            exp /= 2
        }
        val magnitude = res * Decimal.fromInt(sign)
        if (e < 0) {
            return (Decimal.fromInt(1) / magnitude).toDecimal(Decimal.NON_TERMINATING_SCALE)
        }
        return magnitude
    }

    private fun evalCall(name: String, args: List<AstNode>): Decimal {
        val evaluated = args.map { eval(it) }
        return when (name) {
            // —— Decimal 精确（无超越）——
            "abs" -> { arity(name, evaluated, 1); evaluated[0].abs() }
            "min" -> { arity(name, evaluated, 2); if (evaluated[0] <= evaluated[1]) evaluated[0] else evaluated[1] }
            "max" -> { arity(name, evaluated, 2); if (evaluated[0] >= evaluated[1]) evaluated[0] else evaluated[1] }
            "mod" -> {
                arity(name, evaluated, 2)
                if (evaluated[1] == Decimal.zero) {
                    fail("DIVISION_BY_ZERO", "mod 的除数不能为 0")
                }
                evaluated[0] % evaluated[1]
            }
            "pow" -> { arity(name, evaluated, 2); pow(evaluated[0], evaluated[1]) }

            // —— 超越函数：走 double 回装 Decimal ——
            "sqrt" -> fn1(name, evaluated, domain = { a -> a < 0.0 }, domainMsg = "sqrt 不支持负数") { a -> sqrt(a) }
            "cbrt" -> fn1(name, evaluated) { a -> a.pow(1.0 / 3.0) }
            "ln" -> fn1(name, evaluated, domain = { a -> a <= 0.0 }, domainMsg = "ln 要求输入 > 0") { a -> ln(a) }
            "log", "log10" -> fn1(name, evaluated, domain = { a -> a <= 0.0 }, domainMsg = "log 要求输入 > 0") { a -> ln(a) / ln(10.0) }
            "exp" -> fn1(name, evaluated, domain = { a -> abs(a) > 700.0 }, domainMsg = "exp 输入过大导致溢出") { a -> exp(a) }
            "sin" -> fn1(name, evaluated) { a -> sin(a) }
            "cos" -> fn1(name, evaluated) { a -> cos(a) }
            "tan" -> fn1(name, evaluated) { a -> tan(a) }
            "asin" -> fn1(name, evaluated, domain = { a -> a < -1.0 || a > 1.0 }, domainMsg = "asin 输入须在 [-1,1]") { a -> asin(a) }
            "acos" -> fn1(name, evaluated, domain = { a -> a < -1.0 || a > 1.0 }, domainMsg = "acos 输入须在 [-1,1]") { a -> acos(a) }
            "atan" -> fn1(name, evaluated) { a -> atan(a) }
            "floor" -> fn1(name, evaluated) { a -> floor(a) }
            "ceil" -> fn1(name, evaluated) { a -> ceil(a) }
            "round" -> fn1(name, evaluated) { a -> Math.round(a).toDouble() }
            "sign" -> fn1(name, evaluated) { a -> a.sign }

            else -> fail("UNKNOWN_FUNCTION", "未知函数 '$name'",
                candidates = similarName(name, knownFns))
        }
    }

    private fun arity(name: String, args: List<Decimal>, want: Int) {
        if (args.size != want) {
            fail("ARGUMENT_COUNT_MISMATCH",
                "函数 '$name' 需要 $want 个参数，收到 ${args.size} 个",
                suggestion = "检查参数个数与分隔逗号")
        }
    }

    /** 单参超越函数：[domain] 越界时 `MATH_DOMAIN_ERROR`，结果 NaN/Inf 同样报错。
     *  [f] 置于末位（无默认值）以支持尾随 lambda 调用。 */
    private fun fn1(
        name: String,
        args: List<Decimal>,
        domain: ((Double) -> Boolean)? = null,
        domainMsg: String? = null,
        f: (Double) -> Double,
    ): Decimal {
        arity(name, args, 1)
        val x = args[0].toDouble()
        if (domain != null && domain(x)) {
            fail("MATH_DOMAIN_ERROR", domainMsg ?: "函数 '$name' 收到越界输入")
        }
        val d = f(x)
        if (d.isNaN() || d.isInfinite()) {
            fail("MATH_DOMAIN_ERROR", "函数 '$name' 计算结果未定义")
        }
        return toDecimal(d)
    }

    private fun evalConvert(n: ConvertNode): Decimal {
        val v = eval(n.value)
        val conv = UnitConverter.convert(v.toDouble(), n.fromUnit, n.toUnit)
        if (!conv.success) {
            fail(conv.code!!, conv.message!!, candidates = conv.candidates)
        }
        return toDecimal(conv.value!!)
    }

    private fun isWhole(d: Decimal): Boolean = d == d.round()

    /** double → Decimal。`Double.toString()` 为标准十进制/科学计数法，`Decimal.parse`
     *  可解析；结果本就近似（超越/单位固有），精确性非诉求。 */
    private fun toDecimal(d: Double): Decimal = Decimal.parse(d.toString())

    private fun similarName(name: String, candidates: List<String>): List<String> {
        fun dist(a: String, b: String): Int {
            if (a == b) return 0
            val m = a.length
            val n = b.length
            if (m == 0) return n
            if (n == 0) return m
            var prev = IntArray(n + 1) { i -> i }
            for (i in 1..m) {
                val cur = IntArray(n + 1)
                cur[0] = i
                for (j in 1..n) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                }
                prev = cur
            }
            return prev[n]
        }
        return candidates.filter { dist(name, it) <= 2 }
    }

    private val knownFns = listOf(
        "sqrt", "cbrt", "abs", "ln", "log", "log10", "exp", "sin", "cos", "tan",
        "asin", "acos", "atan", "floor", "ceil", "round", "sign", "min", "max",
        "mod", "pow",
    )
}

/** 数值展示格式化：四舍五入到 [scale] 位小数并去尾随 0。
 *
 *  `Decimal` 主链路保证 `0.1+0.2 → 0.3` 此类精确结果不被末尾噪声污染；
 *  超越/单位结果本就近似，按 [scale] 截断足矣。
 */
fun formatDecimal(d: Decimal, scale: Int = 12): String {
    val factor = Decimal.fromInt(10).pow(scale).toDecimal()
    val result = ((d * factor).round() / factor).toDecimal()
    var s = result.toString()
    if (s.contains('.')) {
        s = s.replace(Regex("0+$"), "").replace(Regex("\\.$"), "")
    }
    return if (s.isEmpty()) "0" else s
}

// 计算器 UI 适配层（移植自 lib/ui_ports/calculator_port.dart，阶段 1 推迟项）。
// 纪律：UI 只吃类型化 CalcView，绝不消费 MCP 工具面的 {content,isError} 文本信封
// 那必然触发 JSON 解码并把 UI 绑死传输格式。纯 JVM，可 headless 单测。
// 计算真相源直接取 :core 内核（ExpressionEvaluator / UnitConverter），不经 buildMathTool。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.math.ExpressionEvaluator
import com.goodhub.goodtools.core.units.UnitConverter

/** 计算器视图模型：双轨出参（text 人类可读 / numeric 无损数值）+ 结构化错误。 */
data class CalcView(
    val ok: Boolean,
    val text: String? = null,
    val numeric: String? = null,
    val formula: String? = null,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
    val candidates: List<String> = emptyList(),
    val warning: String? = null,
)

class CalculatorPort {

    /** 表达式求值：Decimal 精确链路，去尾随零后回显（与 Dart decimal 包同口径）。 */
    fun eval(expression: String): CalcView {
        val result = ExpressionEvaluator.evalExpression(expression)
        if (!result.ok) {
            val err = result.error!!
            return CalcView(
                ok = false,
                errorCode = err.code,
                message = err.message,
                suggestion = err.suggestion,
                candidates = err.candidates ?: emptyList(),
            )
        }
        val text = result.value!!.bd.stripTrailingZeros().toPlainString()
        return CalcView(ok = true, text = text, numeric = text)
    }

    /** 单位换算：回显规范单位 id 与换算过程（与 MCP unit_convert 同口径）。 */
    fun convert(value: Double, from: String, to: String): CalcView {
        val r = UnitConverter.convert(value, from, to)
        if (!r.success) {
            return CalcView(
                ok = false,
                errorCode = r.code,
                message = r.message,
                candidates = r.candidates ?: emptyList(),
            )
        }
        val numeric = r.value?.toString()
        return CalcView(
            ok = true,
            text = "$numeric ${r.toUnit}",
            numeric = numeric,
            formula = r.formula,
            warning = r.warning,
        )
    }

    /** 行内解析调度器（草稿纸单行口径）：空行与注释行返回 null；ans 引用、百分号后缀、
     *  全角符号归一、单位换算分流后交内核求值。纯 JVM，无平台依赖。 */
    fun evalLine(rawLine: String, ans: String? = null): CalcView? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null
        // 注释·分节行（P2）：`#` 或 `//` 开头 = 全宽纯文本注记，不触发求值（与空行同语义
        // 返回 null——evaluateAll 天然跳过、不进 ans 链），供草稿分节标题与备注。
        if (isCommentLine(line)) return null

        var normalized = line
            .replace("×", "*")
            .replace("÷", "/")
            .replace("＋", "+")
            .replace("－", "-")
            .replace("（", "(")
            .replace("）", ")")

        // ans 引用先于其它归一，避免被百分号 / 单位正则误伤。
        if (ANS_REF.containsMatchIn(normalized)) {
            if (ans.isNullOrEmpty()) {
                return CalcView(
                    ok = false,
                    errorCode = "ANS_UNAVAILABLE",
                    message = "ans 引用失败：上一行没有可用结果",
                )
            }
            normalized = ANS_REF.replace(normalized) { ans }
        }

        normalized = PERCENT_SUFFIX.replace(normalized) { m ->
            "(${m.groupValues[1]}/100)"
        }

        val unitMatch = UNIT_LINE.find(normalized)
        if (unitMatch != null) {
            val raw = unitMatch.groupValues[1].trim()
            val value = raw.toDoubleOrNull() ?: evalNumeric(raw)
            if (value != null) {
                return convert(value, unitMatch.groupValues[2], unitMatch.groupValues[3])
            }
        }
        return eval(normalized)
    }

    private fun evalNumeric(expression: String): Double? {
        val view = eval(expression)
        return if (view.ok) view.numeric?.toDoubleOrNull() else null
    }

    companion object {
        private val ANS_REF = Regex("""\bans\b""", RegexOption.IGNORE_CASE)

        /** 行是否含 ans 引用（P2 高亮判定，渲染层用；纯 JVM 可测）。 */
        fun usesAnsRef(line: String): Boolean = ANS_REF.containsMatchIn(line.trim())

        /** 注释·分节行判定（`#`/`//` 开头）：求值层与渲染层同源口径（P2）。 */
        fun isCommentLine(line: String): Boolean {
            val t = line.trimStart()
            return t.startsWith("#") || t.startsWith("//")
        }
        private val PERCENT_SUFFIX = Regex("""(\d+(?:\.\d+)?)%""")
        // 单位串收中文与拉丁字母；连接字 to / in / 换算 同义（与 Dart 原型逐字对齐）。
        private val UNIT_LINE = Regex(
            """^(.+?)\s*([A-Za-z°μΩ一-龥/]+)\s+(?:to|in|换算)\s+([A-Za-z°μΩ一-龥/]+)$""",
        )
    }
}

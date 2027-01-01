// math_utility 领域网关适配层（S3e，移植自 lib/tools/math/math_tool.dart）：
// 把 calculator 数学内核包成 1 个 MCP 工具，注册 calc_eval / unit_convert /
// unit_list / list_stats 四个 R 档子操作。
//
// 可见性（§3.3 G2）：仅公开 buildMathTool()；具体子操作类为 internal。
// 本文件**不 import CommandGateway**、不出现 dispatch / admits 调用 ——
// math 全 R 档，物理上不触达写门禁（无头架构红线）。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.math.Decimal
import com.goodhub.goodtools.core.math.ExpressionEvaluator
import com.goodhub.goodtools.core.math.formatDecimal
import com.goodhub.goodtools.core.mcp.CategoryTool
import com.goodhub.goodtools.core.mcp.SubAction
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.ToolVisibility
import com.goodhub.goodtools.core.action.parseDouble
import com.goodhub.goodtools.core.action.parseInt
import com.goodhub.goodtools.core.mcp.encode
import com.goodhub.goodtools.core.units.UnitConverter

/** 公开入口：构建 `math_utility` 领域网关（计算 + 换算），注册 4 个子操作。
 *
 * 全部为 R 档（无写操作），[CategoryTool] 的 commandGateway 传 null
 * （call 仅 W 档才触达网关，R 档物理不可穿透）。
 *
 * [ToolVisibility.SHARED]：本域属四大聚合工具之一，声明允许宿主收进共享面。
 */
fun buildMathTool(): CategoryTool {
    val cat = CategoryTool(
        categoryName = "math_utility",
        categoryDescription = "计算与单位换算（高精度表达式求值 / 单位双向换算 / 单位自省）",
        commandGateway = null,
        visibility = ToolVisibility.SHARED,
        // SDK 0.2.0 annotations：四子操作（求值/换算/自省/统计）均为纯函数，无副作用。
        readOnlyHint = true,
    )
    cat.register(CalcEvalSub())
    cat.register(UnitConvertSub())
    cat.register(UnitListSub())
    cat.register(ListStatsSub())
    return cat
}

/** 双轨出参：把业务载荷包成单条 text content（JSON），Agent 可直接解析复用。 */
internal fun jsonSuccess(payload: Map<String, Any?>): SubActionResult = SubActionResult.success(
    listOf(linkedMapOf("type" to "text", "text" to encode(payload))),
)

/** 数值双轨：优先无损数值；超出 double 无损表示范围退化为字符串
 *  （calculator.md「numericValue 超 JSON 数值范围时退化为 string」）。
 */
internal fun numericValue(value: Decimal): Any {
    val dv = value.toDouble()
    // 无损回判：double 再解析回 Decimal 仍等值 ⇒ 可安全用 num 传递
    return if (Decimal.parse(dv.toString()) == value) dv else value.toString()
}

/** 统一结构化错误：产出双轨错误体（含 code/message/可选 offset/candidates），
 *  前缀由 CategoryTool.call 经 withPrefix 注入（G1/G5）。
 */
internal fun err(
    code: String,
    message: String,
    offset: Int? = null,
    candidates: List<String>? = null,
    suggestion: String? = null,
): SubActionResult {
    val d = LinkedHashMap<String, Any?>()
    d["code"] = code
    d["message"] = message
    if (offset != null) d["offset"] = offset
    if (suggestion != null) d["suggestion"] = suggestion
    if (!candidates.isNullOrEmpty()) d["candidates"] = candidates
    return SubActionResult.structuredError(code, message, d)
}

internal class CalcEvalSub : SubAction {
    override val name = "calc_eval"

    override val description =
        "安全执行高精度算术与科学表达式求值。支持四则运算、幂(^右结合)、括号嵌套、" +
            "科学函数(sqrt/abs/sin/cos/ln/log10 等)及常量(pi,e)；支持 \"<值> <单位> to <单位>\" 内联换算，" +
            "连接字 to/换算 同义，单位名可用中文别名（公里/英里/公斤/摄氏度等）。" +
            "注意：% 为后缀百分率(50%=0.5)；取模用 mod(a,b)；隐式乘法=显式*(1/2pi=(1/2)*pi)。"

    override val paramSignature =
        "calc_eval(expr: string, precision?, roundingMode?, angleMode?, context?) [必填: expr]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val expr = params["expr"]
        if (expr !is String || expr.isBlank()) {
            return err("MISSING_ARGUMENT", "缺少必填参数 expr（字符串表达式）")
        }

        // G5 宽容解析可选参数：缺参/不可解析一律返回带 code 的 error，禁止兜底默认值。
        val precision = parseInt(params["precision"]) // 小数位；null = 内部默认
        val angleMode = params["angleMode"] // 暂仅 rad 内核支持
        val roundingMode = params["roundingMode"] // 暂仅 halfUp
        val context = params["context"] // 变量注入（内核待扩展）

        val warnings = mutableListOf<String>()
        if (angleMode is String && angleMode != "rad") {
            warnings.add("angleMode=\"$angleMode\" 暂未支持，按默认 rad（弧度）求值")
        }
        if (roundingMode is String && roundingMode != "halfUp") {
            warnings.add("roundingMode=\"$roundingMode\" 暂未支持，按默认 halfUp")
        }
        if (context is Map<*, *> && context.isNotEmpty()) {
            warnings.add("context 变量注入暂未支持（内核待扩展），已忽略")
        }

        val res = ExpressionEvaluator.evalExpression(expr)
        if (res.error != null) {
            val e = res.error
            val errJson = LinkedHashMap<String, Any?>()
            errJson["code"] = e.code
            errJson["offset"] = e.offset
            errJson["message"] = e.message
            if (e.suggestion != null) errJson["suggestion"] = e.suggestion
            if (!e.candidates.isNullOrEmpty()) errJson["candidates"] = e.candidates
            return SubActionResult.structuredError(e.code, e.message, errJson)
        }

        val value = res.value!!
        val payload = LinkedHashMap<String, Any?>()
        payload["success"] = true
        payload["result"] = formatDecimal(value, scale = precision ?: 12)
        payload["numericValue"] = numericValue(value)
        payload["expression"] = expr.trim()
        if (warnings.isNotEmpty()) payload["warning"] = warnings.joinToString("；")
        return jsonSuccess(payload)
    }
}

internal class UnitConvertSub : SubAction {
    override val name = "unit_convert"

    override val description =
        "量纲双向换算（长度/质量/温度/面积/体积/速度/存储/压强/功率/油耗等 11 类）。" +
            "别名容错（km/h、公里每小时、公里、英里、℃、celsius 均可）；" +
            "未知单位见 error.candidates 自愈。"

    override val paramSignature =
        "unit_convert(value: number|string, from: string, to: string, precision?, standard?) [必填: value, from, to]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val value = parseDouble(params["value"]) // G5 宽容：num 或数字串
        val from = params["from"]
        val to = params["to"]
        if (value == null) {
            return err("MISSING_ARGUMENT", "缺少必填参数 value（数值或可解析字符串）")
        }
        if (from !is String || to !is String) {
            return err("MISSING_ARGUMENT", "缺少必填参数 from / to（单位代号字符串）")
        }
        val conv = UnitConverter.convert(value, from, to)
        if (!conv.success) {
            val errJson = LinkedHashMap<String, Any?>()
            val code = conv.code!!
            val message = conv.message!!
            errJson["code"] = code
            errJson["message"] = message
            if (!conv.candidates.isNullOrEmpty()) errJson["candidates"] = conv.candidates
            return SubActionResult.structuredError(code, message, errJson)
        }
        val out = conv.value!!
        val precision = parseInt(params["precision"])
        val payload = LinkedHashMap<String, Any?>()
        payload["success"] = true
        payload["result"] =
            "${formatDecimal(Decimal.parse(out.toString()), scale = precision ?: 12)} ${conv.toUnit}"
        payload["numericValue"] = out
        payload["fromUnit"] = conv.fromUnit
        payload["toUnit"] = conv.toUnit
        payload["formula"] = conv.formula
        if (conv.warning != null) payload["warning"] = conv.warning
        return jsonSuccess(payload)
    }
}

internal class UnitListSub : SubAction {
    override val name = "unit_list"

    override val description =
        "分级自省省 Token：无参返回量纲概览；传 dimension 展开该量纲单位、传 search 模糊检索单位别名。"

    override val paramSignature = "unit_list(dimension?: string, search?: string) [全可选]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val dimension = params["dimension"]
        val search = params["search"]

        // 一级目录：量纲概览（无参 / 仅给空串）
        if (dimension !is String && search !is String) {
            val dims = UnitConverter.listDimensions()
                .map { it["dimension"] }
                .filterIsInstance<String>()
            return jsonSuccess(linkedMapOf("success" to true, "dimensions" to dims))
        }

        val dim = dimension as? String
        val q = search as? String
        val units = UnitConverter.listUnits(dimension = dim, search = q)

        var baseUnit: String? = null
        if (dim != null) {
            baseUnit = UnitConverter.listDimensions()
                .firstOrNull { it["dimension"] == dim }
                ?.get("baseUnit") as? String
        }

        val payload = LinkedHashMap<String, Any?>()
        payload["success"] = true
        payload["units"] = units
        if (dim != null) {
            payload["dimension"] = dim
            if (baseUnit != null) payload["baseUnit"] = baseUnit
        }
        return jsonSuccess(payload)
    }
}

/** 列表元素 → Decimal：num 走类型分派，字符串走 tryParse 保留完整精度。
 *  不可解析返回 null，由子操作转结构化错误（G5：禁兜底默认值）。
 */
private fun parseDecimalElement(v: Any?): Decimal? = when (v) {
    is Int -> Decimal.fromInt(v)
    is Long -> Decimal.fromInt(v)
    is Number -> Decimal.parse(v.toString())
    is String -> Decimal.tryParse(v.trim())
    else -> null
}

internal class ListStatsSub : SubAction {
    override val name = "list_stats"

    override val description =
        "高精度列表统计（Decimal 内核，不先转 double，长列表/高精度数值专用）：" +
            "op 取 sort（升/降序排序）/ max / min（附下标）/ sum / mean / median。" +
            "元素支持数值或高精度数字串（如 \"0.123456789012345678\"）。"

    override val paramSignature =
        "list_stats(values: number[]|string[], op: string, order?: \"asc\"|\"desc\", precision?) " +
            "[必填: values, op；op 取 sort/max/min/sum/mean/median]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val rawValues = params["values"]
        val op = params["op"]
        if (rawValues !is List<*> || rawValues.isEmpty()) {
            return err("MISSING_ARGUMENT", "缺少必填参数 values（非空数组：数值或高精度数字串）")
        }
        if (op !is String || op !in OPS) {
            return err(
                "INVALID_ARGUMENT", "op 非法：$op",
                candidates = OPS,
                suggestion = "op 取 ${OPS.joinToString(" / ")} 之一",
            )
        }

        // 逐元素解析，不可解析带下标报错（禁静默跳过/兜底）
        val values = mutableListOf<Decimal>()
        for (i in rawValues.indices) {
            val d = parseDecimalElement(rawValues[i])
                ?: return err("INVALID_ARGUMENT", "values[$i] 不是合法数值：${rawValues[i]}")
            values.add(d)
        }

        val precision = parseInt(params["precision"])
        if (precision != null && precision < 0) {
            return err("INVALID_ARGUMENT", "precision 须为非负整数：$precision")
        }
        // 直传值（sort/max/min 的元素）缺省原样输出保精度；显式 precision 才舍入。
        // 计算值（sum/mean/median）除法有尾迹，仍走 formatDecimal（缺省 12 位）。
        val fmtExact: (Decimal) -> String =
            if (precision != null) { d -> formatDecimal(d, scale = precision) } else { d -> d.toString() }
        val scale = precision ?: 12

        val payload = LinkedHashMap<String, Any?>()
        payload["success"] = true
        payload["op"] = op
        payload["count"] = values.size

        when (op) {
            "sort" -> {
                val order = params["order"] ?: "asc"
                if (order !is String || (order != "asc" && order != "desc")) {
                    return err("INVALID_ARGUMENT", "order 非法：$order", suggestion = "order 取 asc / desc（缺省 asc）")
                }
                val sorted = if (order == "asc") values.sorted() else values.sortedDescending()
                payload["result"] = sorted.map(fmtExact)
                payload["numericValues"] = sorted.map { numericValue(it) }
                if (order != "asc") payload["order"] = order
            }
            "max", "min" -> {
                var best = 0
                for (i in 1 until values.size) {
                    val c = values[i].compareTo(values[best])
                    if (if (op == "max") c > 0 else c < 0) best = i
                }
                payload["result"] = fmtExact(values[best])
                payload["numericValue"] = numericValue(values[best])
                payload["index"] = best
            }
            "sum", "mean" -> {
                var sum = Decimal.fromInt(0)
                for (v in values) sum += v
                val result = if (op == "sum") {
                    sum
                } else {
                    (sum / Decimal.fromInt(values.size)).toDecimal(scale = 30)
                }
                payload["result"] = formatDecimal(result, scale = scale)
                payload["numericValue"] = numericValue(result)
            }
            "median" -> {
                val sorted = values.sorted()
                val mid = sorted.size / 2
                val result: Decimal = if (sorted.size % 2 == 1) {
                    sorted[mid]
                } else {
                    ((sorted[mid - 1] + sorted[mid]) / Decimal.fromInt(2)).toDecimal(scale = 30)
                }
                payload["result"] = formatDecimal(result, scale = scale)
                payload["numericValue"] = numericValue(result)
            }
        }
        return jsonSuccess(payload)
    }

    companion object {
        private val OPS = listOf("sort", "max", "min", "sum", "mean", "median")
    }
}

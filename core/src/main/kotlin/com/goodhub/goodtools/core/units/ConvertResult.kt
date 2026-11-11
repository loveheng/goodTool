package com.goodhub.goodtools.core.units

/**
 * 单位换算结果（纯函数出口，无 MCP 形状耦合）。
 *
 * 失败统一带机器可读 [code] + [message] + [candidates]（自愈），**永不返回 null**——
 * 交由上层转结构化信封，禁静默兜底。移植自 `lib/tools/math/convert_result.dart`。
 */
data class ConvertResult(
    val success: Boolean,
    val value: Double? = null,
    val fromUnit: String? = null,
    val toUnit: String? = null,
    val formula: String? = null,
    val code: String? = null,
    val message: String? = null,
    val candidates: List<String>? = null,
    val warning: String? = null,
) {
    companion object {
        fun ok(
            value: Double,
            fromUnit: String,
            toUnit: String,
            formula: String,
            warning: String? = null,
        ) = ConvertResult(
            success = true,
            value = value,
            fromUnit = fromUnit,
            toUnit = toUnit,
            formula = formula,
            warning = warning,
        )

        fun fail(code: String, message: String, candidates: List<String>? = null) =
            ConvertResult(success = false, code = code, message = message, candidates = candidates)
    }
}

package com.goodhub.goodtools.core.units

/** 换算模型类型。移植自 `lib/tools/math/unit_definition.dart`。 */
enum class TransformType { linear, affine, reciprocal, iecSi }

/**
 * 单位定义。
 *
 * [id] 为归一化后的标准代号（`unit_list` 自省与出参 `fromUnit`/`toUnit` 引用它）；
 * [aliases] 为归一化后命中的别名（大小写/符号容错），[symbols] 为人类可读展示符号。
 */
data class UnitDefinition(
    val id: String,
    val name: String,
    val dimension: String,
    val transform: TransformType = TransformType.linear,
    val factor: Double = 1.0,
    val offset: Double = 0.0,
    val reciprocalK: Double = 0.0,
    val aliases: List<String> = emptyList(),
    val symbols: List<String> = emptyList(),
) {
    /** 自省输出形状（`unit_list` 展开层）。 */
    fun toJson(): Map<String, Any?> = mapOf(
        "id" to id,
        "name" to name,
        "symbols" to (if (symbols.isEmpty()) listOf(id) else symbols),
    )
}

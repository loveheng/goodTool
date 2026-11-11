package com.goodhub.goodtools.core.units

/**
 * 单位换算引擎：模型驱动 + 多模型分派。
 *
 * 每个单位在 [UnitRegistry] 声明 [TransformType]，引擎按类型套用纯函数；新增换算模型
 * 才改 [convert] 的 dispatch，新增量纲/单位只扩注册表。
 * 移植自 `lib/tools/math/unit_converter.dart`。
 */
object UnitConverter {

    /** 双向换算。[value] 为待换算数值，[fromRaw]/[toRaw] 接受任意别名写法。 */
    fun convert(value: Double, fromRaw: String, toRaw: String): ConvertResult {
        val from = UnitRegistry.find(fromRaw)
        if (from == null) {
            return ConvertResult.fail("UNKNOWN_UNIT", "未知单位 '$fromRaw'", UnitRegistry.findSimilar(fromRaw))
        }
        val to = UnitRegistry.find(toRaw)
        if (to == null) {
            return ConvertResult.fail("UNKNOWN_UNIT", "未知单位 '$toRaw'", UnitRegistry.findSimilar(toRaw))
        }
        if (from.dimension != to.dimension) {
            return ConvertResult.fail("DIMENSION_MISMATCH", "无法在 ${from.dimension} 与 ${to.dimension} 之间换算")
        }
        return when (from.transform) {
            TransformType.affine -> convertAffine(value, from, to)
            TransformType.reciprocal -> convertReciprocal(value, from, to)
            TransformType.linear, TransformType.iecSi -> convertLinear(value, from, to)
        }
    }

    /** `base = in × a_from + b_from`；`out = (base − b_to) / a_to`（温度）。 */
    private fun convertAffine(value: Double, from: UnitDefinition, to: UnitDefinition): ConvertResult {
        val base = value * from.factor + from.offset
        val out = (base - to.offset) / to.factor
        return ConvertResult.ok(
            out, from.id, to.id,
            "((($value × ${from.factor} + ${from.offset}) - ${to.offset}) / ${to.factor})",
        )
    }

    /** 油耗/能效：消耗制（`l/100km`）与里程制（`mpg`/`km/L`/`mpg_uk`）跨制严格反比例，同制正比例。 */
    private fun convertReciprocal(value: Double, from: UnitDefinition, to: UnitDefinition): ConvertResult {
        if (value <= 0) {
            return ConvertResult.fail("DIVISION_BY_ZERO", "油耗换算输入必须大于 0")
        }
        val isFromConsumption = from.id == "l/100km"
        val isToConsumption = to.id == "l/100km"
        if (isFromConsumption != isToConsumption) {
            // 跨制：out = (K_from × K_to) / in（如 l/100km → mpg = 235.215 / in）
            val out = (from.reciprocalK * to.reciprocalK) / value
            return ConvertResult.ok(
                out, from.id, to.id,
                "(${from.reciprocalK} × ${to.reciprocalK}) / $value",
            )
        }
        // 同制（均里程制，或均为 l/100km）：out = in × K_to / K_from
        val out = value * (to.reciprocalK / from.reciprocalK)
        return ConvertResult.ok(
            out, from.id, to.id,
            "$value × (${to.reciprocalK} / ${from.reciprocalK})",
        )
    }

    /** `out = in × factor_from / factor_to`（linear 与 iecSi 共用）。 */
    private fun convertLinear(value: Double, from: UnitDefinition, to: UnitDefinition): ConvertResult {
        val out = value * from.factor / to.factor
        return ConvertResult.ok(out, from.id, to.id, "$value × (${from.factor} / ${to.factor})")
    }

    /** 量纲概览（`unit_list` 无参时的一级目录）。 */
    fun listDimensions(): List<Map<String, Any?>> = UnitRegistry.dimensions.map { d ->
        val base = UnitRegistry.baseOf(d)
        mapOf<String, Any?>(
            "dimension" to d,
            "baseUnit" to (base?.id ?: d),
            "unitCount" to UnitRegistry.unitsOf(d).size,
        )
    }

    /** 单位明细（`unit_list` 带 `dimension`/`search` 时的展开层；不带 dimension 铺开全部）。 */
    fun listUnits(dimension: String? = null, search: String? = null): List<Map<String, Any?>> {
        val units = if (dimension != null) UnitRegistry.unitsOf(dimension) else UnitRegistry.allUnits
        val q = search?.trim()?.lowercase()
        if (q.isNullOrEmpty()) {
            return units.map { it.toJson() }
        }
        return units
            .filter { u ->
                u.id.lowercase().contains(q) || u.name.contains(q) ||
                    u.aliases.any { a -> a.lowercase().contains(q) }
            }
            .map { it.toJson() }
    }
}

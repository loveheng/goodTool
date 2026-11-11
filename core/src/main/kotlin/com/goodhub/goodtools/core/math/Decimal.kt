package com.goodhub.goodtools.core.math

import java.math.BigDecimal
import java.math.RoundingMode

/** 精确十进制数（Dart `decimal` 包移植），底层 [java.math.BigDecimal]。
 *
 *  表达式主链路用 Decimal 保证 `0.1 + 0.2 == 0.3` 精确，避免 double 噪声。
 *  对齐 `decimal` 包关键语义：
 *  - 四则 / 取整 / 绝对值 / 比较为精确十进制运算；
 *  - 除法：结果终止即精确，非终止（如 1/3）限 [NON_TERMINATING_SCALE] 位
 *    （对应 `toDecimal(scaleOnInfinitePrecision: 30)`）。
 */
class Decimal(val bd: BigDecimal) : Comparable<Decimal> {

    companion object {
        /** 非终止除法的精度上限（对齐 Dart `scaleOnInfinitePrecision: 30`）。 */
        const val NON_TERMINATING_SCALE = 30

        val zero = Decimal(BigDecimal.ZERO)

        fun fromInt(i: Int): Decimal = Decimal(BigDecimal.valueOf(i.toLong()))
        fun fromInt(i: Long): Decimal = Decimal(BigDecimal.valueOf(i))

        fun parse(s: String): Decimal =
            try {
                Decimal(BigDecimal(s.trim()))
            } catch (e: NumberFormatException) {
                throw IllegalArgumentException("无法解析 Decimal: $s", e)
            }

        fun tryParse(s: String): Decimal? =
            try {
                Decimal(BigDecimal(s.trim()))
            } catch (e: NumberFormatException) {
                null
            }
    }

    // —— 四则（精确）——
    operator fun plus(o: Decimal): Decimal = Decimal(bd.add(o.bd))
    operator fun minus(o: Decimal): Decimal = Decimal(bd.subtract(o.bd))
    operator fun times(o: Decimal): Decimal = Decimal(bd.multiply(o.bd))
    operator fun unaryMinus(): Decimal = Decimal(bd.negate())

    /** 除法：终止即精确；非终止限 [NON_TERMINATING_SCALE] 位。 */
    operator fun div(o: Decimal): Decimal {
        require(o.bd.signum() != 0) { "除数为 0" }
        return try {
            Decimal(bd.divide(o.bd))
        } catch (e: ArithmeticException) {
            Decimal(bd.divide(o.bd, NON_TERMINATING_SCALE, RoundingMode.HALF_UP))
        }
    }

    /** 取模（`mod(a,b)` 的 `%`）：截断向零余数，符号随被除数。 */
    operator fun rem(o: Decimal): Decimal {
        require(o.bd.signum() != 0) { "mod 除数为 0" }
        return Decimal(bd.remainder(o.bd))
    }

    // —— 比较（Comparable 派生 < > <= >=）——
    override fun compareTo(other: Decimal): Int = bd.compareTo(other.bd)
    override fun equals(other: Any?): Boolean = other is Decimal && bd.compareTo(other.bd) == 0
    override fun hashCode(): Int = bd.stripTrailingZeros().hashCode()

    // —— 取整 / 绝对值 / 转换 ——
    fun abs(): Decimal = Decimal(bd.abs())
    fun round(): Decimal = Decimal(bd.setScale(0, RoundingMode.HALF_UP))
    fun toInt(): Int = bd.setScale(0, RoundingMode.HALF_UP).intValueExact()
    fun toDouble(): Double = bd.toDouble()

    /** 限 [scale] 位小数（超出四舍五入，不超则原样）。对齐 `toDecimal(scaleOnInfinitePrecision:)`。 */
    fun toDecimal(scale: Int = 20): Decimal =
        if (bd.scale() > scale) Decimal(bd.setScale(scale, RoundingMode.HALF_UP)) else this

    /** 非负整数幂（`formatDecimal` 的 `10.pow(scale)`）。 */
    fun pow(n: Int): Decimal {
        require(n >= 0) { "pow 指数须非负" }
        return Decimal(bd.pow(n))
    }

    override fun toString(): String = bd.toString()
}

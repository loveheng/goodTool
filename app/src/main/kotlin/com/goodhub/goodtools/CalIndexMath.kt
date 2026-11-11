// 日历三级无限滚动索引数学：月/年/年份块三档的扁平索引换算与落定判定。
// 纯 JVM 可测（CalIndexMathTest），零 Compose/平台依赖。
package com.goodhub.goodtools

import java.time.LocalDate

object CalIndexMath {

    /** 索引空间：今天月居中，前后各 [SPAN_YEARS] 年（±100 年，实际触界可忽略）。 */
    const val SPAN_YEARS = 100

    /** 月条带列表长度（±100 年 → 12×201 个月槽位）。 */
    const val MONTH_ITEM_COUNT = 12 * (2 * SPAN_YEARS + 1)

    /** 扁平月索引：year*12 + (month-1)（month ∈ 1..12）。 */
    fun flatMonth(year: Int, month: Int): Int = year * 12 + (month - 1)

    fun yearOf(flat: Int): Int = Math.floorDiv(flat, 12)

    fun monthOf(flat: Int): Int = Math.floorMod(flat, 12) + 1

    /** 列表基槽：today 前 [SPAN_YEARS] 年的 1 月。 */
    fun baseFlat(today: LocalDate): Int = flatMonth(today.year - SPAN_YEARS, 1)

    /** 今天的列表槽位（LazyColumn initialFirstVisibleItemIndex）。 */
    fun centerItem(today: LocalDate): Int = flatMonth(today.year, today.monthValue) - baseFlat(today)

    /** 列表槽位 → 年月。 */
    fun yearMonthOfItem(itemIndex: Int, today: LocalDate): Pair<Int, Int> {
        val flat = baseFlat(today) + itemIndex
        return yearOf(flat) to monthOf(flat)
    }

    /** 落定判定：首可见格越过半页（fraction > 0.5）即落定下一格（对齐 Dart「跨过半页松手」口径）。 */
    fun settleShift(fraction: Double): Int = if (fraction > 0.5) 1 else 0

    /** 年份块档：一块 [BLOCK_YEARS] 年。 */
    const val BLOCK_YEARS = 12

    /** 年份块列表长度（覆盖 ±[SPAN_YEARS] 年 → 2×SPAN/12+1 块，向上取整）。 */
    val YEAR_BLOCK_COUNT = (2 * SPAN_YEARS) / BLOCK_YEARS + 1

    /** 年份块列表基年（首块起始年，取整到块边界）。 */
    fun yearBaseBlock(today: LocalDate): Int = ((today.year - SPAN_YEARS) / BLOCK_YEARS) * BLOCK_YEARS

    /** 块槽位 → 块起始年。 */
    fun blockStartYear(itemIndex: Int, today: LocalDate): Int =
        yearBaseBlock(today) + itemIndex * BLOCK_YEARS

    /** 块内第 r 行第 c 列（r ∈ 0..3, c ∈ 0..2）的年份。 */
    fun blockYearAt(startYear: Int, row: Int, col: Int): Int = startYear + row * 3 + col
}

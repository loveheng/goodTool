// 农历引擎封装（P2-③）：包装 cn.6tail:lunar（6tail 官方 Java 移植，与仓内 Dart 包
// package:lunar 1.7.8 同作者同版本，1900–2100 公农历双向确定性换算 + 二十四节气），
// 落实 calendar.md「农历与节气内核」与「农历与纪念日引擎（Lunar Engine）」节契约。
//
// 纯 JVM；**F1 纯函数纪律**：无 now()，全部输入显式注入。
//
// 关键库约定（读包源码钉死，勿凭记忆改）：
// - 闰月用**负月份数**表达（`Lunar.fromYmd(y, -6, d)` = 闰六月初六）；
// - `getMonthInChinese()` 返回 '正'/'二'/'八'（闰月带 '闰' 前缀，如 '闰六'），
//   **不带 '月' 字**；`getDayInChinese()` 返回 '初一'/'十五'；
// - `getJieQi()` 仅当天恰为节气日才返回节气名，否则空串；
// - `Lunar.fromYmd` 对非法农历日**抛异常**，必须 catch 转 [LunarMathException]。
package com.goodhub.goodtools.core.calendar

import com.nlf.calendar.Lunar
import com.nlf.calendar.LunarYear
import com.nlf.calendar.Solar
import java.time.LocalDate

/** 农历换算失败信号（由工具层转 INVALID_ARGUMENT，不把库异常漏给 Agent）。 */
class LunarMathException(message: String) : Exception(message)

/** 农历描述信息（角标 / 回显用）。 */
data class LunarInfo(
    val lunarYear: Int,
    /** 正数 = 平月，负数 = 闰月（库约定）。 */
    val lunarMonth: Int,
    val lunarDay: Int,
    val isLeapMonth: Boolean,
    /** '正' / '二' / '闰六'（不带 '月' 字）。 */
    val monthText: String,
    /** '初一' / '十五'。 */
    val dayText: String,
    /** 角标惯例：初一显示月名（'八月'），其余显示日（'十五'）。 */
    val label: String,
    /** 当天节气名（非节气日为空串）。 */
    val solarTerm: String,
) {
    /** 全称，如 '2026年八月十五'（闰月 '2025年闰六月初五'）。 */
    val fullText: String
        get() = "${lunarYear}年${if (isLeapMonth) "闰" else ""}${monthText}月${dayText}"
}

/** 农历日期成分（平月/闰月）。 */
data class LunarDateRef(
    val y: Int,
    val m: Int,
    val d: Int,
    val leap: Boolean,
)

/** 农历推演工具集。 */
object LunarMath {
    /**
     * 公历日 → 农历描述（含当天节气）。
     *
     * [solar] 传日期成分即可（本库按年月日换算，与时区无关）。
     */
    fun describe(solar: LocalDate): LunarInfo {
        val lunar = Solar.fromYmd(solar.year, solar.monthValue, solar.dayOfMonth).lunar
        val m = lunar.month
        val isLeap = m < 0
        val monthText = lunar.monthInChinese // '八' / '闰六'
        val dayText = lunar.dayInChinese // '十五'
        val solarTerm = lunar.jieQi // 非节气日为 ''
        val label = if (lunar.day == 1) "${monthText}月" else dayText
        return LunarInfo(
            lunarYear = lunar.year,
            lunarMonth = m,
            lunarDay = lunar.day,
            isLeapMonth = isLeap,
            monthText = monthText,
            dayText = dayText,
            label = label,
            solarTerm = solarTerm,
        )
    }

    /** 当天节气名（非节气日返回空串）。 */
    fun solarTermOf(solar: LocalDate): String = describe(solar).solarTerm

    /**
     * 指定公历年的农历月份是否存在闰月；返回闰月号（无闰月返回 0）。
     * 超出 1900–2100 抛 [LunarMathException]。
     */
    fun leapMonthOf(lunarYear: Int): Int = try {
        LunarYear.fromYear(lunarYear).leapMonth
    } catch (e: Exception) {
        throw LunarMathException("农历年 $lunarYear 超出可换算范围（1900–2100）")
    }

    /**
     * 农历 → 公历。月日为农历成分；[isLeapMonth] 指定闰月。
     *
     * 非法农历日（如该年无闰五月、腊月只有 29 天却传 30）抛
     * [LunarMathException]——**不 clamp 不伪造**（与 ICS「无 31 日不触发」同一纪律）。
     */
    fun lunarToSolar(
        lunarYear: Int,
        lunarMonth: Int,
        lunarDay: Int,
        isLeapMonth: Boolean = false,
    ): LocalDate {
        if (lunarMonth < 1 || lunarMonth > 12) {
            throw LunarMathException("农历月须为 1~12：$lunarMonth")
        }
        if (lunarDay < 1 || lunarDay > 30) {
            throw LunarMathException("农历日须为 1~30：$lunarDay")
        }
        return try {
            val solar = Lunar.fromYmd(
                lunarYear,
                if (isLeapMonth) -lunarMonth else lunarMonth,
                lunarDay,
            ).solar
            LocalDate.of(solar.year, solar.month, solar.day)
        } catch (e: Exception) {
            throw LunarMathException(
                "农历 $lunarYear 年${if (isLeapMonth) "闰" else ""}$lunarMonth 月 $lunarDay 日" +
                    "不存在或超出可换算范围（1900–2100）",
            )
        }
    }

    /** 公历 → 农历（完整往返用；[describe] 已覆盖角标场景）。 */
    fun toLunar(solar: LocalDate): LunarDateRef {
        val lunar = Solar.fromYmd(solar.year, solar.monthValue, solar.dayOfMonth).lunar
        val m = lunar.month
        return LunarDateRef(
            y = lunar.year,
            m = kotlin.math.abs(m),
            d = lunar.day,
            leap = m < 0,
        )
    }

    /**
     * 指定农历年的二十四节气表：节气名 → 公历日。
     *
     * 库的跨农历年表头 key 为拼音（JIE_QI_IN_USE 首尾 7 项，源码钉死），
     * 统一归一为中文，调用方按中文名查。
     */
    fun jieQiTableOfYear(year: Int): Map<String, LocalDate> = try {
        val table = Lunar.fromYmd(year, 1, 1).jieQiTable
        table.entries.associate { (k, v) -> normalizeJieQiKey(k) to LocalDate.of(v.year, v.month, v.day) }
    } catch (e: Exception) {
        throw LunarMathException("年份 $year 超出节气表范围（1900–2100）")
    }

    private fun normalizeJieQiKey(k: String): String = when (k) {
        "DA_XUE" -> "大雪"
        "DONG_ZHI" -> "冬至"
        "XIAO_HAN" -> "小寒"
        "DA_HAN" -> "大寒"
        "LI_CHUN" -> "立春"
        "YU_SHUI" -> "雨水"
        "JING_ZHE" -> "惊蛰"
        else -> k
    }
}

// 中国法定节假日与调休补班表（P2-①：F3 版本化表 + OTA 静态 JSON 热更入口）。
//
// **数据来源**：国务院办公厅《关于 2026 年部分节假日安排的通知》（2025-11-04 新华社
// 受权发布，人民网 / 央广网 / 央视网 / 中国新闻网多方转载一致）。原文口径：
//   元旦  1/1(四)–1/3(六) 放假调休 3 天，1/4(日) 上班
//   春节  2/15(日)–2/23(一) 放假调休 9 天，2/14(六)、2/28(六) 上班
//   清明  4/4(六)–4/6(一) 放假 3 天（无调休）
//   劳动  5/1(五)–5/5(二) 放假调休 5 天，5/9(六) 上班
//   端午  6/19(五)–6/21(日) 放假 3 天（无调休）
//   中秋  9/25(五)–9/27(日) 放假 3 天（无调休）
//   国庆  10/1(四)–10/7(三) 放假调休 7 天，9/20(日)、10/10(六) 上班
// **纪律**：天数与日期**逐字照录**，不做估算；2027 年安排待官方发布后追加
// （新增时 bump 版本号，不原地改已发布年份的数据，保证历史判断可重放）。
package com.goodhub.goodtools.core.calendar

import java.time.LocalDate

/** 内置表版本号（数据源年份 + 修订号；出参 `holidayTableVersion` 回写该值）。 */
const val CN_HOLIDAY_TABLE_VERSION: String = "cn-2026.1"

/**
 * 法定节假日表（内置 + OTA 同构）。
 *
 * 日期逐字照录官方通知（2026 年度，[CN_HOLIDAY_TABLE_VERSION]）。
 */
class CnHolidayProvider(
    override val version: String,
    private val entries: List<HolidayEntry>,
) : HolidayProvider {

    override fun between(startDate: String, endDate: String): List<HolidayEntry> =
        entries.filter { it.date >= startDate && it.date <= endDate }

    companion object {
        /** 内置表（2026 年度）。日期逐字照录官方通知。 */
        val cnHolidayBundled = CnHolidayProvider(
            CN_HOLIDAY_TABLE_VERSION,
            listOf(
                // ---- 元旦（3 天）+ 1/4 补班
                HolidayEntry("2026-01-01", "元旦", "holiday"),
                HolidayEntry("2026-01-02", "元旦", "holiday"),
                HolidayEntry("2026-01-03", "元旦", "holiday"),
                HolidayEntry("2026-01-04", "元旦调休", "workday"),
                // ---- 春节（9 天）+ 2/14、2/28 补班
                HolidayEntry("2026-02-14", "春节调休", "workday"),
                HolidayEntry("2026-02-15", "春节", "holiday"),
                HolidayEntry("2026-02-16", "春节", "holiday"),
                HolidayEntry("2026-02-17", "春节", "holiday"),
                HolidayEntry("2026-02-18", "春节", "holiday"),
                HolidayEntry("2026-02-19", "春节", "holiday"),
                HolidayEntry("2026-02-20", "春节", "holiday"),
                HolidayEntry("2026-02-21", "春节", "holiday"),
                HolidayEntry("2026-02-22", "春节", "holiday"),
                HolidayEntry("2026-02-23", "春节", "holiday"),
                HolidayEntry("2026-02-28", "春节调休", "workday"),
                // ---- 清明（3 天，无调休）
                HolidayEntry("2026-04-04", "清明节", "holiday"),
                HolidayEntry("2026-04-05", "清明节", "holiday"),
                HolidayEntry("2026-04-06", "清明节", "holiday"),
                // ---- 劳动节（5 天）+ 5/9 补班
                HolidayEntry("2026-05-01", "劳动节", "holiday"),
                HolidayEntry("2026-05-02", "劳动节", "holiday"),
                HolidayEntry("2026-05-03", "劳动节", "holiday"),
                HolidayEntry("2026-05-04", "劳动节", "holiday"),
                HolidayEntry("2026-05-05", "劳动节", "holiday"),
                HolidayEntry("2026-05-09", "劳动节调休", "workday"),
                // ---- 端午（3 天，无调休）
                HolidayEntry("2026-06-19", "端午节", "holiday"),
                HolidayEntry("2026-06-20", "端午节", "holiday"),
                HolidayEntry("2026-06-21", "端午节", "holiday"),
                // ---- 中秋（3 天，无调休）
                HolidayEntry("2026-09-25", "中秋节", "holiday"),
                HolidayEntry("2026-09-26", "中秋节", "holiday"),
                HolidayEntry("2026-09-27", "中秋节", "holiday"),
                // ---- 国庆（7 天）+ 9/20、10/10 补班
                HolidayEntry("2026-09-20", "国庆调休", "workday"),
                HolidayEntry("2026-10-01", "国庆节", "holiday"),
                HolidayEntry("2026-10-02", "国庆节", "holiday"),
                HolidayEntry("2026-10-03", "国庆节", "holiday"),
                HolidayEntry("2026-10-04", "国庆节", "holiday"),
                HolidayEntry("2026-10-05", "国庆节", "holiday"),
                HolidayEntry("2026-10-06", "国庆节", "holiday"),
                HolidayEntry("2026-10-07", "国庆节", "holiday"),
                HolidayEntry("2026-10-10", "国庆调休", "workday"),
            ),
        )

        /**
         * OTA 静态 JSON 解析（F3：本地 bundle + 静态 JSON 热更同构）。
         *
         * 预期形状：
         * ```json
         * {"version":"cn-2026.2","ranges":[{"start":"2026-01-01","days":3,"name":"元旦"}],
         *  "workdays":[{"date":"2026-01-04","name":"元旦调休"}]}
         * ```
         * `ranges` 为「连续放假区间」（含被吞掉的周末），展开为逐日 `holiday` 条目；
         * `workdays` 为调休补班（`workday` 类型）。格式不符抛 [IllegalArgumentException]
         * （Dart 原实现抛 FormatException，Kotlin 惯用等价物）。
         */
        @Suppress("UNCHECKED_CAST")
        fun fromJson(json: Map<String, Any?>): CnHolidayProvider {
            val version = json["version"]
            if (version !is String || version.isBlank()) {
                throw IllegalArgumentException("节假日表缺少 version 字段")
            }
            val rawRanges = json["ranges"]
            if (rawRanges !is List<*>) {
                throw IllegalArgumentException("节假日表缺少 ranges 数组")
            }
            val rawWorkdays = json["workdays"] ?: emptyList<Any?>()
            if (rawWorkdays !is List<*>) {
                throw IllegalArgumentException("节假日表 workdays 须为数组")
            }

            val entries = mutableListOf<HolidayEntry>()
            for (raw in rawRanges) {
                val r = raw as? Map<*, *> ?: throw IllegalArgumentException("ranges 元素须为对象")
                val start = r["start"]
                val days = r["days"]
                val name = r["name"]
                if (start !is String || days !is Int || days <= 0 || days > 16 || name !is String) {
                    throw IllegalArgumentException("ranges 元素字段非法（须含 start/days/name）")
                }
                val startAt = try {
                    LocalDate.parse("$start")
                } catch (e: Exception) {
                    throw IllegalArgumentException("ranges.start 不是合法日期：$start")
                }
                for (i in 0 until days) {
                    entries.add(
                        HolidayEntry(DateMath.fmt(startAt.plusDays(i.toLong())), name, "holiday"),
                    )
                }
            }
            for (raw in rawWorkdays) {
                val r = raw as? Map<*, *> ?: throw IllegalArgumentException("workdays 元素须为对象")
                val date = r["date"]
                val name = r["name"]
                if (date !is String || name !is String) {
                    throw IllegalArgumentException("workdays 元素须含 date/name")
                }
                entries.add(HolidayEntry(date, name, "workday"))
            }
            entries.sortBy { it.date }
            return CnHolidayProvider(version.trim(), entries)
        }
    }
}

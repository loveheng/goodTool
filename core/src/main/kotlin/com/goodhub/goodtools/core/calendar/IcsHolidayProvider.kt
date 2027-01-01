// ICS 驱动的节假日来源（替代内置写死表）：从用户订阅的 ICS 事件生成 HolidayEntry，
// 注入到日历 UI 与 system_pim 命令面（节假日 / 调休工作日推算）。
// 移植自 lib/tools/calendar/ics_holiday_provider.dart（模块 #4 移交件）。
//
// 设计要点（对应日历改造决策）：
// - 「去写死」：不再默认依赖内置 2026 表；节假日数据完全来自用户订阅的在线 ICS——
//   未订阅任何含节假日 / 调休标记的源时回落空表（workdays 仅跳过周末，
//   绝不编造官方放假 / 补班判断）。
// - 「按内容渲染，不做源特判」：扫描**所有订阅 ICS**（不含系统日历），逐事件按标题
//   分类——含 [workdayHints]（『调休』/『补班』/『班』）判为调休补班（workday），
//   含 [holidayHints]（『假期』/『休』/『放假』/『法定』）判为法定假（holiday），
//   两者都不含的事件不当作节假日标记（避免把普通日程 / 节气 / 赛事误染）。
//   **只看 SUMMARY（标题），不扫 DESCRIPTION**：YangH9 风格 ICS 的假期事件描述里
//   会列补班安排（含『班』），纳入描述会把整个假期误判为 workday。
//
// [between] 由内存缓存支撑；缓存经 [warm] 预热。[between] 在未预热区间返回空
// （fail-closed，不返回陈旧 / 编造条目）。
package com.goodhub.goodtools.core.calendar

import java.time.Instant
import java.time.LocalDate

/** ICS 驱动的节假日 / 调休来源：从订阅 ICS 事件生成 [HolidayEntry]。 */
class IcsHolidayProvider(
    private val feeds: CalendarFeedProvider,
    /** 标题含这些串之一即判定为调休补班（workday）。 */
    private val workdayHints: Set<String> =
        setOf("调休", "补班", "班", "串休", "倒休", "换休", "上班"),
    /** 标题含这些串之一即判定为法定假（holiday）；两者都不含的事件不当作节假日标记。 */
    private val holidayHints: Set<String> =
        setOf("假期", "休", "放假", "法定", "节假日"),
) : HolidayProvider {

    private val byDate = HashMap<String, HolidayEntry>()

    private var warmStart: LocalDate? = null

    private var versionValue: String = "ics-holiday:unwarmed"

    override val version: String
        get() = versionValue

    /**
     * 预热：扫描 [from, to] 区间内**所有订阅 ICS**（不含系统日历）的事件，
     * 按标题内容分类为法定假 / 调休补班，建立按日缓存。
     *
     * 缺省窗口 = 当前年前后各 2 年。C1 约束：源层 `query` 跨度上限 90 天，
     * 故内部按 ≤90 天切片查询。
     *
     * 源不可用 / 无命中节假日标记时**不抛**：记 [DEGRADE] 日志并保留空表
     * （fail-closed，不编造放假 / 补班判断）。
     */
    fun warm(from: LocalDate? = null, to: LocalDate? = null) {
        // 运行时源预热窗口中心；此处 now() 属 I/O 适配层，非 F1 纯计算纪律范围。
        val y = LocalDate.now().year
        val start = from ?: LocalDate.of(y - 2, 1, 1)
        val end = to ?: LocalDate.of(y + 2, 12, 31)

        try {
            // 切片查询（C1：单段 ≤90 天）；feedIds 不传 = 所有订阅 ICS，
            // includeSystem = false 排除系统日历（其普通日程不当作节假日标记）。
            var cursor = start
            while (!cursor.isAfter(end)) {
                val segEnd = cursor.plusDays(89)
                val sliceEnd = if (segEnd.isAfter(end)) end else segEnd
                val result = feeds.query(
                    rangeStart = DateMath.fmt(cursor),
                    rangeEnd = DateMath.fmt(sliceEnd),
                    includeSystem = false,
                )
                for (e in result.events) {
                    val key = if (e.start.length >= 10) e.start.substring(0, 10) else e.start
                    // 仅按 SUMMARY（标题）分类，**不**扫描 DESCRIPTION（见文件头）。
                    val text = e.title
                    val isWork = workdayHints.any { text.contains(it) }
                    val isHoliday = !isWork && holidayHints.any { text.contains(it) }
                    // 两者都不含 → 非节假日事件，跳过（不误染普通日程 / 节气 / 赛事）。
                    if (!isWork && !isHoliday) continue
                    byDate[key] = HolidayEntry(
                        date = key,
                        name = e.title,
                        type = if (isWork) "workday" else "holiday",
                        description = e.description,
                    )
                }
                cursor = sliceEnd.plusDays(1)
            }
            warmStart = start
            versionValue = if (byDate.isEmpty()) {
                "ics-holiday:none"
            } else {
                "ics-holiday:${Instant.now()}"
            }
        } catch (e: CalendarFeedException) {
            // DEGRADE: [2026-11-10] 节假日源不可用 → 空表 fallback（不编造），记日志不静默。
            versionValue = "ics-holiday:error"
            System.err.println("[DEGRADE] IcsHolidayProvider.warm 源不可用：${e.code} ${e.message}")
        } catch (e: Exception) {
            // DEGRADE: [2026-11-10] 同上。
            versionValue = "ics-holiday:error"
            System.err.println("[DEGRADE] IcsHolidayProvider.warm 失败：$e")
        }
    }

    override fun between(startDate: String, endDate: String): List<HolidayEntry> {
        if (warmStart == null) {
            // 尚未预热——返回空，不编造（调用方应已触发 warm）。
            return emptyList()
        }
        return byDate.entries
            .filter { it.key >= startDate && it.key <= endDate }
            .map { it.value }
    }
}

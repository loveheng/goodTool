// 日历能力内核类型（移植自 lib/mcp/calendar_provider.dart 纯数据子集）。
//
// 内核只依赖抽象接口（HolidayProvider 等），不碰 I/O；具体实现（ICS 拉取、
// 系统日历、标记持久化）由上层注入（原架构 R4 无头约束的 Kotlin 延续）。
package com.goodhub.goodtools.core.calendar

/**
 * 节假日与调休条目（F3：版本化表，含 OTA 热更）。
 *
 * [type]：`holiday` = 法定节假日（含被放假吞掉的周末）；`workday` = 调休补班
 * （原本是周末但因调休而上班，工作日判定优先级最高）。
 *
 * [description]：ICS 事件的补充说明（DESCRIPTION）；普通表条目为 null。
 */
data class HolidayEntry(
    val date: String,
    val name: String,
    val type: String,
    val description: String? = null,
)

/**
 * 节假日表端口：版本化 + 可覆写（测试确定性）+ 支持 OTA 热更。
 */
interface HolidayProvider {
    /** 表版本号（出参回写，使调用方可知当前判断依据）。 */
    val version: String

    /** 区间内的节假日与调休条目（起止含，`YYYY-MM-DD`）。 */
    fun between(startDate: String, endDate: String): List<HolidayEntry>
}

/**
 * 缺省空表：不编造官方数据——国务院年度安排须以官方公布为准，
 * 凭记忆填充会造成错误的「今天放假/补班」判断（比不判断更糟）。
 */
class EmptyHolidayProvider : HolidayProvider {
    override val version: String get() = "empty-0"
    override fun between(startDate: String, endDate: String): List<HolidayEntry> = emptyList()
}

/**
 * 重要事件标记（Markers：一等公民，存于用户私有 store，不依赖系统日历）。
 *
 * [originalDate]：真实起始日期 `YYYY-MM-DD`（公历）或农历同格式（[isLunar] 为 true，
 * 闰月格式 `YYYY-闰M-DD`）。
 *
 * [category]：`birthday` | `anniversary` | `milestone`。
 * [leapPolicy]：`ignoreLeap` | `strictLeap` | `followRegular`（农历闰月三策略）。
 */
data class CalendarMarker(
    val id: String,
    val title: String,
    val originalDate: String,
    val baseYear: Int,
    val category: String,
    val isAnnual: Boolean = true,
    val isLunar: Boolean = false,
    val leapPolicy: String = "ignoreLeap",
) {
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "title" to title,
        "originalDate" to originalDate,
        "baseYear" to baseYear,
        "category" to category,
        "isAnnual" to isAnnual,
        "isLunar" to isLunar,
        "leapPolicy" to leapPolicy,
    )
}

/** 标记存储端口（用户私有 store；**写必经 CommandGateway**，本端口只读）。 */
interface CalendarMarkerStore {
    fun list(rangeStart: String, rangeEnd: String, category: String? = null): List<CalendarMarker>
}

/** 标记**写**端口：只给命令 Actor（service 层）用——工具层/子操作不得持有，
 *  否则写路径绕过 CommandGateway（R1 / G3）。
 */
interface CalendarMarkerWriter {
    /** 新增标记，返回 `markerId`。
     *
     * [baseYear] 缺省时从 [originalDate] 的完整年份派生；仅当传入无年份格式
     * （`MM-DD`）时调用方必须显式提供（calendar.md「originalDate 为年份单一真相源」）。
     */
    fun addMarker(
        originalDate: String,
        title: String,
        category: String,
        baseYear: Int? = null,
        isAnnual: Boolean = true,
        isLunar: Boolean = false,
        leapPolicy: String = "ignoreLeap",
    ): String

    /** 删除标记；返回是否确实删除（幂等语义由调用方决定）。 */
    fun deleteMarker(markerId: String): Boolean
}

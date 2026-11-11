// 组合节假日源：ICS 订阅命中优先，无命中回落内置离线表。
// 收敛双实例口径差异（域内待办 2026-11-10）：月格 CalendarPort 与 MCP 工具面
// system_pim 消费同一实例——订阅命中取 ICS 内容（含调休补班），未命中日期
// 回落内置表保证离线角标不丢；两源都无条目返回空（fail-closed，不编造）。
package com.goodhub.goodtools.core.calendar

/** 主源优先、回落源兜底的节假日表：单一实例注入全部消费方。 */
class CompositeHolidayProvider(
    /** 主源：订阅 ICS 驱动（内容渲染，按标题分类）。 */
    private val primary: HolidayProvider,
    /** 回落源：内置离线表（如 CnHolidayProvider.cnHolidayBundled）。 */
    private val fallback: HolidayProvider,
) : HolidayProvider {

    override val version: String
        get() = "composite:${primary.version}+${fallback.version}"

    override fun between(startDate: String, endDate: String): List<HolidayEntry> {
        val fromPrimary = primary.between(startDate, endDate)
        if (fromPrimary.isNotEmpty()) return fromPrimary
        return fallback.between(startDate, endDate)
    }
}

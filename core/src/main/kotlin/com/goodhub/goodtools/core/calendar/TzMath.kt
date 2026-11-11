// 时区投影内核（P2-②）：替代 Dart 侧 package:timezone，落实 calendar.md 时区治理
// B3（ISO 8601 带显式 offset）/ B4（DST 由 tz 数据库判定）/ B5（bundled tz 数据库）。
// 移植自 lib/tools/calendar/tz_math.dart。
//
// **B5 口径变化**：JDK 自带 IANA tz 数据库（零依赖，等价 bundled latest.tzf）；
// 时区名解析 / DST 判定 / 偏移全部走 java.time，纯 JVM 可测。
//
// **F1 纯函数纪律**：无 now()，全部输入显式注入，同输入恒同输出。
//
// 踩坑先例（P2-④ devlog）：ICS 时间解析禁用「按本机时区解析再 toUtc」——本文件
// 仅在**输入串自带 Z / offset** 时才按声明偏移转 Instant（不引入 JVM 默认时区）；
// 无时区信息的墙钟一律按 [fromZone] 的墙钟构造 `ZonedDateTime`，绝不落进本机时区。
package com.goodhub.goodtools.core.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.ZoneOffset
import java.util.Locale

/** 时区解析失败信号（由工具层转 INVALID_ARGUMENT，不把库异常漏给 Agent）。 */
class TzMathException(message: String) : Exception(message)

/** 时区投影结果（B3/B4/B5 出参，`calendar_tz_convert` 契约）。 */
data class TzProjection(
    /** ISO 8601 带显式 offset（秒级精度）。 */
    val target: String,
    /** `±HH:MM`。 */
    val offset: String,
    val offsetMinutes: Int,
    /** 如 `CST` / `EDT`（该瞬间真实时区段缩写，DST 敏感）。 */
    val abbreviation: String,
    /** 由 tz 数据库在该瞬间的真实时区段判定（B4）。 */
    val dstActive: Boolean,
    val timezone: String,
)

/** 时区推演工具集。 */
object TzMath {
    private val explicitTzRe = Regex("(?:Z|[+-]\\d{2}:?\\d{2})$", RegexOption.IGNORE_CASE)
    private val pureDateRe = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    /** IANA 时区名 → ZoneId；非法名抛 [TzMathException]（不静默回退 UTC）。 */
    fun resolveLocation(name: String): ZoneId = try {
        ZoneId.of(name)
    } catch (e: Exception) {
        throw TzMathException("非合法 IANA 时区名：$name")
    }

    /**
     * 解析 `datetime` 入参为确定时刻：
     *
     * - 串尾带 `Z` / `±HH[:MM]` → 已声明时区信息，按声明偏移转 UTC 时刻
     *   （不引入 JVM 默认时区，见文件头踩坑说明）；
     * - 纯墙钟（无时区信息）→ 按 [fromZone] 的墙钟构造 `ZonedDateTime`（B2/B3：
     *   浮动时间按生效时区解释）；
     * - 纯日期 `YYYY-MM-DD` → fromZone 当日 00:00。
     *
     * 非法串抛 [TzMathException]。
     */
    fun parseInput(raw: String?, fromZone: ZoneId): Instant {
        if (raw == null || raw.isBlank()) {
            throw TzMathException("缺少 datetime（ISO 8601，如 2026-10-20T14:30:00）")
        }
        val s = raw.trim()
        return if (explicitTzRe.containsMatchIn(s)) {
            try {
                OffsetDateTime.parse(s).toInstant()
            } catch (e: Exception) {
                throw TzMathException("datetime 无法解析为 ISO 8601：$s")
            }
        } else {
            val ldt: LocalDateTime = try {
                if (pureDateRe.matches(s)) LocalDate.parse(s).atStartOfDay()
                else LocalDateTime.parse(s)
            } catch (e: Exception) {
                throw TzMathException("datetime 无法解析为 ISO 8601：$s")
            }
            ZonedDateTime.of(ldt, fromZone).toInstant()
        }
    }

    /** 把时刻投影到 [toZone]，产出 B3/B4/B5 出参（`calendar_tz_convert` 契约）。 */
    fun project(instant: Instant, toZone: ZoneId): TzProjection {
        val projected = ZonedDateTime.ofInstant(instant, toZone)
        val offset = projected.offset
        val dstActive = toZone.rules.isDaylightSavings(instant)
        // java.time 无「该瞬间缩写」API：走 java.util.TimeZone 的 DST 敏感显示名
        //（America/New_York 夏季 = EDT / 冬季 = EST，与 tz 库缩写口径一致）。
        val utilTz = java.util.TimeZone.getTimeZone(toZone.id)
        val abbreviation = utilTz.getDisplayName(dstActive, java.util.TimeZone.SHORT, Locale.ENGLISH)
        return TzProjection(
            target = fmtIso(projected),
            offset = fmtOffset(offset),
            offsetMinutes = offset.totalSeconds / 60,
            abbreviation = abbreviation,
            dstActive = dstActive,
            timezone = toZone.id,
        )
    }

    /** [ZoneOffset] → `±HH:MM`。 */
    fun fmtOffset(offset: ZoneOffset): String {
        val sign = if (offset.totalSeconds < 0) "-" else "+"
        val absSeconds = kotlin.math.abs(offset.totalSeconds)
        val hours = absSeconds / 3600
        val minutes = absSeconds / 60 % 60
        return String.format("%s%02d:%02d", sign, hours, minutes)
    }

    /** `ZonedDateTime` → `YYYY-MM-DDTHH:mm:ss±HH:MM`（B3 显式 offset，秒级精度）。 */
    fun fmtIso(d: ZonedDateTime): String =
        String.format(
            "%04d-%02d-%02dT%02d:%02d:%02d",
            d.year, d.monthValue, d.dayOfMonth, d.hour, d.minute, d.second,
        ) + fmtOffset(d.offset)
}

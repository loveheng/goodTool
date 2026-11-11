// P2-① 节假日表测试（移植自 test/holiday_table_test.dart
// 「内置表逐字对账」+「工作日判定优先级」+「OTA 静态 JSON 解析」组；
// 端到端组经 system_pim 工具面，随模块 #8 移植）。
//
// 内置表逐字对账国务院办公厅 2026 年通知（口径见 HolidayTable.kt 文件头），
// 并覆盖 between 边界、DateMath 的工作日判定优先级（调休补班 > 法定假 > 周末）、
// OTA JSON 解析与坏输入拒绝。
package com.goodhub.goodtools.core.calendar

import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HolidayTableTest {

    private val bundled = CnHolidayProvider.cnHolidayBundled

    // ---------------- 内置表逐字对账（国务院办公厅 2026 年通知） ----------------

    @Test
    fun `版本号与条目数（法定假 33 天 + 调休补班 6 天）`() {
        assertEquals("cn-2026.1", bundled.version)
        val all = bundled.between("2026-01-01", "2026-12-31")
        assertEquals(39, all.size)
        assertEquals(33, all.count { it.type == "holiday" })
        assertEquals(6, all.count { it.type == "workday" })
    }

    @Test
    fun `七个假期区间逐字对账（天数 = 3·9·3·5·3·3·7）`() {
        fun inRange(a: String, b: String) =
            bundled.between(a, b).count { it.type == "holiday" }
        assertEquals(3, inRange("2026-01-01", "2026-01-03")) // 元旦
        assertEquals(9, inRange("2026-02-15", "2026-02-23")) // 春节
        assertEquals(3, inRange("2026-04-04", "2026-04-06")) // 清明
        assertEquals(5, inRange("2026-05-01", "2026-05-05")) // 劳动节
        assertEquals(3, inRange("2026-06-19", "2026-06-21")) // 端午
        assertEquals(3, inRange("2026-09-25", "2026-09-27")) // 中秋
        assertEquals(7, inRange("2026-10-01", "2026-10-07")) // 国庆
    }

    @Test
    fun `六个调休补班日逐字对账`() {
        for (d in listOf(
            "2026-01-04", "2026-02-14", "2026-02-28",
            "2026-05-09", "2026-09-20", "2026-10-10",
        )) {
            assertEquals("workday", bundled.between(d, d).single().type, d)
        }
    }

    @Test
    fun `清明 端午 中秋无调休补班（原文即放假而非放假调休）`() {
        assertTrue(bundled.between("2026-04-01", "2026-04-30").none { it.type == "workday" })
        assertTrue(bundled.between("2026-06-01", "2026-06-30").none { it.type == "workday" })
        assertTrue(
            bundled.between("2026-09-01", "2026-09-30")
                .none { it.type == "workday" && it.date != "2026-09-20" },
        )
    }

    @Test
    fun `between 边界：起止同日 空区间 跨年（2027 表未发布）`() {
        assertEquals(1, bundled.between("2026-10-01", "2026-10-01").size)
        assertTrue(bundled.between("2026-03-01", "2026-03-31").isEmpty())
        assertTrue(bundled.between("2026-12-30", "2027-01-10").isEmpty())
    }

    // ---------------- 工作日判定优先级（调休补班 > 法定假 > 周末） ----------------

    private fun work(date: String) =
        DateMath.isWorkday(DateMath.parseDate(date)!!, bundled)

    @Test
    fun `法定假日 非工作日（含被吞掉的周末）`() {
        assertFalse(work("2026-01-01"))
        assertFalse(work("2026-01-02"))
        assertFalse(work("2026-01-03"))
        assertFalse(work("2026-10-07"))
    }

    @Test
    fun `调休补班 工作日（即便在周末）`() {
        assertTrue(work("2026-01-04")) // 周日上班
        assertTrue(work("2026-02-14")) // 周六上班
        assertTrue(work("2026-02-28")) // 周六上班
        assertTrue(work("2026-05-09")) // 周六上班
        assertTrue(work("2026-09-20")) // 周日上班
        assertTrue(work("2026-10-10")) // 周六上班
    }

    @Test
    fun `普通周末 工作日不受影响`() {
        assertFalse(work("2026-01-11")) // 普通周日
        assertTrue(work("2026-01-05")) // 普通周一
        assertFalse(work("2026-10-11")) // 假后周日
        assertTrue(work("2026-10-08")) // 假后周四
    }

    // ---------------- OTA 静态 JSON 解析（F3：bundle / OTA 同构） ----------------

    @Test
    fun `合法 JSON 按 ranges 展开（跨年）+ workdays 落位`() {
        val p = CnHolidayProvider.fromJson(
            mapOf(
                "version" to "cn-2027.1",
                "ranges" to listOf(
                    mapOf("start" to "2026-12-30", "days" to 4, "name" to "元旦"),
                ),
                "workdays" to listOf(
                    mapOf("date" to "2027-01-09", "name" to "元旦调休"),
                ),
            ),
        )
        assertEquals("cn-2027.1", p.version)
        assertEquals(
            listOf("2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02"),
            p.between("2026-12-30", "2027-01-02").map { it.date },
        )
        assertEquals("workday", p.between("2027-01-09", "2027-01-09").single().type)
    }

    @Test
    fun `条目按日期升序（跨年 ranges 与 workdays 混排）`() {
        val p = CnHolidayProvider.fromJson(
            mapOf(
                "version" to "v",
                "ranges" to listOf(
                    mapOf("start" to "2027-01-01", "days" to 2, "name" to "元旦"),
                ),
                "workdays" to listOf(
                    mapOf("date" to "2026-12-31", "name" to "补"),
                ),
            ),
        )
        assertEquals(
            listOf("2026-12-31", "2027-01-01", "2027-01-02"),
            p.between("2026-01-01", "2027-12-31").map { it.date },
        )
    }

    @Test
    fun `坏输入一律抛 IllegalArgumentException（不静默吞）`() {
        assertThrows(IllegalArgumentException::class.java) {
            CnHolidayProvider.fromJson(mapOf("ranges" to emptyList<Any>()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CnHolidayProvider.fromJson(mapOf("version" to "v", "ranges" to "nope"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CnHolidayProvider.fromJson(
                mapOf(
                    "version" to "v",
                    "ranges" to listOf(
                        mapOf("start" to "not-a-date", "days" to 1, "name" to "x"),
                    ),
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CnHolidayProvider.fromJson(
                mapOf(
                    "version" to "v",
                    "ranges" to listOf(
                        mapOf("start" to "2027-01-01", "days" to 0, "name" to "x"),
                    ),
                ),
            )
        }
    }
}

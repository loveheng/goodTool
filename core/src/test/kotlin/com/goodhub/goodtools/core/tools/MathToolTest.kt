// math_utility 领域网关（S3e）单测（移植自 test/math_tool_test.dart）：
// 双轨出参 + 结构化错误 + 派发门禁。
//
// 覆盖 calc_eval / unit_convert / unit_list / list_stats 四动作，验证 G1 错误前缀
// 注入、G5 宽容解析边界、双轨 numericValue 无损，以及未知 action 的 UNKNOWN_ACTION。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.parseToPlain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MathToolTest {

    private val tool = buildMathTool()

    @Suppress("UNCHECKED_CAST")
    private fun parse(r: SubActionResult): Map<String, Any?> =
        parseToPlain(r.content.first()["text"] as String) as Map<String, Any?>

    private fun run(action: String, params: Map<String, Any?>): Map<String, Any?> =
        parse(tool.call(action, params))

    // ---------------- calc_eval 双轨出参 ----------------

    @Test
    fun `折扣精度精确（2580 乘 0 8 等于 2064）`() {
        val j = run("calc_eval", linkedMapOf("expr" to "2580 * 0.8"))
        assertEquals(true, j["success"])
        assertEquals(2064.0, j["numericValue"])
        assertEquals("2580 * 0.8", j["expression"])
    }

    @Test
    fun `Decimal 主链路（0 1 加 0 2 精确等于 0 3）`() {
        val j = run("calc_eval", linkedMapOf("expr" to "0.1 + 0.2"))
        assertEquals(true, j["success"])
        assertEquals(0.3, j["numericValue"]) // 非 0.30000000000000004
    }

    @Test
    fun `内联 to 换算（320 km 每 h to m 每 s）`() {
        val j = run("calc_eval", linkedMapOf("expr" to "320 km/h to m/s"))
        assertEquals(true, j["success"])
        assertEquals(88.8889, j["numericValue"] as Double, 1e-3)
    }

    @Test
    fun `中文全链路内联换算与 to 等值`() {
        val zh = run("calc_eval", linkedMapOf("expr" to "10 公里 换算 英里"))
        val en = run("calc_eval", linkedMapOf("expr" to "10 km to mi"))
        assertEquals(true, zh["success"])
        assertEquals(en["numericValue"], zh["numericValue"])
    }

    @Test
    fun `precision 控制小数位`() {
        val j = run("calc_eval", linkedMapOf("expr" to "100 / 3", "precision" to 2))
        assertEquals(true, j["success"])
        assertEquals("33.33", j["result"])
    }

    // ---------------- calc_eval 结构化错误（自愈） ----------------

    @Test
    fun `语法错误带 prefix 与 offset`() {
        val j = run("calc_eval", linkedMapOf("expr" to "1 + * 2"))
        assertEquals(false, j["success"])
        @Suppress("UNCHECKED_CAST")
        val err = j["error"] as Map<String, Any?>
        assertTrue(err["code"].toString().startsWith("math_utility.calc_eval:"))
        assertTrue(err["code"].toString().contains("UNEXPECTED_TOKEN"))
        assertTrue(err["offset"] is Long)
    }

    @Test
    fun `缺少必填 expr MISSING_ARGUMENT`() {
        val j = run("calc_eval", linkedMapOf())
        assertEquals(false, j["success"])
        @Suppress("UNCHECKED_CAST")
        val err = j["error"] as Map<String, Any?>
        assertTrue(err["code"].toString().contains("MISSING_ARGUMENT"))
    }

    // ---------------- unit_convert 双轨出参 ----------------

    @Test
    fun `km 每 h 转 m 每 s`() {
        val j = run("unit_convert", linkedMapOf("value" to 100, "from" to "km/h", "to" to "m/s"))
        assertEquals(true, j["success"])
        assertEquals(27.7778, j["numericValue"] as Double, 1e-3)
        assertEquals("m/s", j["toUnit"])
        assertTrue(j["formula"] is String)
    }

    @Test
    fun `未知单位返回 candidates 自愈`() {
        val j = run("unit_convert", linkedMapOf("value" to 1, "from" to "km/s", "to" to "m/s"))
        assertEquals(false, j["success"])
        @Suppress("UNCHECKED_CAST")
        val err = j["error"] as Map<String, Any?>
        assertTrue(err["code"].toString().contains("UNKNOWN_UNIT"))
        val candidates = err["candidates"] as List<*>
        assertTrue(candidates.isNotEmpty())
    }

    // ---------------- unit_list 分级自省 ----------------

    @Test
    fun `无参返回量纲概览（11 类）`() {
        val j = run("unit_list", linkedMapOf())
        assertEquals(true, j["success"])
        assertEquals(11, (j["dimensions"] as List<*>).size)
    }

    @Test
    fun `带 dimension 展开单位元数据`() {
        val j = run("unit_list", linkedMapOf("dimension" to "speed"))
        assertEquals(true, j["success"])
        assertEquals("speed", j["dimension"])
        assertEquals("m/s", j["baseUnit"])
        assertTrue(j["units"] is List<*>)
    }

    // ---------------- list_stats 高精度列表统计 ----------------

    @Test
    fun `max 与 min 返回 Decimal 比较结果与首达下标`() {
        val mx = run("list_stats", linkedMapOf("values" to listOf(3, "0.999999999999999999", 1), "op" to "max"))
        assertEquals(true, mx["success"])
        assertEquals("3", mx["result"])
        assertEquals(0L, mx["index"])

        val mn = run("list_stats", linkedMapOf("values" to listOf(3, "0.999999999999999999", 1), "op" to "min"))
        assertEquals(true, mn["success"])
        assertEquals("0.999999999999999999", mn["result"])
        assertEquals(1L, mn["index"])
    }

    @Test
    fun `sort 升降序 高精度数字串全程不转 double`() {
        val v = listOf("0.123456789012345678", 1, "0.123456789012345679")
        val asc = run("list_stats", linkedMapOf("values" to v, "op" to "sort"))
        val nums = asc["numericValues"] as List<*>
        assertEquals("0.123456789012345678", nums[0]) // 双双以字符串无损传递
        assertEquals("0.123456789012345679", nums[1])
        assertEquals(1.0, nums[2])

        val desc = run("list_stats", linkedMapOf("values" to listOf(1, 5, 3), "op" to "sort", "order" to "desc"))
        assertEquals(listOf(5.0, 3.0, 1.0), desc["numericValues"])
        assertEquals("desc", desc["order"])
    }

    @Test
    fun `sum mean median`() {
        val sum = run("list_stats", linkedMapOf("values" to listOf("0.1", "0.2"), "op" to "sum"))
        assertEquals(0.3, sum["numericValue"]) // Decimal 精确，非 0.30000000000000004

        val mean = run("list_stats", linkedMapOf("values" to listOf(1, 2, 3, 4), "op" to "mean"))
        assertEquals(2.5, mean["numericValue"])

        val medianOdd = run("list_stats", linkedMapOf("values" to listOf(5, 1, 3), "op" to "median"))
        assertEquals(3.0, medianOdd["numericValue"])

        val medianEven = run("list_stats", linkedMapOf("values" to listOf(1, 2, 3, 4), "op" to "median"))
        assertEquals(2.5, medianEven["numericValue"])
    }

    @Test
    fun `precision 控制统计小数位`() {
        val j = run("list_stats", linkedMapOf("values" to listOf(1, 2), "op" to "mean", "precision" to 2))
        assertEquals("1.5", j["result"])

        val j2 = run("list_stats", linkedMapOf("values" to listOf(1, 1, 1), "op" to "mean", "precision" to 0))
        assertEquals("1", j2["result"])
    }

    @Test
    fun `结构化错误：空数组 非法 op 非法元素 非法 order`() {
        val empty = run("list_stats", linkedMapOf("values" to emptyList<Int>(), "op" to "sum"))
        @Suppress("UNCHECKED_CAST")
        assertTrue((empty["error"] as Map<String, Any?>)["code"].toString().contains("MISSING_ARGUMENT"))

        val badOp = run("list_stats", linkedMapOf("values" to listOf(1), "op" to "avg"))
        @Suppress("UNCHECKED_CAST")
        val err = badOp["error"] as Map<String, Any?>
        assertTrue(err["code"].toString().contains("INVALID_ARGUMENT"))
        assertTrue((err["candidates"] as List<*>).contains("mean")) // 自愈候选

        val badElem = run("list_stats", linkedMapOf("values" to listOf(1, "abc"), "op" to "sum"))
        @Suppress("UNCHECKED_CAST")
        assertTrue((badElem["error"] as Map<String, Any?>)["message"].toString().contains("values[1]"))

        val badOrder = run("list_stats", linkedMapOf("values" to listOf(1), "op" to "sort", "order" to "up"))
        @Suppress("UNCHECKED_CAST")
        assertTrue((badOrder["error"] as Map<String, Any?>)["code"].toString().contains("INVALID_ARGUMENT"))
    }

    // ---------------- 派发门禁 ----------------

    @Test
    fun `未知 action UNKNOWN_ACTION 带前缀文本`() {
        val r = tool.call("nope", linkedMapOf())
        assertTrue(r.isError)
        val text = r.content.first()["text"] as String
        assertTrue(text.contains("UNKNOWN_ACTION"))
        assertTrue(text.startsWith("[math_utility.nope:"))
    }
}

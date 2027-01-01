// ParamUpdate / paramGuarded 行为钉子（pending-confirm C3 方案 A）：
// 「值非 null 才动」合并语义 + 异常流转结构化失败信封 + 非 ParamException 照常上抛。
package com.goodhub.goodtools.core.action

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ParamUpdateTest {

    // ---- reqStr ----

    @Test
    fun `reqStr 合法取值`() {
        assertEquals("成都", ParamUpdate(mapOf("id" to " 成都 ")).reqStr("id", "缺少必填参数 id"))
    }

    @Test
    fun `reqStr 缺空类型错抛 MISSING_ARGUMENT`() {
        val e1 = assertThrows<ParamException> { ParamUpdate(emptyMap<String, Any?>()).reqStr("id", "缺少必填参数 id") }
        assertEquals("MISSING_ARGUMENT", e1.code)
        assertEquals("缺少必填参数 id", e1.message)
        val e2 = assertThrows<ParamException> { ParamUpdate(mapOf("id" to "  ")).reqStr("id", "缺少必填参数 id") }
        assertEquals("MISSING_ARGUMENT", e2.code)
        val e3 = assertThrows<ParamException> { ParamUpdate(mapOf("id" to 42)).reqStr("id", "缺少必填参数 id") }
        assertEquals("MISSING_ARGUMENT", e3.code)
    }

    // ---- mergedStr：值非 null 才动 ----

    @Test
    fun `mergedStr 缺席与显式null均不动`() {
        val u = ParamUpdate(mapOf("name" to null))
        assertEquals("旧名", u.mergedStr("name", "旧名", "name 须为非空字符串"))
        val u2 = ParamUpdate(emptyMap<String, Any?>())
        assertEquals("旧名", u2.mergedStr("name", "旧名", "name 须为非空字符串"))
    }

    @Test
    fun `mergedStr 提供则替换 空串抛超长抛`() {
        assertEquals("新名", ParamUpdate(mapOf("name" to " 新名 ")).mergedStr("name", "旧名", "name 须为非空字符串"))
        val blank = assertThrows<ParamException> {
            ParamUpdate(mapOf("name" to "  ")).mergedStr("name", "旧名", "name 须为非空字符串")
        }
        assertEquals("INVALID_ARGUMENT", blank.code)
        assertEquals("name 须为非空字符串", blank.message)
        val tooLong = assertThrows<ParamException> {
            ParamUpdate(mapOf("name" to "一二三四五"))
                .mergedStr("name", "旧名", "name 须为非空字符串", maxLen = 4, maxLenMsg = "name 超长（> 4 字符）")
        }
        assertEquals("name 超长（> 4 字符）", tooLong.message)
    }

    // ---- mergedDbl ----

    @Test
    fun `mergedDbl 缺席显式null不动 提供则宽容解析`() {
        val u = ParamUpdate(mapOf("lat" to null))
        assertEquals(30.0, u.mergedDbl("lat", 30.0, "lat 须为数值"))
        assertEquals(31.5, ParamUpdate(mapOf("lat" to " 31.5 ")).mergedDbl("lat", 30.0, "lat 须为数值"))
        val bad = assertThrows<ParamException> {
            ParamUpdate(mapOf("lat" to "abc")).mergedDbl("lat", 30.0, "lat 须为数值")
        }
        assertEquals("INVALID_ARGUMENT", bad.code)
        assertEquals("lat 须为数值", bad.message)
    }

    // ---- mergedBy ----

    @Test
    fun `mergedBy 自定义解析 null 即抛`() {
        val u = ParamUpdate(mapOf("category" to "FOOD"))
        assertEquals("FOOD", u.mergedBy("category", "OTHER", "非法 category：x") { it as? String })
        val bad = assertThrows<ParamException> {
            ParamUpdate(mapOf("category" to "RESTAURANT"))
                .mergedBy("category", "OTHER", "非法 category：RESTAURANT", "可选 SCENIC/FOOD") { (it as? String)?.takeIf { s -> s == "FOOD" } }
        }
        assertEquals("INVALID_ARGUMENT", bad.code)
        assertEquals("可选 SCENIC/FOOD", bad.suggestion)
        // 缺席不动。
        assertEquals("OTHER", ParamUpdate(emptyMap<String, Any?>()).mergedBy("category", "OTHER", "非法") { it as? String })
    }

    // ---- paramGuarded ----

    @Test
    fun `paramGuarded ParamException 转结构化失败信封`() {
        val r = paramGuarded { throw ParamException("INVALID_ARGUMENT", "非法", "自愈指引") }
        assertFalse(r.ok)
        assertEquals("INVALID_ARGUMENT", r.errorCode)
        assertEquals("非法", r.message)
        assertEquals("自愈指引", r.suggestion)
    }

    @Test
    fun `paramGuarded 正常结果透传 非ParamException照常上抛`() {
        val ok = paramGuarded { UserCommandResult.success("data") }
        assertTrue(ok.ok)
        assertThrows<IllegalStateException> {
            paramGuarded { throw IllegalStateException("业务异常不吞") }
        }
        assertNull(paramGuarded { UserCommandResult.failure("NOT_FOUND", "x") }.data)
    }
}

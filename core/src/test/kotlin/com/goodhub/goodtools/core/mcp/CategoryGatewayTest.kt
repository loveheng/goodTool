// 领域网关契约测试（移植自 test/category_gateway_test.dart，纯 JVM 无设备可跑）：
// 覆盖二级派发、枚举外拦截、写门禁机械不可穿透、错误前缀自动注入、isError 唯一派生。
//
// 对应 coding-standards §3.3 G1–G5 与设计稿 domain_gateway.md 验证清单。
package com.goodhub.goodtools.core.mcp

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** R 档子操作（读）：继承接口 `isWrite: false` 默认。 */
private class EchoSub : SubAction {
    override val name = "echo"
    override val description = "回显入参文本（读）"
    override val paramSignature = "echo(text: string) [必填: text]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val text = params["text"]
        if (text !is String) {
            return SubActionResult.error("INVALID_ARGUMENT", "text 必须为字符串")
        }
        return SubActionResult.success(
            listOf(linkedMapOf("type" to "text", "text" to "echo: $text")),
        )
    }
}

/** W 档子操作（写）：覆写 `isWrite` + 只构造命令，派发由网关层执行。 */
private class WriteSub(private val touched: MutableList<String>) : SubAction {
    override val name = "write_thing"
    override val description = "演示写操作（W 档，经 CommandGateway）"
    override val paramSignature = "write_thing(id: string) [必填: id]"
    override val isWrite = true

    override fun execute(params: Map<String, Any?>): SubActionResult {
        touched.add("EXECUTE_TOUCHED") // 未授权时不得触达
        return SubActionResult.success(emptyList())
    }

    override fun buildCommand(params: Map<String, Any?>) = WriteCommand(params)
}

private class WriteCommand(payload: Map<String, Any?>) : Command("write_thing", payload)

class CategoryGatewayTest {

    @Test
    fun `派发闭环：R 档子操作执行并回 content`() {
        val gw = CommandGateway()
        val cat = CategoryTool("demo", "演示分类", gw)
        cat.register(EchoSub())
        val r = cat.call("echo", linkedMapOf("text" to "hi"))
        assertTrue(r.success)
        assertFalse(r.isError)
        assertEquals("echo: hi", r.content.first()["text"])
    }

    @Test
    fun `枚举外 action UNKNOWN_ACTION，错误前缀由派发层注入`() {
        val gw = CommandGateway()
        val cat = CategoryTool("demo", "演示分类", gw)
        cat.register(EchoSub())
        val r = cat.call("nope", linkedMapOf())
        assertTrue(r.isError)
        assertFalse(r.success)
        assertTrue(r.content.first()["text"].toString().contains("demo.nope: UNKNOWN_ACTION"))
    }

    @Test
    fun `W 档未登记 PERMISSION_DENIED（带前缀），且执行体未被触达`() {
        val gw = CommandGateway()
        val cat = CategoryTool("demo", "演示分类", gw)
        val touched = mutableListOf<String>()
        cat.register(WriteSub(touched))
        val r = cat.call("write_thing", linkedMapOf("id" to "x"))
        assertTrue(r.isError)
        assertEquals("demo.write_thing: PERMISSION_DENIED", r.errorCode)
        assertTrue(r.content.first()["text"].toString().contains("demo.write_thing: PERMISSION_DENIED"))
        assertTrue(touched.isEmpty())
    }

    @Test
    fun `W 档命中越权键 拦截，执行体未被触达`() {
        val gw = CommandGateway()
        gw.register("write_thing") { _ -> emptyList() }
        gw.forbiddenKeys = setOf("id") // 模拟 AI 无权写入的键
        val cat = CategoryTool("demo", "演示分类", gw)
        val touched = mutableListOf<String>()
        cat.register(WriteSub(touched))
        val r = cat.call("write_thing", linkedMapOf("id" to "x"))
        assertTrue(r.isError)
        assertEquals("demo.write_thing: PERMISSION_DENIED", r.errorCode)
        assertTrue(touched.isEmpty())
    }

    @Test
    fun `toMcpResult 硬绑定 isError 与 success 互斥`() {
        val gw = CommandGateway()
        val cat = CategoryTool("demo", "演示分类", gw)
        cat.register(EchoSub())

        val ok = cat.call("echo", linkedMapOf("text" to "a")).toMcpResult()
        assertEquals(false, ok["isError"])
        assertTrue((ok["content"] as List<*>).isNotEmpty())

        val bad = cat.call("nope", linkedMapOf()).toMcpResult()
        assertEquals(true, bad["isError"])
        assertTrue((bad["content"] as List<*>).isNotEmpty())
    }

    @Test
    fun `toSchema：action 枚举与 paramSignature 进描述`() {
        val gw = CommandGateway()
        val cat = CategoryTool("demo", "演示分类", gw)
        cat.register(EchoSub())
        val s = cat.toSchema()

        assertEquals("demo", s["name"])
        assertTrue(s["description"].toString().contains("echo(text: string) [必填: text]"))

        @Suppress("UNCHECKED_CAST")
        val props = (s["inputSchema"] as Map<String, Any?>)["properties"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val action = props["action"] as Map<String, Any?>
        assertEquals(listOf("echo"), action["enum"])
        assertTrue(props.containsKey("params"))
    }

    @Test
    fun `toSchema：可见性默认 private（default-deny，漏标即最严）`() {
        val gw = CommandGateway()
        val cat = CategoryTool("demo", "演示分类", gw)
        cat.register(EchoSub())
        @Suppress("UNCHECKED_CAST")
        val meta = cat.toSchema()["_meta"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val goodhub = meta["goodhub"] as Map<String, Any?>
        assertEquals("private", goodhub["visibility"])
    }

    @Test
    fun `toSchema：显式 shared 下发到 _meta 的 goodhub visibility`() {
        val gw = CommandGateway()
        val cat = CategoryTool("demo", "演示分类", gw, visibility = ToolVisibility.SHARED)
        cat.register(EchoSub())
        @Suppress("UNCHECKED_CAST")
        val meta = cat.toSchema()["_meta"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val goodhub = meta["goodhub"] as Map<String, Any?>
        assertEquals("shared", goodhub["visibility"])
    }
}

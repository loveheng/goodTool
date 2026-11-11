// 模板冒烟测试（移植自 test/smoke_test.dart，去掉 McpController 平台侧 1 例）：
// KV 端口 + CommandGateway 白名单/越权门 + 工具面 ping 链路 + isError 唯一派生透传。
package com.goodhub.goodtools.core.mcp

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class PongFace : McpToolFace {
    override fun schemas(): List<Map<String, Any?>> = emptyList()

    override fun call(name: String, args: Map<String, Any?>): Map<String, Any?> = linkedMapOf(
        "content" to listOf(linkedMapOf("type" to "text", "text" to "pong")),
        "isError" to false,
    )
}

/** 业务失败桩：isError=true，用于验证内核**透传**而非改写。 */
private class ErrorFace : McpToolFace {
    override fun schemas(): List<Map<String, Any?>> = emptyList()

    override fun call(name: String, args: Map<String, Any?>): Map<String, Any?> = linkedMapOf(
        "content" to listOf(
            linkedMapOf("type" to "text", "text" to "[geo.geo_teleport: UNKNOWN_ACTION] 无此指令"),
        ),
        "isError" to true,
    )
}

private class Dummy(name: String) : Command(name, linkedMapOf())

class SmokeTest {

    @Suppress("UNCHECKED_CAST")
    private fun resultOf(response: String): Map<String, Any?> =
        (parseToPlain(response) as Map<String, Any?>)["result"] as Map<String, Any?>

    @Test
    fun `InMemoryKv 读回写值`() {
        val kv = InMemoryKv()
        kv.settingsSet(mapOf("a" to "1"))
        assertEquals("1", kv.settingsGet("a"))
        assertNull(kv.settingsGet("b"))
    }

    @Test
    fun `CommandGateway 未登记拒绝 已登记分发`() {
        val gw = CommandGateway()
        val unregistered = gw.dispatch(Dummy("nope"))
        assertTrue(unregistered.first()["text"].toString().contains("未开放"))
        gw.register("ok") { _ ->
            listOf(linkedMapOf("type" to "text", "text" to "done"))
        }
        val ok = gw.dispatch(Dummy("ok"))
        assertEquals("done", ok.first()["text"])
    }

    @Test
    fun `McpServer handleJsonRpc initialize 与 ping 全链路（纯 JVM 内核）`() {
        val server = McpServer(toolFace = PongFace(), tokenProvider = { null })
        val init = server.handleJsonRpc(
            encode(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to 1,
                    "method" to "initialize",
                    "params" to linkedMapOf<String, Any?>("protocolVersion" to "2025-03-26"),
                ),
            ),
        )
        val initMap = resultOf(init)
        assertNotNull(initMap)
        // 版本协商：请求 2025-03-26 在支持列表内 → 原样回显
        assertEquals("2025-03-26", initMap["protocolVersion"])
        val call = server.handleJsonRpc(
            encode(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to 2,
                    "method" to "tools/call",
                    "params" to linkedMapOf<String, Any?>("name" to "ping", "arguments" to linkedMapOf<String, Any?>()),
                ),
            ),
        )
        assertNotNull(resultOf(call))
        server.close()
    }

    @Test
    fun `McpServer tools call 错误态 isError 原样透传（内核不改写为成功）`() {
        val server = McpServer(toolFace = ErrorFace(), tokenProvider = { null })
        val resp = server.handleJsonRpc(
            encode(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to 3,
                    "method" to "tools/call",
                    "params" to linkedMapOf<String, Any?>(
                        "name" to "geo",
                        "arguments" to linkedMapOf<String, Any?>("action" to "geo_teleport"),
                    ),
                ),
            ),
        )
        @Suppress("UNCHECKED_CAST")
        val result = (parseToPlain(resp) as Map<String, Any?>)["result"] as Map<String, Any?>
        assertEquals(true, result["isError"])
        @Suppress("UNCHECKED_CAST")
        val text = (result["content"] as List<Map<String, Any?>>).first()["text"] as String
        assertTrue(text.contains("UNKNOWN_ACTION"))
        server.close()
    }

    @Test
    fun `serverInfo 为本 app 标识（无模板项目名残留）`() {
        val server = McpServer(toolFace = PongFace(), tokenProvider = { null })
        val init = server.handleJsonRpc(
            encode(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to 4,
                    "method" to "initialize",
                    "params" to linkedMapOf<String, Any?>("protocolVersion" to "2025-03-26"),
                ),
            ),
        )
        @Suppress("UNCHECKED_CAST")
        val info = resultOf(init)["serverInfo"] as Map<String, Any?>
        assertEquals("goodtools", info["name"])
        server.close()
    }
}

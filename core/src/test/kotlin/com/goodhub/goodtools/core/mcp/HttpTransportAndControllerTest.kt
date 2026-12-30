// HTTP 传输层 + MCP 总控测试（对齐 lib 侧 http_transport / mcp_controller 行为）：
// origin/DNS-rebinding 校验、x-api-key 鉴权、路径与 POST 检查、202 通知、
// token 持久化、开关持久化、冷启动恢复、身份画像拼装。
package com.goodhub.goodtools.core.mcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class HttpTransportTest {

    private val stubFace = object : McpToolFace {
        override fun schemas(): List<Map<String, Any?>> = emptyList()
        override fun call(name: String, args: Map<String, Any?>): Map<String, Any?> =
            mapOf("content" to emptyList<Map<String, Any?>>(), "isError" to false)
    }

    private fun startTransport(token: String?): Pair<McpServer, HttpTransport> {
        val server = McpServer(
            toolFace = stubFace,
            tokenProvider = { token },
        )
        val t = HttpTransport(server)
        t.start(port = 0)
        return server to t
    }

    private fun post(
        port: Int,
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        method: String = "POST",
    ): HttpResponse<String> {
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("http://127.0.0.1:$port$path"))
        headers.forEach { (k, v) -> builder.header(k, v) }
        val req = if (method == "POST") {
            builder.POST(HttpRequest.BodyPublishers.ofString(body)).build()
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody()).build()
        }
        // 强制 HTTP/1.1：JDK HttpClient 默认发 h2c Upgrade 头，smart-http 1.1.21 会把
        // 该请求标记为 HTTP_2 类型但实现烂尾（newAbstractRequest 返 null → NPE 断连）。
        // 调试通道契约即 HTTP/1.1（curl/桌面桥/浏览器 fetch 均默认 1.1，暴露面不受影响）。
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .build()
            .send(req, HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun `ping 正常应答`() {
        val (_, t) = startTransport(null)
        try {
            val resp = post(t.port, "/mcp", """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
            assertEquals(200, resp.statusCode())
            val body = parseToPlain(resp.body()) as Map<*, *>
            assertEquals(1L, body["id"])
            assertNotNull(body["result"])
        } finally {
            t.stop()
        }
    }

    @Test
    fun `通知 回 202 无响应体`() {
        val (_, t) = startTransport(null)
        try {
            val resp = post(t.port, "/mcp", """{"jsonrpc":"2.0","method":"ping"}""")
            assertEquals(202, resp.statusCode())
            assertEquals("", resp.body())
        } finally {
            t.stop()
        }
    }

    @Test
    fun `token 不匹配 401`() {
        val (_, t) = startTransport("SECRET")
        try {
            val resp = post(t.port, "/mcp", """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
            assertEquals(401, resp.statusCode())
            val body = parseToPlain(resp.body()) as Map<*, *>
            assertEquals(-32001L, (body["error"] as Map<*, *>)["code"])
            // 正确 token 放行
            val ok = post(
                t.port, "/mcp", """{"jsonrpc":"2.0","id":1,"method":"ping"}""",
                headers = mapOf("x-api-key" to "SECRET"),
            )
            assertEquals(200, ok.statusCode())
        } finally {
            t.stop()
        }
    }

    @Test
    fun `非本机 Origin 403 DNS rebinding 防护`() {
        val (_, t) = startTransport(null)
        try {
            val resp = post(
                t.port, "/mcp", """{"jsonrpc":"2.0","id":1,"method":"ping"}""",
                headers = mapOf("Origin" to "http://evil.example.com"),
            )
            assertEquals(403, resp.statusCode())
            // 本机 Origin 放行
            val ok = post(
                t.port, "/mcp", """{"jsonrpc":"2.0","id":1,"method":"ping"}""",
                headers = mapOf("Origin" to "http://localhost:5173"),
            )
            assertEquals(200, ok.statusCode())
        } finally {
            t.stop()
        }
    }

    @Test
    fun `未知路径 404 GET 405`() {
        val (_, t) = startTransport(null)
        try {
            assertEquals(404, post(t.port, "/other", "{}").statusCode())
            assertEquals(
                405,
                post(t.port, "/mcp", "", method = "GET").statusCode(),
            )
        } finally {
            t.stop()
        }
    }
}

class McpControllerTest {

    private val stubFace = object : McpToolFace {
        override fun schemas(): List<Map<String, Any?>> = emptyList()
        override fun call(name: String, args: Map<String, Any?>): Map<String, Any?> =
            mapOf("content" to emptyList<Map<String, Any?>>(), "isError" to false)
    }

    @Test
    fun `enable 后 running 且 mcp_enabled 落盘 token 持久化`() {
        val kv = InMemoryKv()
        val c = McpController(kv, { stubFace })
        try {
            // token 由冷启动装配生成（对齐 Dart：enable 本身不建 token）。
            c.restoreIfNeeded()
            assertNull0(c.enable())
            assertTrue(c.running)
            assertEquals("1", kv.settingsGet(McpController.KEY_ENABLED))
            assertTrue(!c.token.isNullOrEmpty())
            assertEquals(c.token, kv.settingsGet(McpController.KEY_TOKEN))
        } finally {
            c.disable()
        }
    }

    @Test
    fun `disable 后 stopped 且 mcp_enabled 清零`() {
        val kv = InMemoryKv()
        val c = McpController(kv, { stubFace })
        c.enable()
        c.disable()
        assertEquals(false, c.running)
        assertEquals("0", kv.settingsGet(McpController.KEY_ENABLED))
    }

    @Test
    fun `fg unavailable 降级为 lastError 透出且服务 fail-open 续跑`() {
        val kv = InMemoryKv()
        val c = McpController(
            kv,
            { stubFace },
            foregroundStarter = { throw IllegalStateException("no foreground available") },
        )
        try {
            c.enable()
            // fail-open：保活受限不阻断 HTTP 服务（仅回环可达），错误必须进 lastError 供调试页状态行透出。
            assertTrue(c.running)
            assertTrue(c.lastError.orEmpty().contains("保活受限"))
        } finally {
            c.disable() // 释放 8765：同 JVM 后续 McpControllerTest 仍要绑同端口
        }
    }

    @Test
    fun `冷启动恢复 生成 token 并按开关自动起服务`() {
        val kv = InMemoryKv()
        val c = McpController(kv, { stubFace })
        try {
            c.restoreIfNeeded()
            // 默认开关未开：只生成 token，不起服务。
            assertTrue(!c.token.isNullOrEmpty())
            assertEquals(false, c.running)
            // 置开关 → 再恢复 → 自动起服务。
            kv.settingsSet(mapOf(McpController.KEY_ENABLED to "1"))
            val c2 = McpController(kv, { stubFace })
            try {
                c2.restoreIfNeeded()
                assertTrue(c2.running)
            } finally {
                c2.disable()
            }
        } finally {
            c.disable()
        }
    }

    @Test
    fun `身份画像即配即用拼进 instructions`() {
        val kv = InMemoryKv()
        kv.settingsSet(mapOf(SettingsKeys.identityPrompt to "我是夜班护士，白天要补觉"))
        val c = McpController(
            kv, { stubFace },
            remoteInstructions = { null },
        )
        try {
            assertNull0(c.enable())
            val resp = postRaw(
                c.port,
                """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""",
            )
            val body = parseToPlain(resp) as Map<*, *>
            val result = body["result"] as Map<*, *>
            val instructions = result["instructions"] as String
            assertTrue(instructions.contains("夜班护士"))
            assertTrue(instructions.contains("用户身份画像"))
        } finally {
            c.disable()
        }
    }

    @Test
    fun `远程 instructions 覆盖内置`() {
        val kv = InMemoryKv()
        val c = McpController(kv, { stubFace }, remoteInstructions = { "REMOTE_PROMPT" })
        try {
            c.enable()
            val body = parseToPlain(
                postRaw(c.port, """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}"""),
            ) as Map<*, *>
            assertTrue(((body["result"] as Map<*, *>)["instructions"] as String).contains("REMOTE_PROMPT"))
        } finally {
            c.disable()
        }
    }

    @Test
    fun `工具调用事件经本控稳定转发`() {
        val kv = InMemoryKv()
        val c = McpController(kv, { stubFace })
        try {
            c.enable()
            val events = mutableListOf<McpCallEvent>()
            c.addCallEventListener { events.add(it) }
            postRaw(
                c.port,
                """{"jsonrpc":"2.0","id":2,"method":"tools/call",
                    "params":{"name":"t","arguments":{}}}""",
            )
            assertEquals(1, events.size)
            assertEquals("t", events.single().name)
            assertEquals(true, events.single().ok)
        } finally {
            c.disable()
        }
    }

    private fun postRaw(port: Int, body: String): String {
        val req = HttpRequest.newBuilder()
            .uri(URI.create("http://127.0.0.1:$port/mcp"))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        // 强制 HTTP/1.1（同 post：JDK 默认 h2c Upgrade 触发 smart-http 1.1.21 烂尾缺陷）
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .build()
            .send(req, HttpResponse.BodyHandlers.ofString())
            .body()
    }
}

private fun assertNull0(v: Any?) {
    if (v != null) throw AssertionError("期望 null，实际: $v")
}

// HTTP 传输层（移植自 lib/service/http_transport.dart）：持有内嵌 HttpServer，
// 把 HTTP 专属逻辑（origin/DNS-rebinding 校验、x-api-key 鉴权、/mcp 与 POST 检查、
// 202 通知、错误兜底）从 McpServer 内核剥离（goodhub-local-plugin G4/G5/G6）。
//
// 内核 McpServer 保持纯 JVM，经 [handleJsonRpc] 被本层驱动；Binder 嵌入另建等价
// 传输层，复用同一内核入口。Dart 侧 dart:io HttpServer → JDK com.sun.net.httpserver
// （纯 JDK，不沾 Android）。
package com.goodhub.goodtools.core.mcp

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors

class HttpTransport(
    private val server: McpServer,
) {
    private var httpServer: HttpServer? = null

    val running: Boolean get() = httpServer != null
    val port: Int get() = httpServer?.address?.port ?: 0

    /** 仅绑回环（2026-10-15 拍板，§11「MCP 暴露面」）：生产通道走 Binder 宿主，
     *  本传输只服务 adb reverse 内部调试，不暴露局域网。 */
    fun start(port: Int = 8765) {
        if (running) return
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
        // 鉴权/origin 检查在 handle 内做；单线程池足够（调试通道）。
        s.executor = Executors.newSingleThreadExecutor()
        s.createContext("/mcp") { exchange -> safeServe(exchange) }
        // 其余路径统一 404（context 外默认 404 无 JSON 体，这里不另注册）。
        s.start()
        httpServer = s
    }

    fun stop() {
        val s = httpServer
        httpServer = null
        s?.stop(0)
    }

    private fun safeServe(exchange: HttpExchange) {
        try {
            serve(exchange)
        } catch (e: Exception) {
            try {
                writeJson(
                    exchange, 500,
                    rpcError(null, ERR_INTERNAL, "内部错误: $e"),
                )
            } catch (_: Exception) {
                // 连接已断开
            }
        } finally {
            exchange.close()
        }
    }

    private fun serve(exchange: HttpExchange) {
        // DNS-rebinding 防护（MCP 规范要求）：浏览器请求必带 Origin，恶意网页 /
        // DNS rebinding 场景借此被拒；桌面客户端（stdio 桥/直连）不带 Origin，不受影响。
        val origin = exchange.requestHeaders.getFirst("Origin")
        if (origin != null && !isAllowedOrigin(origin)) {
            writeJson(
                exchange, 403,
                rpcError(null, ERR_INVALID_REQUEST, "Origin 不被允许: $origin"),
            )
            return
        }
        val token = server.currentToken()
        if (!token.isNullOrEmpty() && exchange.requestHeaders.getFirst("x-api-key") != token) {
            writeJson(
                exchange, 401,
                rpcError(null, -32001, "X-Api-Key 校验失败（app「MCP 服务」页可查看 token）"),
            )
            return
        }
        if (exchange.requestURI.path != "/mcp") {
            writeJson(
                exchange, 404,
                rpcError(null, ERR_INVALID_REQUEST, "未知路径，MCP 端点为 /mcp"),
            )
            return
        }
        if (exchange.requestMethod != "POST") {
            writeJson(
                exchange, 405,
                rpcError(null, ERR_INVALID_REQUEST, "仅支持 POST /mcp（本服务不提供 SSE 长连接）"),
            )
            return
        }

        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        val resp = server.handleJsonRpc(body)
        if (resp.isEmpty()) {
            // 通知（id==null）：无需应答，回 202（与原 _onRequest 行为一致）
            exchange.sendResponseHeaders(202, -1)
            return
        }
        writeRawJson(exchange, 200, resp)
    }

    /** 仅放行本机来源（localhost / 127.0.0.1 / [::1]，任意端口）。
     *  app 内如出现 WebView 类浏览器客户端需直连时，在此扩展白名单。 */
    private fun isAllowedOrigin(origin: String): Boolean {
        val uri = try {
            java.net.URI(origin)
        } catch (_: Exception) {
            return false
        }
        val host = uri.host ?: return false
        val localHosts = setOf("localhost", "127.0.0.1", "[::1]", "::1")
        return host.lowercase() in localHosts
    }

    private fun rpcError(id: Any?, code: Int, message: String): Map<String, Any?> =
        linkedMapOf(
            "jsonrpc" to "2.0",
            "id" to id,
            "error" to linkedMapOf<String, Any?>("code" to code, "message" to message),
        )

    private fun writeJson(exchange: HttpExchange, status: Int, payload: Any?) {
        writeRawJson(exchange, status, encode(payload))
    }

    private fun writeRawJson(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}

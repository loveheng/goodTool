// HTTP 传输层（移植自 lib/service/http_transport.dart）：持有内嵌 HTTP server，
// 把 HTTP 专属逻辑（origin/DNS-rebinding 校验、x-api-key 鉴权、/mcp 与 POST 检查、
// 202 通知、错误兜底）从 McpServer 内核剥离（goodhub-local-plugin G4/G5/G6）。
//
// 内核 McpServer 保持纯 JVM，经 [handleJsonRpc] 被本层驱动；Binder 嵌入另建等价
// 传输层，复用同一内核入口。Dart 侧 dart:io HttpServer → 自研 mini HTTP server
// （ServerSocket 阻塞 BIO，JVM/Android 双端同源）。改写履历（2026-11-10）：
// ① JDK 专有 com.sun.net.httpserver——Android 无此类，真机 NoClassDefFoundError
//   闪退；② NanoHTTPD 2.3.1——hostname 被引擎忽略、必然绑全接口（*：port），
//   违反 §11「仅绑回环」拍板且无修复版；③ smart-http 1.1.21——底层 smart-socket
//   纯 AIO，Android 无 AsynchronousChannelGroup 支持，监听挂起 accept 不派发；
//   且 h2c Upgrade 实现烂尾。均真机实证后弃用，见 lessons [Jdk专有API]。
package com.goodhub.goodtools.core.mcp

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI

class HttpTransport(
    private val server: McpServer,
) {
    private var httpServer: MiniHttpServer? = null

    val running: Boolean get() = httpServer != null
    val port: Int get() = httpServer?.port ?: 0

    /** 仅绑回环（2026-10-15 拍板，§11「MCP 暴露面」）：生产通道走 Binder 宿主，
     *  本传输只服务 adb forward 内部调试，不暴露局域网。
     *  @throws java.io.IOException 端口占用等启动失败（bind 同步完成） */
    fun start(port: Int = 8765) {
        if (running) return
        val n = MiniHttpServer(LOOPBACK_HOST, port) { req -> safeRoute(req) }
        n.start()
        httpServer = n
    }

    fun stop() {
        httpServer?.stop()
        httpServer = null
    }

    private fun safeRoute(req: MiniRequest): MiniResponse =
        try {
            route(req)
        } catch (e: Exception) {
            MiniResponse.json(
                500, encode(rpcError(null, ERR_INTERNAL, "内部错误: $e")),
            )
        }

    private fun route(req: MiniRequest): MiniResponse {
        // DNS-rebinding 防护（MCP 规范要求）：浏览器请求必带 Origin，恶意网页 /
        // DNS rebinding 场景借此被拒；桌面客户端（stdio 桥/直连）不带 Origin，不受影响。
        val origin = req.header("origin")
        if (origin != null && !isAllowedOrigin(origin)) {
            return MiniResponse.json(
                403, encode(rpcError(null, ERR_INVALID_REQUEST, "Origin 不被允许: $origin")),
            )
        }
        val token = server.currentToken()
        if (!token.isNullOrEmpty() && req.header("x-api-key") != token) {
            return MiniResponse.json(
                401, encode(rpcError(null, -32001, "X-Api-Key 校验失败（app「MCP 服务」页可查看 token）")),
            )
        }
        if (req.path != "/mcp") {
            return MiniResponse.json(
                404, encode(rpcError(null, ERR_INVALID_REQUEST, "未知路径，MCP 端点为 /mcp")),
            )
        }
        if (req.method != "POST") {
            return MiniResponse.json(
                405, encode(rpcError(null, ERR_INVALID_REQUEST, "仅支持 POST /mcp（本服务不提供 SSE 长连接）")),
            )
        }
        val resp = server.handleJsonRpc(req.body)
        if (resp.isEmpty()) {
            // 通知（id==null）：无需应答，回 202（与原 _onRequest 行为一致）
            return MiniResponse.json(202, "")
        }
        return MiniResponse.json(200, resp)
    }

    /** 仅放行本机来源（localhost / 127.0.0.1 / [::1]，任意端口）。
     *  app 内如出现 WebView 类浏览器客户端需直连时，在此扩展白名单。 */
    private fun isAllowedOrigin(origin: String): Boolean {
        val uri = try {
            URI(origin)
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

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
    }
}

/** HTTP 请求的最小快照（headers 键已归一小写）。 */
internal class MiniRequest(
    val method: String,
    val path: String,
    private val headers: Map<String, String>,
    val body: String,
    val keepAlive: Boolean,
) {
    fun header(name: String): String? = headers[name]
}

/** HTTP 响应的最小快照（JSON only）。 */
internal class MiniResponse private constructor(
    val status: Int,
    val body: String,
) {
    companion object {
        fun json(status: Int, body: String) = MiniResponse(status, body)
    }
}

/** 仅绑回环的阻塞式 HTTP/1.1 mini server：accept 一线，连接各一线（daemon）。
 *  承接面刻意收窄：Content-Length 请求体（curl/桌面桥/浏览器 fetch 均如此）、
 *  keep-alive、Expect: 100-continue；chunked 请求体回 411（调试通道不承接）。
 *  纯 java.net BIO——不沾 JDK 专有 API 与 NIO 异步通道，Android 必然可用。 */
private class MiniHttpServer(
    host: String,
    port: Int,
    private val handler: (MiniRequest) -> MiniResponse,
) {
    private val bindAddress = InetSocketAddress(host, port)
    private var serverSocket: ServerSocket? = null
    @Volatile private var closed = false

    val port: Int get() = serverSocket?.localPort ?: 0

    fun start() {
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(bindAddress)
        serverSocket = ss
        val acceptor = Thread {
            while (!closed) {
                val client = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                Thread { serve(client) }
                    .apply {
                        isDaemon = true
                        name = "mcp-http-conn"
                        start()
                    }
            }
        }
        acceptor.isDaemon = false
        acceptor.name = "mcp-http-accept"
        acceptor.start()
    }

    fun stop() {
        closed = true
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = SO_TIMEOUT_MS
                val input = DataInputStream(BufferedInputStream(s.getInputStream(), 8192))
                val output = BufferedOutputStream(s.getOutputStream(), 8192)
                while (true) {
                    val req = readRequest(input, output) ?: return
                    val resp = handler(req)
                    writeResponse(output, req.keepAlive, resp)
                    if (!req.keepAlive) return
                }
            }
        } catch (_: Exception) {
            // 连接断开 / 读超时：线程退出，socket 由 use 关闭
        }
    }

    /** 读一个完整请求；连接关闭/空闲超时返 null。
     *  Expect: 100-continue 先回 100 再读 body（curl 对 >1KB body 的默认行为）。 */
    private fun readRequest(input: DataInputStream, output: OutputStream): MiniRequest? {
        var requestLine = readLine(input) ?: return null
        if (requestLine.isEmpty()) {
            // RFC 7230：容忍前导 CRLF
            requestLine = readLine(input) ?: return null
        }
        val parts = requestLine.split(" ")
        if (parts.size < 2) {
            writeSimple(output, 400, "{\"error\":\"malformed request line\"}")
            return null
        }
        val method = parts[0]
        val path = parts[1].substringBefore('?')
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        if (headers["transfer-encoding"]?.contains("chunked") == true) {
            writeSimple(output, 411, "{\"error\":\"chunked body 不支持（调试通道仅承接 Content-Length）\"}")
            return null
        }
        if (headers["expect"]?.contains("100-continue") == true) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            output.flush()
        }
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        val body = ByteArray(contentLength)
        input.readFully(body)
        val keepAlive = headers["connection"]?.lowercase() != "close"
        return MiniRequest(method, path, headers, body.toString(Charsets.UTF_8), keepAlive)
    }

    private fun readLine(input: DataInputStream): String? = try {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        sb.toString()
    } catch (_: Exception) {
        null
    }

    private fun writeResponse(output: OutputStream, keepAlive: Boolean, resp: MiniResponse) {
        val bytes = resp.body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 ${resp.status} ${reason(resp.status)}\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: ${if (keepAlive) "keep-alive" else "close"}\r\n" +
            "\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun writeSimple(output: OutputStream, status: Int, body: String) {
        writeResponse(output, false, MiniResponse.json(status, body))
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        202 -> "Accepted"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        411 -> "Length Required"
        500 -> "Internal Server Error"
        else -> ""
    }

    private companion object {
        /** keep-alive 空闲读超时：超时即断开，防连接泄漏 */
        const val SO_TIMEOUT_MS = 10_000
    }
}

// S7a 高德 REST 实现测试（移植自 test/amap_http_provider_test.dart）：
// 起本地 HttpServer 走通**真实请求链路**（非 Mock），覆盖 key 注入、成功解析、
// 失败状态、非 JSON、Key 缺位 fail-closed。
package com.goodhub.goodtools.core.geo

import com.goodhub.goodtools.core.mcp.GeoHttpException
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.Executors

class AmapHttpProviderTest {

    private fun startServer(handler: (URI) -> Pair<Int, String>): Pair<HttpServer, MutableList<URI>> {
        val seen = mutableListOf<URI>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newSingleThreadExecutor()
        server.createContext("/") { exchange ->
            seen.add(exchange.requestURI)
            val (status, body) = handler(exchange.requestURI)
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.start()
        return server to seen
    }

    private fun local(
        server: HttpServer,
        key: () -> String?,
    ): AmapHttpProvider = AmapHttpProvider(
        keyReader = key,
        host = server.address.hostName,
        port = server.address.port,
        scheme = "http",
    )

    @Test
    fun `成功 path 透传 key 注入查询串 JSON 解析`() {
        val (server, seen) = startServer {
            200 to """{"status":"1","info":"OK"}"""
        }
        try {
            val p = local(server) { "TESTKEY" }
            val body = p.get("/v3/geocode/geo", mapOf("address" to "北京市朝阳区"))
            assertEquals("1", body["status"])
            assertEquals(1, seen.size)
            assertEquals("/v3/geocode/geo", seen.single().path)
            assertEquals("TESTKEY", queryOf(seen.single())["key"])
            assertEquals("北京市朝阳区", queryOf(seen.single())["address"])
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `Key 缺位 ERR_AMAP_KEY_MISSING 且不发请求 fail_closed`() {
        val (server, seen) = startServer { 200 to "{}" }
        try {
            val p = local(server) { null }
            val e = assertThrows0<GeoHttpException> { p.get("/v3/geocode/geo", emptyMap()) }
            assertEquals("ERR_AMAP_KEY_MISSING", e.code)
            assertTrue(seen.isEmpty())

            val blank = local(server) { "   " }
            val e2 = assertThrows0<GeoHttpException> { blank.get("/v3/geocode/geo", emptyMap()) }
            assertEquals("ERR_AMAP_KEY_MISSING", e2.code)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `非 200 ERR_AMAP_API 带状态码不吞`() {
        val (server, _) = startServer { 500 to "boom" }
        try {
            val p = local(server) { "K" }
            val e = assertThrows0<GeoHttpException> { p.get("/v3/geocode/geo", emptyMap()) }
            assertEquals("ERR_AMAP_API", e.code)
            assertTrue(e.message!!.contains("500"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `非 JSON 响应体 ERR_AMAP_API`() {
        val (server, _) = startServer { 200 to "<html>网关拦截</html>" }
        try {
            val p = local(server) { "K" }
            val e = assertThrows0<GeoHttpException> { p.get("/v3/geocode/geo", emptyMap()) }
            assertEquals("ERR_AMAP_API", e.code)
            assertTrue(e.message!!.contains("JSON"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `JSON 数组结构漂移 ERR_AMAP_API 不上抛裸异常`() {
        val (server, _) = startServer { 200 to "[1,2,3]" }
        try {
            val p = local(server) { "K" }
            val e = assertThrows0<GeoHttpException> { p.get("/v3/geocode/geo", emptyMap()) }
            assertEquals("ERR_AMAP_API", e.code)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `默认装配指向高德 HTTPS 生产口径不被测试注入污染`() {
        assertEquals("restapi.amap.com", AMAP_REST_HOST)
        val p = AmapHttpProvider({ null })
        assertTrue(p is GeoHttpProvider)
        // 生产构造不持端口/协议字段（注入口均私有）；keyReader null → 懒读 fail-closed
        // 且不发任何网络请求。
        val e = assertThrows0<GeoHttpException> { p.get("/v3/geocode/geo", emptyMap()) }
        assertEquals("ERR_AMAP_KEY_MISSING", e.code)
    }

    private fun queryOf(uri: URI): Map<String, String> =
        uri.rawQuery.split("&").filter { it.contains("=") }.associate {
            val i = it.indexOf('=')
            java.net.URLDecoder.decode(it.substring(0, i), Charsets.UTF_8) to
                java.net.URLDecoder.decode(it.substring(i + 1), Charsets.UTF_8)
        }
}

private inline fun <reified T : Exception> assertThrows0(block: () -> Unit): T {
    try {
        block()
    } catch (e: Exception) {
        if (e is T) return e
        throw AssertionError("异常类型不符: ${e::class.java} / $e", e)
    }
    throw AssertionError("未抛出异常 ${T::class.java}")
}

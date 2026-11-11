// 内部 HTTP 取数工具（模块 #9 引入）：:core 纯 JVM 的最小 GET 封装。
//
// 对齐 Dart 侧三处 service 源（amap_http_provider / weather / ics_feed_provider）
// 的共同传输行为：
//   - 单请求超时（调用方给 ms）；
//   - **gzip 强制解压**（Dart `HttpClient..autoUncompress = true` 同口径：
//     显式带 `Accept-Encoding: gzip`，响应 `Content-Encoding: gzip` 时解压——
//     java.net.http.HttpClient 不自动解压，漏掉会在二进制乱码上解析失败）；
//   - 不自动跟随重定向（跟随由 ICS 源手动循环，便于限制跳数）。
//
// 错误不做翻译：抛 IOException（含超时）给调用方按各自机器码归并（fail-closed）。
package com.goodhub.goodtools.core.http

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.zip.GZIPInputStream

/** 单次 GET 响应：状态码 + 头（小写键）+ 解压后的 UTF-8 文本。 */
class SimpleResp(
    val status: Int,
    val headers: Map<String, String>,
    val text: String,
) {
    /** `Location` 头（重定向跟随用）；缺失为 null。 */
    val location: String? get() = headers["location"]
}

internal object SimpleHttp {
    fun get(url: String, timeoutMs: Long): SimpleResp {
        val client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
        val req = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofMillis(timeoutMs))
            .header("Accept-Encoding", "gzip")
            .GET()
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray())
        val rawHeaders = resp.headers().map()
        val headers = rawHeaders.entries.associate { (k, v) -> k.lowercase() to (v.firstOrNull() ?: "") }
        val body = if (headers["content-encoding"]?.lowercase()?.contains("gzip") == true) {
            try {
                GZIPInputStream(ByteArrayInputStream(resp.body())).use { gz ->
                    val out = ByteArrayOutputStream()
                    gz.copyTo(out)
                    out.toByteArray()
                }
            } catch (e: Exception) {
                throw IllegalStateException("gzip 解压失败: ${e.message}", e)
            }
        } else {
            resp.body()
        }
        return SimpleResp(resp.statusCode(), headers, String(body, Charsets.UTF_8))
    }
}

/** URI 拼接：query 参数按 UTF-8 编码（对齐 Dart `Uri(queryParameters:)`）。 */
internal fun buildUri(
    scheme: String,
    host: String,
    port: Int?,
    path: String,
    query: Map<String, String>,
): String {
    val qs = query.entries.joinToString("&") { (k, v) ->
        "${enc(k)}=${enc(v)}"
    }
    val portPart = if (port != null) ":$port" else ""
    return "$scheme://$host$portPart$path?$qs"
}

private fun enc(s: String): String =
    java.net.URLEncoder.encode(s, Charsets.UTF_8)
        .replace("+", "%20")
        .replace("%7E", "~")

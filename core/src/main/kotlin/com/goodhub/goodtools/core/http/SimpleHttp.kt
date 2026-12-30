// 内部 HTTP 取数工具（模块 #9 引入）：:core 纯 JVM 的最小 GET 封装。
//
// 对齐 Dart 侧三处 service 源（amap_http_provider / weather / ics_feed_provider）
// 的共同传输行为：
//   - 单请求超时（调用方给 ms）；
//   - **gzip 强制解压**（显式带 `Accept-Encoding: gzip`，响应 `Content-Encoding: gzip`
//     时解压；显式设置该头后 HttpURLConnection 不做透明解压，须手动处理）；
//   - 不自动跟随重定向（跟随由 ICS 源手动循环，便于限制跳数）；
//   - 4xx/5xx 也读出错误体（调用方按错误体翻译业务原因）。
//
// 平台约束：`java.net.http.HttpClient` 只存在于桌面 JDK，Android ART 无此包，
// 出网请求会在运行期 NoClassDefFoundError。故用 JVM/Android 共有的
// `HttpURLConnection`；超时统一抛本仓 `HttpTimeoutException`，调用方据此分档。
// 错误不做翻译：抛 IOException 给调用方按各自机器码归并（fail-closed）。
package com.goodhub.goodtools.core.http

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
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

/** 超时语义与 IOException 分离，供天气/ICS/高德按各自错误码归并。 */
class HttpTimeoutException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal object SimpleHttp {
    fun get(url: String, timeoutMs: Long): SimpleResp = try {
        val timeout = timeoutMs.toInt().coerceAtLeast(1)
        // DEPRECATION 豁免：URL(String) 保持零行为变更（出网四处高危面，lessons#111 同源）；
        // URI.create 迁移会收紧解析口径，留待专项评估后再动。
        @Suppress("DEPRECATION")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = timeout
            readTimeout = timeout
            setRequestProperty("Accept-Encoding", "gzip")
        }
        try {
            val status = conn.responseCode
            val headers = conn.headerFields.entries
                .filter { (k, _) -> k != null }
                .associate { (k, v) -> k.lowercase() to (v.firstOrNull() ?: "") }
            val stream = try {
                conn.errorStream ?: conn.inputStream
            } catch (e: IOException) {
                null
            }
            val raw = stream?.use { it.readBytes() } ?: ByteArray(0)
            val body = if (headers["content-encoding"]?.lowercase()?.contains("gzip") == true) {
                try {
                    GZIPInputStream(ByteArrayInputStream(raw)).use { gz ->
                        val out = ByteArrayOutputStream()
                        gz.copyTo(out)
                        out.toByteArray()
                    }
                } catch (e: Exception) {
                    throw IllegalStateException("gzip 解压失败: ${e.message}", e)
                }
            } else {
                raw
            }
            SimpleResp(status, headers, String(body, Charsets.UTF_8))
        } finally {
            conn.disconnect()
        }
    } catch (e: SocketTimeoutException) {
        throw HttpTimeoutException("请求超时: ${e.message}", e)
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

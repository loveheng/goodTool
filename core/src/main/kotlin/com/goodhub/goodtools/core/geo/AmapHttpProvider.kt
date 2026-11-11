// 高德 Web 服务 REST 实现（移植自 lib/service/amap_http_provider.dart）：
// `GeoHttpProvider` 端口的**真实源**实现。
//
// 端口定义在 mcp/GeoProvider.kt（内核只认抽象），网络实现住本层，内核与 tools 层
// 零网络依赖（无头红线）。
//
// 错误口径（端口实现 fail-closed）：一律抛带机器码的 [GeoHttpException]，
// 由 geo 适配层转成 `geo.<action>: <code>` 错误——不返回空 Map、不以空列表兜底
// （禁静默降级）。
package com.goodhub.goodtools.core.geo

import com.goodhub.goodtools.core.http.SimpleHttp
import com.goodhub.goodtools.core.http.SimpleResp
import com.goodhub.goodtools.core.http.buildUri
import com.goodhub.goodtools.core.mcp.GeoHttpException
import com.goodhub.goodtools.core.mcp.GeoHttpProvider

/** 高德 REST 域名。 */
const val AMAP_REST_HOST = "restapi.amap.com"

/** 单次请求超时（毫秒；高德 Web 服务 P99 远低于此；Binder 侧另有原生 5s 兜底）。 */
const val AMAP_REQUEST_TIMEOUT_MS = 8_000L

/**
 * 高德 Web 服务 REST 实现：GET [host][path]，`key` 由 [keyReader] **每次请求懒读**。
 *
 * 懒读而非构造期读死，理由有二：
 * 1. 装配是同步的（Binder 入口无法挂起），把异步推到请求发生时装配面才能保持同步；
 * 2. 用户在设置里补填 Key 后**无需重建工具面**即生效。
 *
 * [keyReader] 返回 null/空串 ⇒ 抛 `ERR_AMAP_KEY_MISSING`（引导 UI 弹配置卡）。
 *
 * [host]/[port]/[scheme] 为**注入口**（生产走默认高德 HTTPS；单测注入本地
 * HttpServer 即可走通真实请求链路）。
 */
class AmapHttpProvider(
    private val keyReader: () -> String?,
    private val host: String = AMAP_REST_HOST,
    private val port: Int? = null,
    private val scheme: String = "https",
) : GeoHttpProvider {

    override fun get(path: String, query: Map<String, String>): Map<String, Any?> {
        val key = keyReader()
        if (key.isNullOrBlank()) {
            throw GeoHttpException("ERR_AMAP_KEY_MISSING", "高德 Web 服务 Key 未配置")
        }
        val url = buildUri(scheme, host, port, path, query + mapOf("key" to key))
        val resp: SimpleResp
        try {
            resp = SimpleHttp.get(url, AMAP_REQUEST_TIMEOUT_MS)
        } catch (e: com.goodhub.goodtools.core.http.HttpTimeoutException) {
            throw GeoHttpException("ERR_AMAP_TIMEOUT", "高德请求超时")
        } catch (e: Exception) {
            throw GeoHttpException("ERR_AMAP_NETWORK", "网络不可达：${e.message ?: e::class.simpleName}")
        }
        if (resp.status != 200) {
            throw GeoHttpException("ERR_AMAP_API", "高德返回 HTTP ${resp.status}")
        }
        val decoded: Any? = try {
            com.goodhub.goodtools.core.mcp.parseToPlain(resp.text)
        } catch (e: Exception) {
            throw GeoHttpException("ERR_AMAP_API", "高德响应不是合法 JSON")
        }
        if (decoded !is Map<*, *>) {
            throw GeoHttpException("ERR_AMAP_API", "高德响应不是 JSON 对象")
        }
        @Suppress("UNCHECKED_CAST")
        return decoded as Map<String, Any?>
    }
}

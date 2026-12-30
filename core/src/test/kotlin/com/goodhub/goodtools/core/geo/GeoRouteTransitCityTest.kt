// GeoRouteSub transit 缺 city 自动逆推单测（calculator 无关；geo.md「缺则内核自动逆推」承诺）。
// 三条：① regeo 逆推成功 → city 注入 direction 查询；② 逆推失败（city 空数组）→ 显式
// MISSING_ARGUMENT（不静默兜底）；③ regeo Key 缺失 → 机器码透传（真因优于笼统缺参）。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.mcp.GeoHttpException
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoRouteTransitCityTest {

    /** 记录请求路径与查询的假高德端点；按 path 分发 canned 响应。 */
    private class RecordingHttp(
        private val responses: Map<String, Map<String, Any?>>,
        private val failure: ((path: String) -> Nothing)? = null,
    ) : GeoHttpProvider {
        val calls = mutableListOf<Pair<String, Map<String, String>>>()

        override fun get(path: String, query: Map<String, String>): Map<String, Any?> {
            calls.add(path to query)
            failure?.invoke(path)
            return responses[path] ?: throw IllegalStateException("unexpected path: $path")
        }
    }

    private fun regeoBody(city: Any?): Map<String, Any?> = mapOf(
        "status" to "1",
        "regeocode" to mapOf("addressComponent" to mapOf("city" to city)),
    )

    private fun transitBody(): Map<String, Any?> = mapOf(
        "status" to "1",
        "route" to mapOf(
            "transits" to listOf(mapOf("distance" to "12000", "duration" to "3600")),
        ),
    )

    private val from = mapOf<Any?, Any?>("lat" to 39.9042, "lng" to 116.4074)
    private val to = mapOf<Any?, Any?>("lat" to 39.9842, "lng" to 116.3074)

    private fun routeParams(city: Any? = null): Map<String, Any?> =
        if (city == null) {
            mapOf("from" to from, "to" to to, "mode" to "transit")
        } else {
            mapOf("from" to from, "to" to to, "mode" to "transit", "city" to city)
        }

    @Test
    fun transitMissingCityDerivesFromReverse() {
        val http = RecordingHttp(
            mapOf("/v3/geocode/regeo" to regeoBody("北京市"), "/v3/direction/transit/integrated" to transitBody()),
        )
        val result = GeoRouteSub(http).execute(routeParams())
        assertTrue(!result.isError) { "expected success, got: ${result.errorMessage}" }
        val directionCall = http.calls.last { it.first == "/v3/direction/transit/integrated" }
        assertEquals("北京市", directionCall.second["city"])
    }

    @Test
    fun transitDerivationFailureStaysExplicitMissingArgument() {
        // 高德对无法识别城市的场景会把 city 返回为空数组——视为逆推失败。
        val http = RecordingHttp(mapOf("/v3/geocode/regeo" to regeoBody(emptyList<Any?>())))
        val result = GeoRouteSub(http).execute(routeParams())
        assertTrue(result.isError)
        assertEquals("MISSING_ARGUMENT", result.errorCode)
        assertTrue(result.errorMessage.orEmpty().contains("自动逆推"))
    }

    @Test
    fun transitDerivationApiFailureAlsoExplicitMissingArgument() {
        // 逆推调用抛异常（如未 mock 路径 / 网络失败）同样收敛为显式缺参——不透传中间态机器码。
        val http = RecordingHttp(emptyMap()) { throw GeoHttpException("ERR_AMAP_API", "未被 mock 的路径") }
        val result = GeoRouteSub(http).execute(routeParams())
        assertTrue(result.isError)
        assertEquals("MISSING_ARGUMENT", result.errorCode)
        assertTrue(result.errorMessage.orEmpty().contains("geo_reverse"))
    }

    @Test
    fun explicitCityStillWinsOverDerivation() {
        val http = RecordingHttp(mapOf("/v3/direction/transit/integrated" to transitBody()))
        val result = GeoRouteSub(http).execute(routeParams(city = "上海市"))
        assertTrue(!result.isError) { "expected success, got: ${result.errorMessage}" }
        // 显式传 city 时不应发生 regeo 逆推调用。
        assertTrue(http.calls.none { it.first == "/v3/geocode/regeo" })
        assertEquals("上海市", http.calls.last().second["city"])
    }
}

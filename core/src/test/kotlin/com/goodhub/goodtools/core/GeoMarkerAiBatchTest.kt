// trip-plan AI 链路验证（§差异化①）：模拟 AI 视角批量建标——游记文字 → 解析地点 →
// 经 CategoryTool.call（MCP 工具面）批量 marker_add → marker_list 验证 → 去重提示。
// 这是本仓独有差异化（本地优先 + AI 可读写）的机械验收：AI 经工具面读写标记，全程 headless。
package com.goodhub.goodtools.core

import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.McpToolFace
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoMarkerAiBatchTest {

    private fun buildFace() = buildDefaultToolFace(
        kv = InMemoryKv(),
        gateway = CommandGateway(),
    )

    /** AI 视角工具调用：tools/call → CategoryToolFace.call；返回 content 里的 text 与 isError。
     *  契约形状：{action, params: {...}} 嵌套（CategoryToolFace.call 取 args["params"]）。 */
    private fun call(face: McpToolFace, action: String, params: Map<String, Any?>): Pair<Boolean, String> {
        val result = face.call("geo", mapOf("action" to action, "params" to params))
        @Suppress("UNCHECKED_CAST")
        val content = result["content"] as? List<Map<String, Any?>> ?: emptyList()
        val text = content.firstOrNull()?.get("text")?.toString() ?: ""
        return (result["isError"] != true) to text
    }

    @Test
    fun `AI 批量建标——游记解析三地点全链路落库并可检索`() {
        val face = buildFace()

        // 模拟 AI 从游记解析出的 3 个地点（名称 + 坐标）。
        val spots = listOf(
            Triple("锦里古街", 30.6570, 104.0430),
            Triple("宽窄巷子", 30.6600, 104.0500),
            Triple("杜甫草堂", 30.6600, 104.0300),
        )

        // AI 侧批量 marker_add（经 MCP 工具面 W 档门禁派发）。
        for ((name, lat, lng) in spots) {
            val (ok, text) = call(face, "marker_add", mapOf("name" to name, "lat" to lat, "lng" to lng, "category" to "SCENIC"))
            assertTrue(ok, "批量建标失败：$text")
        }

        // marker_list 检索：3 条全在。
        val (_, listText) = call(face, "marker_list", emptyMap())
        for ((name, _, _) in spots) {
            assertTrue(listText.contains(name), "marker_list 应含 $name")
        }
    }

    @Test
    fun `AI 重复建标命中去重提示但可 force 放行`() {
        val face = buildFace()
        val (_, t1) = call(face, "marker_add", mapOf("name" to "锦里", "lat" to 30.6570, "lng" to 104.0430, "category" to "SCENIC"))
        assertTrue(t1.contains("锦里"), "首次建标应成功：$t1")

        val (ok2, t2) = call(face, "marker_add", mapOf("name" to "锦里", "lat" to 30.6570, "lng" to 104.0430, "category" to "SCENIC"))
        assertTrue(!ok2 && t2.contains("MARKER_DUPLICATE_HINT"), "重复建标应命中去重提示：$t2")

        val (ok3, t3) = call(face, "marker_add", mapOf("name" to "锦里", "lat" to 30.6570, "lng" to 104.0430, "category" to "SCENIC", "force" to true))
        assertTrue(ok3, "force 后应放行：$t3")
    }

    @Test
    fun `AI 经 marker_list 按类别过滤检索`() {
        val face = buildFace()
        call(face, "marker_add", mapOf("name" to "火锅店", "lat" to 30.0, "lng" to 120.0, "category" to "FOOD"))
        call(face, "marker_add", mapOf("name" to "草堂", "lat" to 30.1, "lng" to 120.1, "category" to "SCENIC"))

        val (_, text) = call(face, "marker_list", mapOf("category" to "FOOD"))
        assertTrue(text.contains("火锅店") && !text.contains("草堂"), "FOOD 过滤应只含火锅店")
    }

    @Test
    fun `assembly 后用户侧 marker_add 已登记（弹框化录入复现）`() {
        val gw = CommandGateway()
        val face = buildDefaultToolFace(kv = InMemoryKv(), gateway = gw)
        val r = gw.dispatchUser(
            com.goodhub.goodtools.core.action.Command(
                "marker_add",
                mapOf("name" to "复现点", "lat" to 30.0, "lng" to 120.0, "category" to "OTHER"),
            ),
        )
        assertTrue(r.ok, "用户侧 marker_add 应已登记：${r.errorCode} ${r.message}")
    }
}

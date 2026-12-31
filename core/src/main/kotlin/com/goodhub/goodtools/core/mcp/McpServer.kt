// 内嵌 MCP 服务：Streamable HTTP（POST /mcp，application/json 单响应）。
// 移植自 lib/mcp/mcp_server.dart。自拾贝原样搬运（schedule-app.md §12），
// 仅替换 serverInfo 与 instructions。
// v1 不做服务端主动推送：GET/DELETE 返回 405；也不签发会话 id（规范允许 MAY，
// 无状态更简单，桌面桥与直连客户端都不依赖会话）。
// 内核纯 JVM：业务依赖经 [McpToolFace] 端口注入，不沾业务模型。
package com.goodhub.goodtools.core.mcp

import java.util.concurrent.CopyOnWriteArrayList

/** 工具调用事件（内核侧吐；UI 侧经类型化端口订阅，守无头红线）。 */
data class McpCallEvent(
    /** 被调用的工具名（领域网关的域工具名）。 */
    val name: String,
    /** 毫秒时间戳（epoch）。 */
    val ts: Long,
    /** 耗时（毫秒）。 */
    val elapsedMs: Long,
    /** 是否成功（由工具面结果的 `isError` 唯一派生）。 */
    val ok: Boolean,
)

class McpServer(
    /** 工具面端口（宿主注入；本 app = tool_face_assembly 装配的领域网关）。 */
    private val toolFace: McpToolFace,
    /** 返回当前生效 token；为空表示关闭鉴权。 */
    private val tokenProvider: () -> String?,
    /** initialize 返回的 instructions；非空时覆盖内置文案（配置热更入口）。 */
    private val instructionsProvider: (() -> String?)? = null,
) {
    /** 传输层鉴权口（对齐 Dart 侧 `server.tokenProvider()`）。 */
    fun currentToken(): String? = tokenProvider()

    /** 工具调用事件监听器（Dart 侧 broadcast Stream 的 JVM 同步对应物）。 */
    fun interface CallListener {
        fun onCall(event: McpCallEvent)
    }

    /** 工具调用事件（内核侧吐事件，UI 侧接监听器；随 [close] 清空）。 */
    private val listeners = CopyOnWriteArrayList<CallListener>()

    fun addCallListener(l: CallListener) {
        listeners.add(l)
    }

    fun removeCallListener(l: CallListener) {
        listeners.remove(l)
    }

    private fun emitCall(name: String, elapsedMs: Long, ok: Boolean) {
        if (closed) return
        val event = McpCallEvent(
            name = name,
            ts = System.currentTimeMillis(),
            elapsedMs = elapsedMs,
            ok = ok,
        )
        for (l in listeners) l.onCall(event)
    }

    /** 传输无关：输入 JSON-RPC 请求体，输出响应体字符串。
     * 通知（id==null）返回空串，由传输层决定回 202。
     */
    fun handleJsonRpc(rawBody: String): String {
        val msg: Any? = try {
            parseToPlain(rawBody)
        } catch (e: Exception) {
            return encode(rpcError(null, ERR_PARSE, "JSON 解析失败"))
        }
        if (msg !is Map<*, *>) {
            return encode(rpcError(null, ERR_INVALID_REQUEST, "仅支持单条 JSON-RPC 消息"))
        }
        val m = msg.asMapOfStrings()
        val method = m["method"]
        val id = m["id"]
        if (id == null) return "" // 通知：无需应答
        if (method !is String) {
            return encode(rpcError(id, ERR_INVALID_REQUEST, "缺少 method"))
        }
        return try {
            val result = dispatch(method, m["params"])
            encode(linkedMapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
        } catch (e: McpRpcError) {
            encode(linkedMapOf<String, Any?>("jsonrpc" to "2.0", "id" to id, "error" to e.toMap()))
        } catch (e: Exception) {
            encode(rpcError(id, ERR_INTERNAL, "工具执行失败: $e"))
        }
    }

    private fun dispatch(method: String, params: Any?): Any? = when (method) {
        "initialize" -> {
            val p = params.asParams()
            linkedMapOf<String, Any?>(
                "protocolVersion" to McpProtocol.negotiate(p["protocolVersion"]),
                "capabilities" to linkedMapOf<String, Any?>(
                    "tools" to linkedMapOf<String, Any?>("listChanged" to false),
                ),
                "serverInfo" to linkedMapOf<String, Any?>(
                    "name" to SERVER_NAME,
                    "version" to SERVER_VERSION,
                ),
                "instructions" to (instructionsProvider?.invoke() ?: BUILTIN_INSTRUCTIONS),
            )
        }
        "ping" -> linkedMapOf<String, Any?>()
        "tools/list" -> linkedMapOf<String, Any?>("tools" to toolFace.schemas())
        "tools/call" -> {
            val p = params.asParams()
            val name = p["name"]
            if (name !is String) throw McpRpcError(ERR_INVALID_PARAMS, "缺少 tool name")
            val args = (p["arguments"] as? Map<*, *>)?.asMapOfStrings() ?: linkedMapOf()
            // 透传工具面产出的完整 result（含 isError）——内核不再硬编码 false，
            // 否则含"错误"字样的失败文本会被客户端当作成功（standards §3.3 G4）。
            // 内核**不按工具名做业务特例**（S8 收尾）：任何业务语义由工具面自行承载。
            val start = System.nanoTime()
            try {
                val result = toolFace.call(name, args)
                val elapsedMs = (System.nanoTime() - start) / 1_000_000
                emitCall(name, elapsedMs, ok = result["isError"] != true)
                result
            } catch (e: Exception) {
                val elapsedMs = (System.nanoTime() - start) / 1_000_000
                emitCall(name, elapsedMs, ok = false)
                throw e
            }
        }
        "resources/list" -> linkedMapOf<String, Any?>("resources" to emptyList<Map<String, Any?>>())
        // prompts 先空实现（functional-spec §1 M1）：SOP 四流程 M3 随 playbook 内容同源实装
        "prompts/list" -> linkedMapOf<String, Any?>("prompts" to emptyList<Map<String, Any?>>())
        else -> throw McpRpcError(ERR_METHOD_NOT_FOUND, "未知方法: $method")
    }

    private fun rpcError(id: Any?, code: Int, message: String): Map<String, Any?> =
        linkedMapOf(
            "jsonrpc" to "2.0",
            "id" to id,
            "error" to linkedMapOf<String, Any?>("code" to code, "message" to message),
        )

    private var closed = false

    /** 释放内核持有的资源（调用事件监听器）。
     *
     *  **幂等**（standards §7.2）：重复调用不抛；释放唯一入口 = owner 调本方法。
     */
    fun close() {
        closed = true
        listeners.clear()
    }

    companion object {
        /** 线级对外标识（MCP `serverInfo`）：跟随本 app 包名与版本，勿留模板项目名。 */
        const val SERVER_NAME = "goodtools"
        const val SERVER_VERSION = "0.1.0"

        @Suppress("UNCHECKED_CAST")
        private fun Map<*, *>.asMapOfStrings(): Map<String, Any?> =
            this as? Map<String, Any?> ?: entries.associate { (k, v) -> k.toString() to v }

        @Suppress("UNCHECKED_CAST")
        private fun Any?.asParams(): Map<String, Any?> =
            (this as? Map<String, Any?>) ?: linkedMapOf()

        /** 政策精华（§7 行为层第一层）：每次 initialize 必读。 */
        val BUILTIN_INSTRUCTIONS =
            "你是「拾光」的排程师。拾光是用户本地持有的日程台账：App=台账+裁判（存储/状态机/机械校验），" +
                "你=排程师（读数据、权衡、提案），人=终审（确认/否决/微调）。\n" +
                "政策精华：\n" +
                "1. 用户输入的是概念，日程装的是行动——只排叶子行动（动词开头、一次能做完、时长明确），不排概念；" +
                "父计划被要求排期时先下钻/先拆解。\n" +
                "2. 排程前必须到达明确态（spec 非空且无未决 open_items）；有未决问题先澄清" +
                "（单轮最多 2–3 问、先时间后细节；≤30 分钟或琐事类免澄清，直接给叶子行动）。\n" +
                "3. 和平条款：human 块与 pinned 块是不可穿透的固定占用，必须绕行；" +
                "propose_schedule 只替换你自己的未确认提案块。\n" +
                "4. 先读后排：propose_schedule 前必须先 get_schedule 读当天 human/pinned 分布与空窗；" +
                "被拒时按逐条 reason 修正整单重试，或把块放进返回的 available_free_windows。\n" +
                "5. update_plan 等 version 冲突时，直接在错误返回的 latest 快照上合并你的修改重试，不要重拉。\n" +
                "6. MCP 第一定律：永远假设用户的生活处于布朗运动中。排程不是为了占满时间，" +
                "而是为了在混乱的洪流中，用最低的认知摩擦，为用户捞起一颗珍珠。\n" +
                "7. 设置修改权限边界：你可经 update_settings 改动数值类键与 today_energy（今日电量档）；" +
                "但 user_rules（显式偏好）、weather_location（城市）、exceptions（例外日）、identity_prompt" +
                "（身份画像）、theme_mode（外观）仅用户本人在 app「设置」页自设，你无权写入（会被拒）。" +
                "当你判断这些用户自设键确实需要调整时，不要在回复里含糊带过，也不要尝试写入——" +
                "请明确、具体地建议用户：「建议你在 app 设置页修改 XX（原因：…）」，由用户决断。\n" +
                "8. 本服务除日程台账外还挂载四大工具域，可经 tools/list 查看并直接调用：" +
                "math_utility 计算（表达式求值、单位换算）；system_pim 日历（事件增删改查、日期与时区解析，农历类显式 fail-closed）；" +
                "geo 地理（定位、地理编码、POI、路径、静态图、测距、标注与轨迹）；weather 天气（城市实况与预报）。" +
                "全部数据存于用户本地设备；各 action 的参数以 tools/list 返回的 schema 为准。"
    }
}

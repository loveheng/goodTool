// JSON-RPC 2.0 / MCP 协议常量与小工具（自拾贝原样搬运，schedule-app.md §12）。
// 移植自 lib/mcp/jsonrpc.dart。
// 参考：MCP 规范 2025-06-18（Streamable HTTP），兼容 2025-03-26。
package com.goodhub.goodtools.core.mcp

/** JSON-RPC 错误码。 */
const val ERR_PARSE = -32700
const val ERR_INVALID_REQUEST = -32600
const val ERR_METHOD_NOT_FOUND = -32601
const val ERR_INVALID_PARAMS = -32602
const val ERR_INTERNAL = -32603

object McpProtocol {
    const val latestVersion = "2025-06-18"
    val supportedVersions = listOf("2025-06-18", "2025-03-26", "2024-11-05")

    /** 客户端请求版本在支持列表内则原样回显，否则回我们最新版（规范要求的行为）。 */
    fun negotiate(requested: Any?): String {
        val v = requested as? String
        return if (v != null && v in supportedVersions) v else latestVersion
    }
}

class McpRpcError(
    val code: Int,
    override val message: String,
    val data: Any? = null,
) : Exception(message) {
    fun toMap(): Map<String, Any?> = buildMap {
        put("code", code)
        put("message", message)
        if (data != null) put("data", data)
    }
}

fun isNotification(m: Map<String, Any?>): Boolean =
    m["id"] == null && m["method"] is String

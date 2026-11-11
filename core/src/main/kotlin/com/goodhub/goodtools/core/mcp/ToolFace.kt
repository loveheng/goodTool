// MCP 内核工具面端口（依赖反转接缝，移植自 lib/mcp/tool_face.dart）：内核
// McpServer 不直接依赖 Repository / 业务工具面，宿主 app 经本端口注入 schemas
// 与执行器。模板侧：新 app 实现本接口即可起 MCP 服务。
//
// **JVM 同步化**：Dart 侧 call 返回 Future（dart:async）；:core 为纯 JVM 同步
// 内核，端口一律同步签名（模块 #6 同一裁决；真实阻塞由装配方移出主线程）。
package com.goodhub.goodtools.core.mcp

interface McpToolFace {
    /** tools/list 返回的工具 schema 列表。 */
    fun schemas(): List<Map<String, Any?>>

    /**
     * tools/call 单工具执行；返回**完整 result 对象**——
     * `{'content': [...], 'isError': bool}`（MCP `CallToolResult` 形状）。
     *
     * `isError` 是**结果顶层字段**，绝不能塞进 Content 项（Content 只有
     * `type`/`text`）；内核 `McpServer` 只透传本 map，不再二次赋值
     * （standards §3.3 G4：`isError = !success` 唯一派生）。
     */
    fun call(name: String, args: Map<String, Any?>): Map<String, Any?>
}

// 计算器草稿台 UI 适配层：读经 Repository（R5），写经 CommandGateway（R1）。
// 对齐旧版 lib/ui_ports/draft_port.dart：草稿是用户本人的纸面（UI 会话态），
// 写入走 `user_save_draft` 用户命令（AI 不可经 MCP 工具面触达）；读不直连 KV。
//
// 内容口径：各块单行文本以 \n 连接（块本身 maxLines:1，\n 无损，不涉 JSON
// 编解码——R2 免检）。纯 Kotlin，可 headless 单测。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.SettingsRepository

class DraftPort(
    private val repository: SettingsRepository,
    private val gateway: CommandGateway,
) {
    /** 读已保存草稿；从未保存过返回 null（调用方据此判断首启播种示例）。 */
    fun read(): String? = repository.read(SettingsKeys.calculatorDraft)

    /** 保存草稿内容（全量覆盖式——草稿台就是单文档纸面）。 */
    fun save(content: String) = gateway.dispatchUser(Command("user_save_draft", mapOf("content" to content)))
}

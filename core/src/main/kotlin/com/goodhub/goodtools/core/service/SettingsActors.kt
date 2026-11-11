// 用户设置 Actor，移植自 lib/service/settings_actors.dart。
// 纪律同日历 W 档 Actor：校验在 Actor 内（必填/枚举/取值域），失败回结构化
// 机器码 + suggestion；写后回最新快照（standards §5.2），不回 void；
// 凭证零明文留痕（standards §6.1）：快照只带「是否已配置 + 掩码尾号」。
// 与 AI 侧 Actor 物理隔离：登记在 CommandGateway 用户侧注册表，AI 不可触达。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import com.goodhub.goodtools.core.mcp.SettingsKeys

class SettingsActors(private val repository: SettingsRepository) {

    /** 登记进用户侧注册表（AI 不可触达）。 */
    fun register(gateway: CommandGateway) {
        gateway.registerUser("user_set_api_key", ::setApiKey)
        gateway.registerUser("user_set_privacy_switch", ::setPrivacySwitch)
        gateway.registerUser("user_set_identity_profile", ::setIdentityProfile)
        gateway.registerUser("user_set_setting", ::setSetting)
        gateway.registerUser("user_save_draft", ::saveDraft)
        gateway.registerUser("user_set_home_pinned_domain", ::setHomePinnedDomain)
    }

    /** 保存计算器草稿台内容（UI 会话态持久化，非设置项）。
     * 写后回写入确认（content 原文行数）。
     */
    fun saveDraft(cmd: Command): UserCommandResult {
        val content = cmd.payload["content"]
        if (content !is String) {
            return UserCommandResult.failure(
                "DRAFT_CONTENT_INVALID",
                "缺少必填参数 content（字符串，各块以 \\n 连接）",
                suggestion = "content 取草稿台全部块文本的 \\n 拼接",
            )
        }
        repository.kv.settingsSet(mapOf(SettingsKeys.calculatorDraft to content))
        return UserCommandResult.success(
            linkedMapOf<String, Any?>("saved" to true, "lines" to content.split("\n").size),
        )
    }

    /** 设置首页快捷方式钉住的域（值 = AppDomain 枚举名）。
     * 能力页是唯一写入口（用户本人自决）；写后回最新快照（standards §5.2）。
     */
    fun setHomePinnedDomain(cmd: Command): UserCommandResult {
        val domain = cmd.payload["domain"]
        if (domain !is String || domain.trim().isEmpty()) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少 domain",
                suggestion = "domain 取 AppDomain 枚举名",
            )
        }
        val name = domain.trim()
        if (name !in HOME_PINNED_DOMAINS) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "未知域：$name",
                suggestion = "可选域：${HOME_PINNED_DOMAINS.joinToString(" / ")}",
            )
        }
        repository.kv.settingsSet(mapOf(SettingsKeys.homePinnedDomain to name))
        return UserCommandResult.success(repository.readSnapshot())
    }

    /** 设置后端 API Key：provider ∈ {amap, qweather}。
     * 空串 = **清除**（两个后端 Provider 均把空串视为未配置）。
     */
    fun setApiKey(cmd: Command): UserCommandResult {
        val provider = cmd.payload["provider"]
        if (provider !is String || provider.trim().isEmpty()) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少 provider",
                suggestion = "请在 App 设置页选择要配置的厂商",
            )
        }
        val keyName = when (provider.trim()) {
            "amap" -> SettingsKeys.amapWebKey
            "qweather" -> SettingsKeys.qweatherKey
            else -> null
        }
        if (keyName == null) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "未知 provider：$provider",
                suggestion = "provider 仅支持 amap / qweather",
            )
        }
        val key = cmd.payload["key"]
        if (key !is String) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少 key")
        }

        val values = mutableMapOf(keyName to key.trim())
        // 高德静态图数字签名密钥是独立可选项（防 INVALID_USER_SCODE）。
        if (keyName == SettingsKeys.amapWebKey) {
            (cmd.payload["secret"] as? String)?.let { values[SettingsKeys.amapSecret] = it.trim() }
        }
        repository.kv.settingsSet(values)
        return UserCommandResult.success(repository.readSnapshot())
    }

    /** 设置脱敏开关（日程敏感字段过滤 / 模糊定位）。 */
    fun setPrivacySwitch(cmd: Command): UserCommandResult {
        val key = cmd.payload["key"]
        if (key !is String || key.trim().isEmpty()) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少 key",
                suggestion = "可选开关：${SettingsKeys.privacySwitchKeys.joinToString(" / ")}",
            )
        }
        val name = key.trim()
        if (name !in SettingsKeys.privacySwitchKeys) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "未知开关：$name",
                suggestion = "可选开关：${SettingsKeys.privacySwitchKeys.joinToString(" / ")}",
            )
        }
        val enabled = cmd.payload["enabled"]
        if (enabled !is Boolean) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少 enabled（布尔）")
        }
        return applySwitch(name, enabled)
    }

    /** 设置用户身份画像（拼进 MCP 系统提示词）。 */
    fun setIdentityProfile(cmd: Command): UserCommandResult {
        val text = cmd.payload["text"]
        if (text !is String) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少 text")
        }
        repository.kv.settingsSet(mapOf(SettingsKeys.identityPrompt to text.trim()))
        return UserCommandResult.success(repository.readSnapshot())
    }

    /** 设置非凭证类可读键（白名单：SettingsKeys.plainReadableKeys）。
     * 空串 = 清除（视为未配置）。与 setApiKey（凭证类）分工，本命令不碰任何凭证。
     */
    fun setSetting(cmd: Command): UserCommandResult {
        val key = cmd.payload["key"]
        if (key !is String || key.trim().isEmpty()) {
            return UserCommandResult.failure(
                "MISSING_ARGUMENT",
                "缺少 key",
                suggestion = "可选键：${SettingsKeys.plainReadableKeys.joinToString(" / ")}",
            )
        }
        val name = key.trim()
        if (name !in SettingsKeys.plainReadableKeys) {
            return UserCommandResult.failure(
                "INVALID_ARGUMENT",
                "不可经此写入的键：$name",
                suggestion = "仅允许：${SettingsKeys.plainReadableKeys.joinToString(" / ")}",
            )
        }
        val value = cmd.payload["value"]
        if (value !is String) {
            return UserCommandResult.failure("MISSING_ARGUMENT", "缺少 value（字符串）")
        }
        repository.kv.settingsSet(mapOf(name to value.trim()))
        return UserCommandResult.success(repository.readSnapshot())
    }

    private fun applySwitch(name: String, enabled: Boolean): UserCommandResult {
        repository.kv.settingsSet(mapOf(name to if (enabled) "1" else "0"))
        return UserCommandResult.success(repository.readSnapshot())
    }

    companion object {
        /** 首页快捷钉选的合法域集（= AppDomain 枚举名；未设置时的渲染层默认域属 UI 口径）。 */
        val HOME_PINNED_DOMAINS = listOf("calculator", "calendar", "geo", "weather")
    }
}

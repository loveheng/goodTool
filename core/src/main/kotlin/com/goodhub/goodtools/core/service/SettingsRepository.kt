// 用户设置读聚合层，移植自 lib/repository/settings_repository.dart（R5 落点）。
// UI 与未来其他前端经此读用户设置，不直连 SettingsKv；
// 写路径不在此——写必走 CommandGateway（R1），由 SettingsActors 承担。
// JVM 同步化。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.ics.piiMaskEnabledBy
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.SettingsKeys

/** 用户设置快照（类型化；**凭证不回显明文**）。 */
data class UserSettingsSnapshot(
    /** 凭证键 → 是否已配置。 */
    val credentialConfigured: Map<String, Boolean>,
    /** 凭证键 → 掩码（只露尾 4 位）。 */
    val credentialMasked: Map<String, String>,
    /** 脱敏开关当前值（mask_pii 保护性缺省开）。 */
    val switches: Map<String, Boolean>,
    /** 非凭证可读键当前值。 */
    val plainValues: Map<String, String>,
    /** 用户身份画像（拼进 MCP 系统提示词）。 */
    val identityPrompt: String?,
    /** 首页钉选域（AppDomain 枚举名）。 */
    val homePinnedDomain: String?,
)

class SettingsRepository(val kv: SettingsKv) {

    /** 读单个键（内部/工具用；UI 侧优先读快照）。 */
    fun read(key: String): String? = kv.settingsGet(key)

    /** 读当前用户设置快照（类型化；**凭证不回显明文**）。 */
    fun readSnapshot(): UserSettingsSnapshot {
        val configured = LinkedHashMap<String, Boolean>()
        val masked = LinkedHashMap<String, String>()
        for (key in SettingsKeys.credentialKeys) {
            val value = kv.settingsGet(key)
            val has = !value.isNullOrBlank()
            configured[key] = has
            masked[key] = if (has) maskCredential(value.trim()) else ""
        }

        val switches = LinkedHashMap<String, Boolean>()
        for (key in SettingsKeys.privacySwitchKeys) {
            val raw = kv.settingsGet(key)
            // U12a：脱敏开关为**保护性缺省开**（未设置 = 开）——开关只允许用户显式放松。
            // 其余开关（模糊定位）维持 opt-in 语义：未设置 = 关。
            switches[key] = if (key == SettingsKeys.privacyMaskPii) {
                piiMaskEnabledBy(raw)
            } else {
                raw == "1"
            }
        }

        val plain = LinkedHashMap<String, String>()
        for (key in SettingsKeys.plainReadableKeys) {
            val value = kv.settingsGet(key)
            if (!value.isNullOrBlank()) plain[key] = value.trim()
        }

        val identity = kv.settingsGet(SettingsKeys.identityPrompt)
        val homePinned = kv.settingsGet(SettingsKeys.homePinnedDomain)
        return UserSettingsSnapshot(
            credentialConfigured = configured,
            credentialMasked = masked,
            switches = switches,
            plainValues = plain,
            identityPrompt = identity?.trim()?.takeIf { it.isNotEmpty() },
            homePinnedDomain = homePinned?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
}

/** 凭证掩码：只露尾 4 位（不足 4 位全掩）——standards §6.1 凭证零明文留痕。 */
fun maskCredential(value: String): String =
    if (value.length <= 4) "...." else "....${value.substring(value.length - 4)}"

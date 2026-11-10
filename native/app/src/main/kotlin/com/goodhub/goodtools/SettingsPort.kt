// 设置页类型化端口（对齐 ui_ports 接缝）：UI 只碰类型化快照与结果，
// 写一律组装命令交 CommandGateway.dispatchUser（唯一写入口，AI 侧注册表物理分离），
// 读一律经 SettingsRepository（不直连 KV）。本类纯 Kotlin，可 headless 单测。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.SettingsRepository
import com.goodhub.goodtools.core.service.UserSettingsSnapshot

/** 写结果：把网关的类型化结果收敛成 UI 可直接消费的形状（含写后最新快照）。 */
data class SettingsWriteResult(
    val ok: Boolean,
    val snapshot: UserSettingsSnapshot,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

class SettingsPort(
    private val gateway: CommandGateway,
    private val repository: SettingsRepository,
) {
    /** 读快照（凭证零明文：只回显「已配置 + 掩码尾号」）。 */
    fun snapshot(): UserSettingsSnapshot = repository.readSnapshot()

    fun setAmapKey(key: String, secret: String? = null): SettingsWriteResult = write(
        "user_set_api_key",
        mapOf("provider" to "amap", "key" to key, "secret" to secret),
    )

    fun setQweatherKey(key: String): SettingsWriteResult = write(
        "user_set_api_key",
        mapOf("provider" to "qweather", "key" to key),
    )

    fun setQweatherHost(host: String): SettingsWriteResult = write(
        "user_set_setting",
        mapOf("key" to SettingsKeys.qweatherHost, "value" to host),
    )

    fun setIdentityProfile(text: String): SettingsWriteResult = write(
        "user_set_identity_profile",
        mapOf("text" to text),
    )

    fun setPrivacySwitch(key: String, enabled: Boolean): SettingsWriteResult = write(
        "user_set_privacy_switch",
        mapOf("key" to key, "enabled" to enabled),
    )

    fun setHomePinnedDomain(domain: String): SettingsWriteResult = write(
        "user_set_home_pinned_domain",
        mapOf("domain" to domain),
    )

    private fun write(name: String, payload: Map<String, Any?>): SettingsWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        // Actor 写后回快照（standards §5.2）；失败或非快照载荷时回读，保证 UI 与存储一致。
        val snapshot = result.data as? UserSettingsSnapshot ?: repository.readSnapshot()
        return SettingsWriteResult(
            ok = result.ok,
            snapshot = snapshot,
            errorCode = result.errorCode,
            message = result.message,
            suggestion = result.suggestion,
        )
    }
}

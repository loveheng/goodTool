// 设置页类型化端口（对齐 ui_ports 接缝）：UI 只碰类型化快照与结果，
// 写一律组装命令交 CommandGateway.dispatchUser（唯一写入口，AI 侧注册表物理分离），
// 读一律经 SettingsRepository（不直连 KV）。本类纯 Kotlin，可 headless 单测。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.calendar.CalendarFeed
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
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

/** ICS 订阅源写结果：命令回写的是 feed 信息而非设置快照，独立成形状。 */
data class FeedWriteResult(
    val ok: Boolean,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
)

class SettingsPort(
    private val gateway: CommandGateway,
    private val repository: SettingsRepository,
    /** ICS 订阅源读取面（`calendar_refresh` 的真实同步入口）；null 时订阅仍可写，同步 fail-closed。 */
    private val feeds: CalendarFeedProvider? = null,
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

    /** 读 ICS 订阅源列表（读走 CalendarFeedProvider，不直连 KV）。 */
    fun feedsList(): List<CalendarFeed> = feeds?.feeds().orEmpty()

    fun subscribeFeed(url: String, name: String?): FeedWriteResult =
        feedWrite("calendar_subscribe", mapOf("url" to url, "name" to name))

    fun unsubscribeFeed(feedId: String): FeedWriteResult =
        feedWrite("calendar_unsubscribe", mapOf("feedId" to feedId))

    fun refreshFeed(feedId: String?): FeedWriteResult =
        feedWrite("calendar_refresh", mapOf("feedId" to feedId))

    /** ICS 命令回写 feed 信息而非快照，与 [write] 分形状收敛（命令名 = action 名）。 */
    private fun feedWrite(name: String, payload: Map<String, Any?>): FeedWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        return FeedWriteResult(
            ok = result.ok,
            errorCode = result.errorCode,
            message = result.message,
            suggestion = result.suggestion,
        )
    }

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

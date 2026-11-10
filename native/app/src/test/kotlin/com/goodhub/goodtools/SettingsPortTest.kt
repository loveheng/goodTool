// 设置端口写路径回归：写必须经用户侧网关、凭证不落普通 KV、失败 fail-closed。
// 纯 JVM（无 Android Context / 无设备），与 :core 的 Actor 行为解耦验证接缝。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.InMemorySecretStore
import com.goodhub.goodtools.core.mcp.SecretAwareKv
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.SettingsActors
import com.goodhub.goodtools.core.service.SettingsRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SettingsPortTest {

    private class Fixture {
        val plain = InMemoryKv()
        val secrets = InMemorySecretStore()
        val kv = SecretAwareKv(plain, secrets)
        val repository = SettingsRepository(kv)
        val gateway = CommandGateway()
        val port = SettingsPort(gateway, repository)
    }

    private fun wired(): Fixture = Fixture().also {
        SettingsActors(it.repository).register(it.gateway)
    }

    @Test
    fun `凭证写经用户网关且不落普通 KV`() {
        val f = wired()
        val result = f.port.setAmapKey("abcd1234", "sec-9")
        assertTrue(result.ok)
        assertTrue(result.snapshot.credentialConfigured[SettingsKeys.amapWebKey] == true)
        assertEquals("....1234", result.snapshot.credentialMasked[SettingsKeys.amapWebKey])
        assertNull(f.plain.settingsGet(SettingsKeys.amapWebKey))
        assertEquals("abcd1234", f.secrets.read(SettingsKeys.amapWebKey))
        assertEquals("sec-9", f.secrets.read(SettingsKeys.amapSecret))
    }

    @Test
    fun `未登记命令 fail-closed 且快照不变`() {
        val f = Fixture()
        val result = f.port.setAmapKey("x")
        assertFalse(result.ok)
        assertEquals("USER_COMMAND_NOT_REGISTERED", result.errorCode)
        assertFalse(result.snapshot.credentialConfigured[SettingsKeys.amapWebKey] == true)
        assertNull(f.plain.settingsGet(SettingsKeys.amapWebKey))
    }

    @Test
    fun `隐私开关与 Host 写入回最新快照`() {
        val f = wired()
        val host = f.port.setQweatherHost("abc.qweather.com")
        assertTrue(host.ok)
        assertEquals("abc.qweather.com", host.snapshot.plainValues[SettingsKeys.qweatherHost])
        val sw = f.port.setPrivacySwitch(SettingsKeys.privacyMaskPii, false)
        assertTrue(sw.ok)
        assertFalse(sw.snapshot.switches[SettingsKeys.privacyMaskPii] ?: true)
    }

    @Test
    fun `未知 provider 由 Actor 拒绝`() {
        val f = wired()
        val res = f.gateway.dispatchUser(
            Command("user_set_api_key", mapOf("provider" to "unknown", "key" to "k")),
        )
        assertFalse(res.ok)
        assertEquals("INVALID_ARGUMENT", res.errorCode)
    }
}

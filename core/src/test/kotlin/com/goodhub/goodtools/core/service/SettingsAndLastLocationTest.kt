// 上次定位点持久化链路测试，移植自 test/geo_last_location_port_test.dart：
// GeoLastLocationPort → user_geo_save_last_location（用户侧网关）→
// Actor 校验落盘 → SettingsRepository 读回。全程 InMemoryKv，无设备可跑。
// 另补 SettingsActors / SettingsRepository / maskCredential 基线用例
// （settings_actors 无独立 Dart 测试，行为口径以 ui_console_test 引用为准）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.ports.GeoLastLocationPort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SettingsAndLastLocationTest {

    private fun newPort(): Triple<InMemoryKv, SettingsRepository, GeoLastLocationPort> {
        val kv = InMemoryKv()
        val repository = SettingsRepository(kv)
        val gateway = CommandGateway()
        GeoLastLocationActor(kv).register(gateway)
        return Triple(kv, repository, GeoLastLocationPort(repository, gateway))
    }

    // ------------------------------------------------------------------
    // GeoLastLocationPort（上次定位点链路）
    // ------------------------------------------------------------------

    @Test
    fun `定位点 - 写读闭环 save 后 read 回同坐标`() {
        val (kv, _, port) = newPort()
        val result = port.save(31.2304, 121.4737)
        assertTrue(result.ok)

        val last = port.read()
        assertEquals(31.2304, last!!.lat)
        assertEquals(121.4737, last.lng)
        assertEquals("31.2304,121.4737", kv.settingsGet(SettingsKeys.geoLastLocation))
    }

    @Test
    fun `定位点 - 未定位过 read 回 null（首启保持占位中心）`() {
        val (_, _, port) = newPort()
        assertNull(port.read())
    }

    @Test
    fun `定位点 - 缺参 lat 非 num 结构化失败不落盘`() {
        val (kv, _, _) = newPort()
        val gateway = CommandGateway()
        GeoLastLocationActor(kv).register(gateway)
        val bad = gateway.dispatchUser(
            Command("user_geo_save_last_location", mapOf("lng" to 121.0)),
        )
        assertFalse(bad.ok)
        assertEquals("MISSING_ARGUMENT", bad.errorCode)
        assertNull(kv.settingsGet(SettingsKeys.geoLastLocation))
    }

    @Test
    fun `定位点 - 越界 lat 91 结构化失败不落盘`() {
        val (kv, _, port) = newPort()
        val gateway = CommandGateway()
        GeoLastLocationActor(kv).register(gateway)
        val bad = gateway.dispatchUser(
            Command("user_geo_save_last_location", mapOf("lat" to 91.0, "lng" to 121.0)),
        )
        assertFalse(bad.ok)
        assertEquals("INVALID_ARGUMENT", bad.errorCode)
        assertNull(port.read())
    }

    @Test
    fun `定位点 - 未登记命令 fail-closed USER_COMMAND_NOT_REGISTERED`() {
        val (_, repository, _) = newPort()
        val barePort = GeoLastLocationPort(repository, CommandGateway())
        val result = barePort.save(31.0, 121.0)
        assertFalse(result.ok)
        assertEquals("USER_COMMAND_NOT_REGISTERED", result.errorCode)
    }

    @Test
    fun `定位点 - 脏数据容错 非 lat,lng 文本读回 null 不抛`() {
        val (kv, _, port) = newPort()
        kv.settingsSet(mapOf(SettingsKeys.geoLastLocation to "not-a-coord"))
        assertNull(port.read())
        kv.settingsSet(mapOf(SettingsKeys.geoLastLocation to "1.0,2.0,3.0"))
        assertNull(port.read())
    }

    // ------------------------------------------------------------------
    // SettingsActors / SettingsRepository（读聚合 + 快照）
    // ------------------------------------------------------------------

    private fun newSettings(): Triple<InMemoryKv, SettingsRepository, CommandGateway> {
        val kv = InMemoryKv()
        val repository = SettingsRepository(kv)
        val gateway = CommandGateway()
        SettingsActors(repository).register(gateway)
        return Triple(kv, repository, gateway)
    }

    @Test
    fun `设置 - setApiKey 凭证落库快照只回配置态与掩码不回明文`() {
        val (_, repository, gateway) = newSettings()
        val r = gateway.dispatchUser(
            Command("user_set_api_key", mapOf("provider" to "amap", "key" to "abcd1234wxyz")),
        )
        assertTrue(r.ok)
        val snap = r.data as UserSettingsSnapshot
        assertTrue(snap.credentialConfigured[SettingsKeys.amapWebKey] == true)
        assertEquals("....wxyz", snap.credentialMasked[SettingsKeys.amapWebKey])
        assertFalse((snap.credentialMasked[SettingsKeys.amapWebKey] ?: "").contains("abcd"))
        assertEquals("abcd1234wxyz", repository.kv.settingsGet(SettingsKeys.amapWebKey))
    }

    @Test
    fun `设置 - 未知 provider 拒绝 qweather 合法`() {
        val (_, _, gateway) = newSettings()
        assertEquals(
            "INVALID_ARGUMENT",
            gateway.dispatchUser(Command("user_set_api_key", mapOf("provider" to "tianditu", "key" to "k"))).errorCode,
        )
        assertTrue(
            gateway.dispatchUser(Command("user_set_api_key", mapOf("provider" to "qweather", "key" to "k"))).ok,
        )
    }

    @Test
    fun `设置 - setSetting 白名单外键拒绝 私密键不可经此写入`() {
        val (_, _, gateway) = newSettings()
        val r = gateway.dispatchUser(
            Command("user_set_setting", mapOf("key" to "amap_web_key", "value" to "hack")),
        )
        assertEquals("INVALID_ARGUMENT", r.errorCode)
        assertTrue(
            gateway.dispatchUser(Command("user_set_setting", mapOf("key" to "qweather_host", "value" to "h.example.com"))).ok,
        )
    }

    @Test
    fun `设置 - 脱敏开关 mask_pii 保护性缺省开 可显式关闭`() {
        val (_, repository, gateway) = newSettings()
        // 未设置 = 开（保护性缺省）。
        assertTrue(repository.readSnapshot().switches[SettingsKeys.privacyMaskPii] == true)
        assertTrue(
            gateway.dispatchUser(
                Command("user_set_privacy_switch", mapOf("key" to "privacy_mask_pii", "enabled" to false)),
            ).ok,
        )
        assertFalse(repository.readSnapshot().switches[SettingsKeys.privacyMaskPii] == true)
    }

    @Test
    fun `设置 - 身份画像即配即用草稿落库`() {
        val (kv, _, gateway) = newSettings()
        assertTrue(
            gateway.dispatchUser(Command("user_set_identity_profile", mapOf("text" to "我是工程师"))).ok,
        )
        assertEquals("我是工程师", kv.settingsGet(SettingsKeys.identityPrompt))
        assertTrue(
            gateway.dispatchUser(Command("user_save_draft", mapOf("content" to "a\nb\n"))).ok,
        )
        assertEquals("a\nb\n", kv.settingsGet(SettingsKeys.calculatorDraft))
    }

    @Test
    fun `设置 - 首页钉选合法域校验`() {
        val (_, _, gateway) = newSettings()
        assertTrue(
            gateway.dispatchUser(Command("user_set_home_pinned_domain", mapOf("domain" to "geo"))).ok,
        )
        assertEquals(
            "INVALID_ARGUMENT",
            gateway.dispatchUser(Command("user_set_home_pinned_domain", mapOf("domain" to "games"))).errorCode,
        )
    }

    @Test
    fun `掩码 - 不足 4 位全掩`() {
        assertEquals("....", maskCredential("abc"))
        assertEquals("....1234", maskCredential("abcd1234"))
    }
}

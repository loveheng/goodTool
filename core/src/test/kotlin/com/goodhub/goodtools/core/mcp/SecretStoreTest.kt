// 凭证安全存储语义测试（移植自 test/keystore_secret_store_test.dart 的可移植 2 例；
// Dart 侧 PlatformException/MissingPlugin 映射 2 例属平台通道专属，随 :app 平台层）。
//
// 覆盖红线（standards §6.1 / §1.2）：
//  - 凭证经**安全存储端口**读写（:core 用内存实现；Android Keystore 实现随阶段 2）；
//  - 缺键语义 = null（端口约定）；
//  - SecretAwareKv 分流：凭证键走 SecretStore，普通键不泄入凭证通道；写空串 = 清除。
package com.goodhub.goodtools.core.mcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SecretStoreTest {

    @Test
    fun `read write delete 经端口往返，缺键回 null`() {
        val secrets = InMemorySecretStore()

        assertNull(secrets.read(SettingsKeys.amapWebKey))

        secrets.write(SettingsKeys.amapWebKey, "amap-secret-42")
        assertEquals("amap-secret-42", secrets.read(SettingsKeys.amapWebKey))

        secrets.write(SettingsKeys.amapWebKey, "rotated-99")
        assertEquals("rotated-99", secrets.read(SettingsKeys.amapWebKey))

        secrets.delete(SettingsKeys.amapWebKey)
        assertNull(secrets.read(SettingsKeys.amapWebKey))
    }

    @Test
    fun `SecretAwareKv 分流：凭证键走安全存储，普通键不走`() {
        val backing = HashMap<String, String>() // 观测「凭证通道」落地内容
        val plain = InMemoryKv() // 仅观测「普通键未泄入凭证通道」
        val secrets = object : SecretStore {
            override fun read(key: String): String? = backing[key]
            override fun write(key: String, value: String) {
                backing[key] = value
            }
            override fun delete(key: String) {
                backing.remove(key)
            }
        }
        val kv = SecretAwareKv(plain = plain, secrets = secrets)

        kv.settingsSet(
            linkedMapOf(
                SettingsKeys.qweatherKey to "q-secret",
                SettingsKeys.identityPrompt to "我是夜班工程师",
            ),
        )

        // 凭证经安全存储落地；普通键未泄入凭证通道。
        assertEquals("q-secret", backing[SettingsKeys.qweatherKey])
        assertNull(plain.settingsGet(SettingsKeys.qweatherKey))
        assertEquals("我是夜班工程师", plain.settingsGet(SettingsKeys.identityPrompt))

        // 写空串 = 清除：凭证通道收到 delete，无残留。
        kv.settingsSet(linkedMapOf(SettingsKeys.qweatherKey to ""))
        assertFalse(backing.containsKey(SettingsKeys.qweatherKey))
        assertNull(kv.settingsGet(SettingsKeys.qweatherKey))
        assertTrue(kv.isSecret(SettingsKeys.amapWebKey))
    }
}

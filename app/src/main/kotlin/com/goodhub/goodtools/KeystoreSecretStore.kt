// Android Keystore 凭证安全存储，改造自生产壳 android/.../SecretStoreChannel.kt。
// 阶段 2 原生 :app 版：剥掉 Flutter MethodChannel 壳，直接实现 :core 的
// SecretStore 端口（依赖反转，无 Dart 引擎参与）。
//
// 职责边界（与壳版同纪律）：
//  - **AndroidKeyStore 持密钥**（别名 KEY_ALIAS，AES-256-GCM，不可导出）——
//    明文 Key 只在 doFinal 边界内存中出现；
//  - **密文落专用文件**：Base64(IV‖ciphertext+tag) 存独立 SharedPreferences
//    文件 PREFS_NAME，与普通设置物理隔离；
//  - **不设用户认证**：本壳是常驻基础设施，Agent 随调随起须无解锁读凭证；
//    威胁模型 = 设备物理沦陷（超出壳边界），Keystore 不可导出仍挡提取式攻击；
//  - **fail-closed**：读取方按「存储不可用」处理（SecretStoreException），
//    绝不回 null 假装「未配置」——那会让用户以为没填过 Key。
//    例外：解密失败（AEADBadTag 等密钥失配/密文损坏）= 该条目永久不可恢复，
//    自愈删除坏条目回 null（用户重填即恢复），否则设置页砖死。
package com.goodhub.goodtools

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.goodhub.goodtools.core.mcp.SecretStore
import com.goodhub.goodtools.core.mcp.SecretStoreException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeystoreSecretStore(context: Context) : SecretStore {
    private val appContext = context.applicationContext

    /** 密钥生成幂等锁：并发首用防重复 generateKey 覆盖别名致旧密文失守。 */
    private val keyLock = Any()

    override fun read(key: String): String? {
        val encoded = try {
            secretPrefs().getString(key, null) ?: return null
        } catch (e: Exception) {
            throw fail("凭证读取失败：${e.message}", e)
        }
        return try {
            decrypt(encoded)
        } catch (e: Exception) {
            // 解密失败 = 密钥失配/密文损坏（备份还原/换机迁移场景），自愈清坏条目。
            try {
                secretPrefs().edit().remove(key).commit()
                android.util.Log.w(TAG, "凭证解密失败，已清除坏条目待重配：key=$key", e)
            } catch (cleanup: Exception) {
                throw fail("凭证读取失败：${e.message}", cleanup)
            }
            null
        }
    }

    override fun write(key: String, value: String) {
        try {
            val encoded = encrypt(value)
            val ok = secretPrefs().edit().putString(key, encoded).commit()
            if (!ok) throw fail("凭证写入未确认（commit 返回 false）")
        } catch (e: SecretStoreException) {
            throw e
        } catch (e: Exception) {
            throw fail("凭证写入失败：${e.message}", e)
        }
    }

    override fun delete(key: String) {
        try {
            secretPrefs().edit().remove(key).commit()
        } catch (e: Exception) {
            throw fail("凭证删除失败：${e.message}", e)
        }
    }

    private fun secretPrefs() =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 密钥（幂等取或建）。Keystore GCM 强制每次新鲜 IV，无需自管随机数。 */
    private fun getOrCreateKey(): SecretKey = synchronized(keyLock) {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + body)
    }

    private fun decrypt(encoded: String): String {
        val raw = Base64.getDecoder().decode(encoded)
        if (raw.size <= IV_BYTES) throw IllegalArgumentException("密文格式异常（过短）")
        val iv = raw.copyOfRange(0, IV_BYTES)
        val body = raw.copyOfRange(IV_BYTES, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        // GCM tag 校验失败抛 AEADBadTagException——密钥轮换/数据损坏时如实上抛（read 侧自愈）。
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }

    private fun fail(message: String, cause: Exception? = null) =
        com.goodhub.goodtools.core.mcp.SecretStoreException(
            "KEYSTORE_ERROR",
            message,
        ).also { if (cause != null) it.initCause(cause) }

    companion object {
        private const val TAG = "KeystoreSecretStore"

        /** Keystore 别名。与生产壳 SecretStoreChannel 同值——迁移后旧密文直接可解。 */
        const val KEY_ALIAS = "goodtools_secret_store_v1"

        /** 密文专用 SharedPreferences 文件名（与普通设置隔离）。 */
        const val PREFS_NAME = "goodtools_secrets"

        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_BYTES = 12
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
    }
}

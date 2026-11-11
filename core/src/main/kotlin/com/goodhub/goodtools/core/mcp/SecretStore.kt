// 凭证**安全存储端口**（系统安全存储抽象，standards §6.1，移植自
// lib/mcp/secret_store.dart）+ SecretAwareKv 凭证分流（原 lib/service/persistent_kv.dart）。
//
// 铁律：地图/天气 API Key 等凭证**严禁**落明文 KV 存储、严禁出现在日志与崩溃堆栈。
// 内核只认本端口——具体实现（Android Keystore 平台通道等）由上层实现并经装配注入。
//
// 与 [SettingsKv] 的分工：`SettingsKv` 承载普通设置（token、开关、订阅列表），
// 凭证由本端口承载；[SecretAwareKv] 组合实现负责分流。
//
// **JVM 同步化**（模块 #6 同一裁决）；内存实现 [InMemorySecretStore] 供无头
// 测试与 :app 侧预落（Android Keystore 实现随阶段 2 平台层）。
package com.goodhub.goodtools.core.mcp

/** 凭证安全存储端口。 */
interface SecretStore {
    /** 读凭证；不存在返回 null。 */
    fun read(key: String): String?

    /** 写凭证（覆盖）。 */
    fun write(key: String, value: String)

    /** 删除凭证。 */
    fun delete(key: String)
}

/** [SecretStore] 平台失败的机器码（standards §1.2 fail-closed 透出）。 */
object SecretStoreErr {
    /** 通道未注册（无平台引擎 / 非 Android 运行环境）。 */
    const val unavailable = "unavailable"
}

/**
 * 凭证安全存储故障（fail-closed）：读取方按「存储不可用」处理，
 * **绝不**被吞成 null 假装「未配置」——那会让用户以为没填过 Key。
 *
 * [code]：机器码（[SecretStoreErr.unavailable] 或平台侧 code，如 `KEYSTORE_ERROR`）。
 * [message]：人可读原因（禁含凭证明文）。
 */
class SecretStoreException(
    val code: String,
    message: String,
) : Exception(message) {
    override fun toString(): String = "SecretStoreException($code): $message"
}

/** 内存实现（无头测试 / 服务端；:app 侧真实实现 = Android Keystore 平台通道）。 */
class InMemorySecretStore : SecretStore {
    private val store = HashMap<String, String>()

    override fun read(key: String): String? = store[key]

    override fun write(key: String, value: String) {
        store[key] = value
    }

    override fun delete(key: String) {
        store.remove(key)
    }
}

/**
 * 组合 KV：**凭证键分流到 [SecretStore]**，其余键走持久化 [SettingsKv]
 * （移植自 lib/service/persistent_kv.dart，内核化归模块 #7）。
 *
 * 装配层只装配本类一处，调用方（高德/和风 Provider、设置 Actor、总控）**无感**——
 * 它们仍只认 `SettingsKv` 端口，不需要知道凭证与普通设置的区别。
 */
class SecretAwareKv(
    /** 普通设置存储（持久化）。 */
    private val plain: SettingsKv,
    /** 凭证存储（系统安全存储抽象）。 */
    private val secrets: SecretStore,
    /** 走凭证通道的键（默认 = 凭证类键）。 */
    private val secretKeys: List<String> = SettingsKeys.credentialKeys,
) : SettingsKv {

    /** 某键是否走凭证通道。 */
    fun isSecret(key: String): Boolean = secretKeys.contains(key)

    override fun settingsGet(key: String): String? =
        if (isSecret(key)) secrets.read(key) else plain.settingsGet(key)

    override fun settingsSet(values: Map<String, String>) {
        val plainValues = LinkedHashMap<String, String>()
        for (entry in values.entries) {
            if (isSecret(entry.key)) {
                if (entry.value.isEmpty()) {
                    secrets.delete(entry.key)
                } else {
                    secrets.write(entry.key, entry.value)
                }
            } else {
                plainValues[entry.key] = entry.value
            }
        }
        if (plainValues.isNotEmpty()) plain.settingsSet(plainValues)
    }
}

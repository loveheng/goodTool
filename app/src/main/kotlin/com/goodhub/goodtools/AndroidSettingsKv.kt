// Android 普通设置持久化：Preferences DataStore 实现 :core 的 SettingsKv 端口
// （MAD 裁决③ 2026-11-11，接管 SharedPreferences 版；端口签名不动）。
// 凭证不落本文件——由 SecretAwareKv 分流到 KeystoreSecretStore（密文专用文件），
// 与普通设置物理隔离，对齐生产壳 lib/service/persistent_kv.dart 的口径。
//
// 同步适配口径：SettingsKv 是同步面，DataStore 是 suspend API——内部统一
// runBlocking(Dispatchers.IO)（设置量级 KV，读写均不在热路径；调用纪律见
// coding-standards 同步端口条目：调用方在 VM 层应置于 IO 调度器）。
// 旧 goodtools_settings SharedPreferences 经首读一次性迁移（migrated_from_prefs
// 标记防重放；迁移后旧文件保留不动，不主动删除）。
// 2026-12-30 真机复验通过（PLQ110）：迁移/读写/损坏注入三路径全实证。损坏注入曾实测崩溃循环，
// 同日裁决 A 后由 CorruptionHandler 自愈（自愈 = 数据清空，登记条目随修复结转）。
package com.goodhub.goodtools

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.goodhub.goodtools.core.mcp.SettingsKv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** DataStore 顶层单例（同文件多实例会抛 IllegalStateException，框架硬约束）。 */
private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "goodtools_settings_ds",
    // KV 损坏自愈（2026-12-30 裁决 A）：损坏即清空重建，启动可用；代价 = 文件内标记/城市/
    // 设置随损坏一并丢失（geo_markers 同文件）——损坏罕见，换无 CorruptionHandler 的崩溃循环更差。
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class AndroidSettingsKv(private val context: Context) : SettingsKv {
    private val store = context.applicationContext.settingsStore

    init {
        runBlocking(Dispatchers.IO) { migrateOnce() }
    }

    /** 单键读；不存在返回 null（与 InMemoryKv 语义一致）。读失败 fail-visible 不静默吞。 */
    override fun settingsGet(key: String): String? = runBlocking(Dispatchers.IO) {
        store.data.first()[stringPreferencesKey(key)]
    }

    /** 批量 upsert：edit 完成即已确认落盘，失败抛异常 fail-visible 不静默吞。 */
    override fun settingsSet(values: Map<String, String>) {
        runBlocking(Dispatchers.IO) {
            store.edit { prefs ->
                for ((key, value) in values) prefs[stringPreferencesKey(key)] = value
            }
        }
    }

    /** 一次性迁移：旧 SharedPreferences 全量 String 键搬入 DataStore，标记防重放。 */
    private suspend fun migrateOnce() {
        val migrated = booleanPreferencesKey("migrated_from_prefs")
        if (store.data.first()[migrated] == true) return
        val legacy = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val entries = legacy.all.filterValues { it is String }
        if (entries.isNotEmpty()) {
            store.edit { prefs ->
                for ((key, value) in entries) {
                    prefs[stringPreferencesKey(key)] = value as String
                }
            }
        }
        store.edit { it[migrated] = true }
    }

    companion object {
        /** 旧 SharedPreferences 文件名（迁移源；与凭证专用 goodtools_secrets 物理隔离）。 */
        const val PREFS_NAME = "goodtools_settings"
    }
}

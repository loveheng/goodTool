// Android 普通设置持久化：SharedPreferences 实现 :core 的 SettingsKv 端口。
// 凭证不落本文件——由 SecretAwareKv 分流到 KeystoreSecretStore（密文专用文件），
// 与普通设置物理隔离，对齐生产壳 lib/service/persistent_kv.dart 的口径。
package com.goodhub.goodtools

import android.content.Context
import com.goodhub.goodtools.core.mcp.SettingsKv

class AndroidSettingsKv(context: Context) : SettingsKv {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 单键读；不存在返回 null（与 InMemoryKv 语义一致）。 */
    override fun settingsGet(key: String): String? = prefs.getString(key, null)

    /** 批量 upsert：commit 同步落盘并校验结果，写失败 fail-visible 不静默吞。 */
    override fun settingsSet(values: Map<String, String>) {
        val editor = prefs.edit()
        for ((key, value) in values) editor.putString(key, value)
        if (!editor.commit()) {
            throw IllegalStateException("设置写入未确认（SharedPreferences.commit=false）：${values.keys}")
        }
    }

    companion object {
        /** 普通设置文件名（与凭证专用 goodtools_secrets 物理隔离）。 */
        const val PREFS_NAME = "goodtools_settings"
    }
}

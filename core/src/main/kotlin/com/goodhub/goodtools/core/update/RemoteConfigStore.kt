// 远程配置本地缓存（源 = lib/update/remote_config_store.dart）：
// 启动时读缓存，检查更新成功后写缓存；MCP instructions 等热更项从这里取值。
//
// Dart 单例 → 显式实例（经 GoodToolsRuntime 装配注入，:core 无全局单例纪律）。
package com.goodhub.goodtools.core.update

import com.goodhub.goodtools.core.mcp.encode
import com.goodhub.goodtools.core.mcp.parseToPlain
import java.io.File

class RemoteConfigStore(initial: RemoteConfig = RemoteConfig.EMPTY) {
    var current: RemoteConfig = initial
        private set

    /** [dir] 供测试注入；缓存缺失/损坏回空配置（等下次检查更新重建）。 */
    fun load(dir: File) {
        val file = File(dir, CACHE_FILE_NAME)
        if (!file.exists()) return
        current = try {
            val plain = parseToPlain(file.readText())
            if (plain is Map<*, *>) RemoteConfig.fromPlain(plain) else RemoteConfig.EMPTY
        } catch (_: Exception) {
            // 缓存损坏时回到空配置（有意降级：缓存非真相源，清单重拉即重建）
            RemoteConfig.EMPTY
        }
    }

    fun save(config: RemoteConfig, dir: File) {
        current = config
        val file = File(dir, CACHE_FILE_NAME)
        file.parentFile?.mkdirs()
        file.writeText(encode(config.toPlain()))
    }

    private fun RemoteConfig.toPlain(): Map<String, Any?> = buildMap {
        announcement?.let { put("announcement", it) }
        announcementId?.let { put("announcementId", it) }
        mcpInstructions?.let { put("mcpInstructions", it) }
        if (flags.isNotEmpty()) put("flags", flags)
    }

    companion object {
        const val CACHE_FILE_NAME = "remote_config.json"
    }
}

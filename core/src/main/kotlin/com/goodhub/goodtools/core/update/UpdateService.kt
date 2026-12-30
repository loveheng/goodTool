// 自更新服务（源 = lib/update/update_service.dart）：一个可配置的静态源
// （gitee/github raw、任意静态托管、R2）放一份 shiguang-update.json，
// 检查/下载/校验全在这里完成。
//
// 与 Dart 版的差异（平台边界映射，语义不变）：
//   - 编译期默认源：Dart --dart-define=UPDATE_SOURCE_URL → :app BuildConfig
//     UPDATE_SOURCE_URL 经构造参数注入（:core 禁 android.*，不读 BuildConfig）；
//   - 本机包名：Dart PackageInfo.fromPlatform → check(currentApplicationId) 入参；
//   - SharedPreferences → SettingsKv 端口（「清空」以空串表达，无 remove 语义）；
//   - HttpClient → SimpleHttp（清单）+ HttpURLConnection（APK 流式下载）；
//     java.net.http 只存在于桌面 JDK，Android ART 无此包，两端统一用 JVM/Android 共有实现。
package com.goodhub.goodtools.core.update

import com.goodhub.goodtools.core.http.SimpleHttp
import com.goodhub.goodtools.core.mcp.SettingsKv
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

class UpdateService(
    private val kv: SettingsKv,
    private val defaultSourceUrl: String = "",
    private val timeoutMs: Long = 15_000,
) {
    companion object {
        const val PREF_SOURCE_URL = "update_source_url"
        const val MANIFEST_FILE_NAME = "shiguang-update.json"
        private const val HEX = "0123456789abcdef"
    }

    /** 当前更新源：优先用户手动保存值，否则回退编译期内置默认源；均无 → null。 */
    fun sourceUrl(): String? {
        val saved = kv.settingsGet(PREF_SOURCE_URL)
        if (!saved.isNullOrEmpty()) return saved
        return defaultSourceUrl.ifEmpty { null }
    }

    /** 空串/纯空白 = 清除手动配置（回退默认源）；非 http(s) 拒绝。 */
    fun setSourceUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            kv.settingsSet(mapOf(PREF_SOURCE_URL to ""))
            return
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        if (uri == null || (scheme != "https" && scheme != "http")) {
            throw UpdateException("更新源必须是合法的 http(s) URL")
        }
        kv.settingsSet(mapOf(PREF_SOURCE_URL to trimmed))
    }

    fun manifestUri(sourceUrl: String): String {
        val base = if (sourceUrl.endsWith("/")) sourceUrl else "$sourceUrl/"
        return "$base$MANIFEST_FILE_NAME"
    }

    /**
     * 拉取最新清单；源未配置或网络异常抛 [UpdateException]。
     * 包身份校验：清单声明 applicationId 时须与本机包名一致，防多 app 共源串包。
     */
    fun check(currentApplicationId: String?): UpdateManifest {
        val source = sourceUrl()
        if (source.isNullOrEmpty()) throw UpdateException("尚未配置更新源")
        val resp = try {
            SimpleHttp.get(manifestUri(source), timeoutMs)
        } catch (e: Exception) {
            throw UpdateException("网络异常：${e.message}")
        }
        if (resp.status != 200) {
            throw UpdateException("清单拉取失败：HTTP ${resp.status}")
        }
        val manifest = UpdateManifest.parse(resp.text)
        if (manifest.applicationId != null && currentApplicationId != null &&
            manifest.applicationId != currentApplicationId
        ) {
            throw UpdateException(
                "更新包身份不符（疑似串包，已拒绝）：清单=${manifest.applicationId} 本机=$currentApplicationId",
            )
        }
        return manifest
    }

    /**
     * 流式下载 APK，边下边算 sha256；[expectedSha256] 非空时下载完成即校验，
     * 不匹配删除残留并抛 [UpdateException]。返回落盘文件（[destDir] 供测试注入）。
     */
    fun downloadApk(
        url: String,
        expectedSha256: String? = null,
        onProgress: ((received: Int, total: Int?) -> Unit)? = null,
        destDir: File,
    ): File {
        destDir.mkdirs()
        val dest = File(destDir, "update.apk.part")
        val timeout = timeoutMs.toInt().coerceAtLeast(1)
        // DEPRECATION 豁免：URL(String) 保持零行为变更（R2 自更新下载高危面，勿顺手迁移解析口径）。
        @Suppress("DEPRECATION")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = timeout
            readTimeout = timeout
        }
        try {
            if (conn.responseCode != 200) {
                conn.errorStream?.use { it.readBytes() }
                throw UpdateException("APK 下载失败：HTTP ${conn.responseCode}")
            }
            val totalHeader = conn.getHeaderField("content-length")?.toLongOrNull()
            val total = if (totalHeader != null && totalHeader > 0) totalHeader else null
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                        received += n
                        onProgress?.invoke(received, total?.toInt())
                    }
                }
            }
            val actual = digest.digest().joinToString("") { b ->
                val v = b.toInt() and 0xff
                "${HEX[v ushr 4]}${HEX[v and 0xf]}"
            }
            if (expectedSha256 != null && expectedSha256.lowercase() != actual) {
                dest.delete()
                throw UpdateException("SHA-256 校验失败，安装包可能被篡改或下载不完整")
            }
            val finalFile = File(destDir, "update-${System.currentTimeMillis()}.apk")
            if (!dest.renameTo(finalFile)) {
                throw UpdateException("下载落盘失败：重命名 ${dest.name} 失败")
            }
            return finalFile
        } catch (e: UpdateException) {
            throw e
        } catch (e: Exception) {
            dest.delete()
            throw UpdateException("下载异常：${e.message}")
        } finally {
            conn.disconnect()
        }
    }
}

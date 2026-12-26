// S1-3 类型级护栏四条 T1-T4（规则正文 = docs/project/coding-standards.md §3.5，本测试只镜像不立法）：
// T1 UI 依赖方向｜T2 ViewModel 只读状态｜T3 Composable 不直调 Repository｜T4 端口层零 Android。
// 源码扫描型断言（随 :app:testDebugUnitTest 门禁跑）；违例红灯修结构，不走行内抑制。
package com.goodhub.goodtools

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TypeGuardTest {

    /** app/ 模块主源码根（gradle 单测工作目录 = app/）。 */
    private val appSrc = File("src/main/kotlin/com/goodhub/goodtools")

    /** core 端口层根（:core 纯 JVM，跨模块只读扫描）。 */
    private val corePorts = File("../core/src/main/kotlin/com/goodhub/goodtools/core/ports")

    private fun ktFiles(root: File): List<File> =
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    /** UI 层豁免（T1/T3）：装配层 + 平台适配 + 服务 + app 层 Port 适配实现。 */
    private fun isUiExempt(file: File): Boolean {
        val name = file.name
        if (name in setOf("GoodToolsRuntime.kt", "GoodToolsApp.kt")) return true
        if (name.startsWith("Android") || name.startsWith("Amap") || name.startsWith("Keystore")) return true
        if (name.startsWith("Update") || name.startsWith("Mcp")) return true
        if (name.endsWith("Port.kt")) return true
        return false
    }

    // ---------------- T1 UI 依赖方向 ----------------

    @Test
    fun `T1 UI 层禁 import core mcp 传输编解码 Provider 类`() {
        val banned = setOf(
            "HttpTransport", "JsonRpc", "McpServer", "Jsons", "SecretStore",
            "SettingsKv", "QWeatherProvider", "GeoProvider", "WeatherProvider",
        )
        val violations = mutableListOf<String>()
        ktFiles(appSrc).filter { !isUiExempt(it) }.forEach { f ->
            f.readLines().forEachIndexed { idx, line ->
                val m = Regex("""^import\s+com\.goodhub\.goodtools\.core\.mcp\.(\w+)""").find(line.trim())
                if (m != null && m.groupValues[1] in banned) {
                    violations += "${f.path}:${idx + 1}: ${line.trim()}（core.mcp 传输/编解码/Provider，UI 禁依赖）"
                }
            }
        }
        assertEquals(emptyList<String>(), violations, "T1 UI 依赖方向违例：\n" + violations.joinToString("\n"))
    }

    // ---------------- T2 ViewModel 只读状态 ----------------

    @Test
    fun `T2 ViewModel 文件禁非 private MutableStateFlow 属性`() {
        val violations = mutableListOf<String>()
        ktFiles(appSrc).filter { it.name.endsWith("ViewModel.kt") }.forEach { f ->
            f.readLines().forEachIndexed { idx, line ->
                if (!line.contains("private") &&
                    Regex("""\b(val|var)\s+\w+.*\bMutableStateFlow\b""").containsMatchIn(line)
                ) {
                    violations += "${f.path}:${idx + 1}: ${line.trim()}（VM 只许外露只读 StateFlow）"
                }
            }
        }
        assertEquals(emptyList<String>(), violations, "T2 ViewModel 只读状态违例：\n" + violations.joinToString("\n"))
    }

    // ---------------- T3 Composable 不直调 Repository ----------------

    @Test
    fun `T3 UI 层禁 import Repository 与 Store 服务存储类型`() {
        val violations = mutableListOf<String>()
        // 按完整包名判定：只拦项目内 core.service（以及顶层同族）的存储/仓库/Actor 类型，
        // 不误伤平台类（如 android.provider.MediaStore 以 "Store" 结尾纯属命名巧合）。
        val bannedPrefixes = setOf(
            "com.goodhub.goodtools.core.service.",
            "com.goodhub.goodtools.core.ports.",
        )
        ktFiles(appSrc).filter { !isUiExempt(it) }.forEach { f ->
            f.readLines().forEachIndexed { idx, line ->
                val t = line.trim()
                if (!t.startsWith("import ")) return@forEachIndexed
                val fqcn = t.removePrefix("import ").trim().removeSuffix(".*")
                if (bannedPrefixes.none { fqcn.startsWith(it) }) return@forEachIndexed
                val symbol = fqcn.substringAfterLast('.')
                if (symbol.endsWith("Repository") || symbol.endsWith("Store") || symbol.endsWith("Actor")) {
                    violations += "${f.path}:${idx + 1}: $t（Compose UI 禁直调 Repository/Store，读走 typed Port 快照、写走 dispatchUser）"
                }
            }
        }
        assertEquals(emptyList<String>(), violations, "T3 Repository 直调违例：\n" + violations.joinToString("\n"))
    }

    // ---------------- T4 端口层零 Android ----------------

    @Test
    fun `T4 core ports 禁 import android`() {
        assertTrue(corePorts.isDirectory, "端口目录不存在: ${corePorts.absolutePath}")
        val violations = mutableListOf<String>()
        ktFiles(corePorts).forEach { f ->
            f.readLines().forEachIndexed { idx, line ->
                if (line.trim().startsWith("import android.")) {
                    violations += "${f.path}:${idx + 1}: ${line.trim()}（端口层零 Android，R4）"
                }
            }
        }
        assertEquals(emptyList<String>(), violations, "T4 端口层 Android 依赖违例：\n" + violations.joinToString("\n"))
    }
}

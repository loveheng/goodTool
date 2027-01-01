// MCP 服务总控（移植自 lib/service/mcp_controller.dart，§12）：token 与开关持久化 +
// 内嵌 HTTP server。
//
// 暴露面口径（2026-10-15 拍板，schedule-app §11「MCP 暴露面」行）：生产通道 =
// Binder 宿主进程内嵌入（mcp_binder_entrypoint，不经本控）；本控的 HTTP 服务
// 仅绑 127.0.0.1 回环供 adb forward 内部调试——不广播 mDNS、不展示 LAN 地址。
// token/开关走 app_settings KV（`mcp_token`/`mcp_enabled` 为内部键，不经
// update_settings 命令白名单）。
//
// Dart 侧差分：前台服务保活（foreground_task_init）与 RemoteConfigStore 读数是
// Android 平台面，归 :app（阶段 2）——本控以 [foregroundStarter]（宿主注入，
// 失败仅 DEGRADE）与 [remoteInstructions]（远程下发 mcpInstructions 覆盖口）承接，
// 内核自身保持平台无关。ChangeNotifier → [Listener] 列表（notify 简化对应物）。
package com.goodhub.goodtools.core.mcp

import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

class McpController(
    /** KV 持久化端口（app 侧由 Repository 隐式实现，走 app_settings 表）。 */
    private val kv: SettingsKv,

    /** 工具面工厂（宿主装配业务工具面 + 天气等后端；内核不沾业务模型）。 */
    private val toolFaceFactory: () -> McpToolFace,

    /** 系统提示词热更入口：远程下发的 mcpInstructions 可覆盖内置政策精华；
     *  用户自填身份画像（identity_prompt）始终拼接待尊重（即配即用）。 */
    private val remoteInstructions: () -> String? = { null },

    /** 前台服务保活（Doze 下 MCP 应答须持 CPU/Wi-Fi 锁）：宿主注入；平台未就绪
     *  抛异常即可——本控仅 [DEGRADE] 透出，不阻断 HTTP 服务（fail-open）。 */
    private val foregroundStarter: (() -> Unit)? = null,
) {
    /** 「建议用户改设置」监听器（app UI 注册弹提示，入口见 [pushSuggestion]）。 */
    fun interface SuggestionListener {
        fun onSuggestion(args: Map<String, Any?>)
    }

    /** 状态变更监听器（ChangeNotifier.notifyListeners 的简化对应物）。 */
    fun interface Listener {
        fun onChange()
    }

    private val suggestionListeners = CopyOnWriteArrayList<SuggestionListener>()
    private val changeListeners = CopyOnWriteArrayList<Listener>()

    fun addSuggestionListener(l: SuggestionListener) = suggestionListeners.add(l)
    fun removeSuggestionListener(l: SuggestionListener) = suggestionListeners.remove(l)

    /** 宿主侧推送「建议用户改设置」（App UI 监听弹提示）。
     *
     *  **S8 收尾后**：内核不再按工具名嗅探业务语义——建议通道改由宿主/工具面
     *  显式调用本方法，内核保持业务无关。 */
    fun pushSuggestion(args: Map<String, Any?>) {
        for (l in suggestionListeners) l.onSuggestion(args)
    }

    fun addListener(l: Listener) = changeListeners.add(l)
    fun removeListener(l: Listener) = changeListeners.remove(l)

    private fun notifyListeners() {
        for (l in changeListeners) l.onChange()
    }

    /** 工具调用事件监听器（UI 经类型化端口订阅，渲染实时调用流水）。
     *
     *  本控**持有**该稳定转发：内核 server 在 enable() 时才建、disable() 时即毁，
     *  若直接把 server 的监听器槽抛给订阅者，订阅会随 server 重建而断流
     *  （standards §7.1 成对生命周期）。 */
    fun interface CallEventListener {
        fun onEvent(event: McpCallEvent)
    }

    private val callEventListeners = CopyOnWriteArrayList<CallEventListener>()

    fun addCallEventListener(l: CallEventListener) = callEventListeners.add(l)
    fun removeCallEventListener(l: CallEventListener) = callEventListeners.remove(l)

    private val callEventForwarder = McpServer.CallListener { event ->
        for (l in callEventListeners) l.onEvent(event)
    }

    var server: McpServer? = null
        private set
    var transport: HttpTransport? = null
        private set

    var token: String? = null
        private set
    var lastError: String? = null
        private set

    val running: Boolean get() = transport?.running ?: false
    val port: Int get() = transport?.port ?: DEFAULT_PORT

    /** 调试端点（仅回环可达；桌面经 `adb forward tcp:8765 tcp:8765` 接入）。 */
    val endpoint: String get() = "http://127.0.0.1:$DEFAULT_PORT/mcp"

    /** 冷启动装配：读/生成 token，并按上次开关状态自动恢复服务。 */
    fun restoreIfNeeded() {
        token = kv.settingsGet(KEY_TOKEN)
        if (token.isNullOrEmpty()) {
            token = generateToken()
            kv.settingsSet(mapOf(KEY_TOKEN to token!!))
        }
        if (kv.settingsGet(KEY_ENABLED) != "1") return
        val error = enable()
        if (error != null) {
            println("[MCP] 冷启动自动恢复失败: $error")
        }
    }

    fun regenerateToken() {
        token = generateToken()
        kv.settingsSet(mapOf(KEY_TOKEN to token!!))
        notifyListeners()
    }

    private fun generateToken(): String {
        val rnd = SecureRandom()
        val sb = StringBuilder(24)
        repeat(24) { sb.append("0123456789abcdef"[rnd.nextInt(16)]) }
        return sb.toString()
    }

    /** 打开 MCP 服务。返回 null 表示成功，否则为错误信息。 */
    fun enable(): String? {
        lastError = null
        try {
            // 前台服务保活（宿主注入；VM 测试/平台未就绪时跳过，仅启 HTTP）。
            if (foregroundStarter != null) {
                try {
                    foregroundStarter.invoke()
                } catch (e: Exception) {
                    // DEGRADE: [2026-12-30] [fg_unavailable] 前台服务不可用（VM 测试/平台未就绪）——仅 HTTP 无保活
                    println("[DEGRADE][fg_unavailable] 前台服务未启动: $e")
                    // DEGRADE 透出（ui-rewrite v2 §4.6）：保活受限必须在调试页可见，不只留日志——
                    // 服务继续运行（仅 HTTP 回环可达），状态行与运行态并存即为「受限」语义。
                    lastError = "前台保活受限：前台服务启动失败，服务已按 HTTP 回环运行（无保活）: $e"
                    notifyListeners()
                }
            }
            if (server == null) {
                server = McpServer(
                    toolFace = toolFaceFactory(),
                    tokenProvider = { token },
                    instructionsProvider = {
                        val remote = remoteInstructions()
                        val base = if (!remote.isNullOrBlank()) remote.trim()
                        else McpServer.BUILTIN_INSTRUCTIONS
                        val prompt = kv.settingsGet(SettingsKeys.identityPrompt)
                        if (!prompt.isNullOrBlank()) {
                            "$base\n\n" +
                                "【用户身份画像】（由用户在 app 内填写，描述其自身身份与处境，排程时务必尊重）\n$prompt"
                        } else {
                            base
                        }
                    },
                )
            }
            if (transport == null) {
                transport = HttpTransport(server = server!!)
            }
            // 转发内核调用事件到本控的稳定流——server 重建时订阅不断流。
            server?.addCallListener(callEventForwarder)
            transport?.start(port = DEFAULT_PORT)
            // mDNS 广播随 2026-10-15 暴露面拍板退役（回环服务无需 LAN 发现，§11）。
            kv.settingsSet(mapOf(KEY_ENABLED to "1"))
        } catch (e: Exception) {
            lastError = e.toString()
            shutdown()
            notifyListeners()
            return lastError
        }
        notifyListeners()
        return null
    }

    fun disable() {
        shutdown()
        kv.settingsSet(mapOf(KEY_ENABLED to "0"))
        notifyListeners()
    }

    private fun shutdown() {
        try {
            transport?.stop()
        } catch (_: Exception) {
            // 服务可能已停止
        }
        transport = null
        // 断开转发订阅并释放内核资源（standards §7.1/§7.2 成对生命周期）。
        server?.removeCallListener(callEventForwarder)
        server?.close()
        server = null
    }

    companion object {
        const val DEFAULT_PORT = 8765

        /** app_settings 内部键（服务自身状态，非用户设置项）。 */
        const val KEY_TOKEN = "mcp_token"
        const val KEY_ENABLED = "mcp_enabled"
    }
}

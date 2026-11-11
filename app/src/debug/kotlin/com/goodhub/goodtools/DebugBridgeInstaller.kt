// debug 变体：装配 AI 自动化调试桥（设备 loopback HTTP）。
// 真实实现住 debug sourceSet，主源码零引用桥接类——Release 变体不编译本文件。
package com.goodhub.goodtools

import android.app.Application
import android.util.Log
import com.appdebugbridge.DebugBridge
import com.appdebugbridge.DebugRouteRegistry
import com.appdebugbridge.DebugScreenshot
import com.appdebugbridge.action.DebugActions
import com.appdebugbridge.ui.collectDebugUiTree

object DebugBridgeInstaller {
    private const val TAG = "GoodToolsApp"

    /** 失败只留痕、不阻断 App 启动；路由白名单 = 壳真实页面清单。 */
    fun install(app: Application) {
        try {
            val routes = mapOf(
                "home" to { DebugNavBus.navigate("home") },
                "capabilities" to { DebugNavBus.navigate("capabilities") },
                "settings" to { DebugNavBus.navigate("settings") },
                "calculator" to { DebugNavBus.navigate("calculator") },
                "calendar" to { DebugNavBus.navigate("calendar") },
                "geo" to { DebugNavBus.navigate("geo") },
                "weather" to { DebugNavBus.navigate("weather") },
                "service" to { DebugNavBus.navigate("service") },
            )
            val actions = DebugActions(
                rootProvider = { GoodToolsApp.currentActivity?.window?.decorView },
                routeRegistry = DebugRouteRegistry(routes),
            )
            val bridge = DebugBridge(
                uiTreeProvider = {
                    collectDebugUiTree(GoodToolsApp.currentActivity?.window?.decorView)
                },
                actionHandler = actions::execute,
                screenshotProvider = {
                    DebugScreenshot.capture(GoodToolsApp.currentActivity) ?: ByteArray(0)
                },
            )
            bridge.start()
            // token 仅经 logcat 输出（AI 客户端抓取入口），不落盘不进包。
            Log.i(TAG, "[debug-bridge] listening on 127.0.0.1:${bridge.port} token=${bridge.token}")
        } catch (e: Exception) {
            Log.w(TAG, "debug-bridge 装配失败（不阻断启动）：${e.message}")
        }
    }
}

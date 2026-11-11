// Application 级运行时锚点：MainActivity（HTTP 调试通道）与 McpBinderService
// （Binder 生产通道）共用同一份 :core 装配，避免双通道能力漂移。
// 另挂 app-debug-bridge（AI 自动化调试桥，debug-only）：设备 loopback HTTP 服务，
// AI 客户端经 adb forward 读 UI 语义树/截图/日志并下发语义动作（tap/set_text/navigate…）。
// 依赖 com.appdebugbridge:app-debug-bridge（mavenLocal 0.2.0）；release 由库内
// BuildConfig.DEBUG 硬拒不暴露（库的 debugOnly 缺省跟随本仓 debug 变体）。
// UNCERTAIN: [2026-11-10] 真机未复验（端口/token 抓取与 Compose 树锚点密度）；
//   本页 UI 为 Compose——View 树语义树仅到 ComposeView 层级，细粒度锚点定位依赖
//   contentDescription，后续可加 Compose semantics 映射（域内待办）。
package com.goodhub.goodtools

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import com.appdebugbridge.DebugBridge
import com.appdebugbridge.DebugRouteRegistry
import com.appdebugbridge.DebugScreenshot
import com.appdebugbridge.action.DebugActions
import com.appdebugbridge.ui.collectDebugUiTree

class GoodToolsApp : Application() {

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(activityTracker)
        if (BuildConfig.DEBUG) {
            installDebugBridge()
        }
    }

    /**
     * debug-only：装配 AI 调试桥（失败只留痕，不阻断 App 启动——库自身 start 亦同口径）。
     * 路由白名单 = 壳真实页面清单（AppShell DebugNavBus 映射），navigate 只允许跳
     * 登记过的页面；导航动作经 DebugNavBus 投递到壳（跨层，不走 R1 写路径）。
     */
    private fun installDebugBridge() {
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
                rootProvider = { currentActivity?.window?.decorView },
                routeRegistry = DebugRouteRegistry(routes),
            )
            val bridge = DebugBridge(
                uiTreeProvider = { collectDebugUiTree(currentActivity?.window?.decorView) },
                actionHandler = actions::execute,
                screenshotProvider = { DebugScreenshot.capture(currentActivity) ?: ByteArray(0) },
            )
            bridge.start()
            // token 仅经 logcat 输出（AI 客户端抓取入口），不落盘不进包。
            Log.i(TAG, "[debug-bridge] listening on 127.0.0.1:${bridge.port} token=${bridge.token}")
        } catch (e: Exception) {
            Log.w(TAG, "debug-bridge 装配失败（不阻断启动）：${e.message}")
        }
    }

    companion object {
        private const val TAG = "GoodToolsApp"

        @Volatile
        private var runtime: GoodToolsRuntime? = null

        /** 栈顶 Activity（debug-bridge 的 rootProvider/uiTree/screenshot 端口消费）。 */
        @Volatile
        internal var currentActivity: Activity? = null

        private val activityTracker = object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                currentActivity = activity
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (currentActivity === activity) currentActivity = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        }

        /** 懒建单例：冷启不做装配重活；Binder 随调随起时也能拿到同一实例。 */
        fun runtime(context: Context): GoodToolsRuntime =
            runtime ?: synchronized(this) {
                runtime ?: GoodToolsRuntime(context.applicationContext).also { runtime = it }
            }
    }
}

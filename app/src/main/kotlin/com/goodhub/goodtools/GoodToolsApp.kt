// Application 级运行时锚点：MainActivity（HTTP 调试通道）与 McpBinderService
// （Binder 生产通道）共用同一份 :core 装配，避免双通道能力漂移。
// 调试桥（app-debug-bridge，debugImplementation）按变体装配：debug sourceSet 提供
// 真实实现，release sourceSet 提供空实现；主源码零引用桥接类，否则 Release 变体在
// compileReleaseKotlin 阶段即 Unresolved reference。
// UNCERTAIN: [2026-11-10] 真机未复验（端口/token 抓取与 Compose 树锚点密度）；
//   本页 UI 为 Compose——View 树语义树仅到 ComposeView 层级，细粒度锚点定位依赖
//   contentDescription，后续可加 Compose semantics 映射（域内待办）。
package com.goodhub.goodtools

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.amap.api.maps.MapsInitializer

class GoodToolsApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // 高德隐私合规（2026-12-22 换完整版 3D SDK）：完整版强制要求任何 SDK 接口调用前
        // 先声明隐私政策，否则 errorCode 555570 拒绝初始化（地图瓦片空白，模拟器复现）。
        MapsInitializer.updatePrivacyShow(this, true, true)
        MapsInitializer.updatePrivacyAgree(this, true)
        registerActivityLifecycleCallbacks(activityTracker)
        // R2 自更新：PackageInstaller 会话 commit 的结果回执（状态只进日志）。
        UpdateInstaller.registerStatusReceiver(this)
        if (BuildConfig.DEBUG) {
            DebugBridgeInstaller.install(this)
        }
    }

    companion object {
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

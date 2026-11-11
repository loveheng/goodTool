// 调试桥导航总线：Application 层（GoodToolsApp 装配 DebugRouteRegistry）与
// Compose 壳（AppShell 的 detail/tab/servicePage 内部状态）之间的跨层导航通道。
// 白名单硬边界在 DebugRouteRegistry（宿主只登记显式页面名，杜绝任意路由跳转）；
// 本总线只做投递——调用线程由库（DebugActions.navigate 的 runOnMain）保证主线程，
// Compose 状态写安全。壳未组合（App 后台/未挂载）时导航请求丢弃并留痕。
package com.goodhub.goodtools

import android.util.Log

object DebugNavBus {
    private const val TAG = "DebugNavBus"

    @Volatile
    internal var handler: ((String) -> Unit)? = null

    /** 页面导航请求；壳未挂载（AppShell 未组合）时丢弃并留痕。 */
    fun navigate(page: String) {
        val current = handler
        if (current == null) {
            Log.w(TAG, "navigate 丢弃（壳未挂载）: $page")
            return
        }
        current(page)
    }
}

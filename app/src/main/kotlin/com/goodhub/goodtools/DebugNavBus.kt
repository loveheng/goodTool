// 调试桥导航总线：Application 层（GoodToolsApp 装配 DebugRouteRegistry）与
// Compose 壳（AppShell 的 detail/tab/servicePage 内部状态）之间的跨层导航通道。
// 白名单硬边界在 DebugRouteRegistry（宿主只登记显式页面名，杜绝任意路由跳转）；
// 本总线只做投递——调用线程由库（DebugActions.navigate 的 runOnMain）保证主线程，
// Compose 状态写安全。壳未组合（App 后台/未挂载）时导航请求丢弃并留痕。
package com.goodhub.goodtools

import android.util.Log
import java.util.concurrent.atomic.AtomicLong

/** 壳导航效果（页面 → 壳三态变更的纯数据描述；AppShell 消费，门禁单测断言全页面有定义）。 */
sealed interface ShellRouteEffect {
    data class Tab(val index: Int) : ShellRouteEffect
    data class Detail(val domain: String) : ShellRouteEffect
    data object Service : ShellRouteEffect
}

object DebugNavBus {
    private const val TAG = "DebugNavBus"

    /** 固定结构页（壳三 Tab + MCP 服务页）——结构性页面，门禁 pin 断言防漂移。 */
    val SHELL_PAGE_NAMES = setOf("home", "capabilities", "settings", "service")

    /** 页面白名单 = 固定结构页 + 域详情页（从能力 hub 卡片清单 DOMAIN_IDS 自动派生；
     *  新增域页面加卡片即自动注册，无需另行登记）。 */
    val PAGE_NAMES: Set<String> = SHELL_PAGE_NAMES + DOMAIN_IDS

    /** 壳三态（tab/detail/servicePage）→ 当前路由 id 的推导（AppShell 与门禁单测同源消费）。 */
    fun deriveRoute(tab: Int, detail: String?, servicePage: Boolean): String? = when {
        servicePage -> "service"
        detail != null -> detail
        else -> when (tab) {
            0 -> "home"
            1 -> "capabilities"
            else -> "settings"
        }
    }

    /** 页面 → 壳效果：白名单页面必须有定义好的效果，门禁断言无 null（防 handler 分支漏写）。 */
    fun shellRouteEffect(page: String): ShellRouteEffect? = when (page) {
        "home" -> ShellRouteEffect.Tab(0)
        "capabilities" -> ShellRouteEffect.Tab(1)
        "settings" -> ShellRouteEffect.Tab(2)
        "service" -> ShellRouteEffect.Service
        in DOMAIN_IDS -> ShellRouteEffect.Detail(page)
        else -> null
    }

    @Volatile
    internal var handler: ((String) -> Unit)? = null

    /** 当前路由 id（调试桥 currentNodeProvider 消费）；字面量与能力图 node 声明一致。 */
    @Volatile
    var currentRoute: String? = null
        private set

    private val revisionCounter = AtomicLong(0)

    /** 状态自增版本号（路由变化即递增；调试桥 stateRevisionProvider 消费）。 */
    val stateRevision: Long get() = revisionCounter.get()

    /** 壳路由上报：同值幂等，变化才递增 revision。 */
    fun reportRoute(route: String?) {
        if (currentRoute == route) return
        currentRoute = route
        revisionCounter.incrementAndGet()
    }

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

// debug 变体：装配 AI 自动化调试桥（设备 loopback HTTP）。
// 0.3.0 起：能力图（CapabilityRegistry）+ 编排端点（/debug/capabilities、/debug/plan、
// /debug/runs）。真实实现住 debug sourceSet，主源码零引用桥接类——Release 变体不编译本文件。
// 页面字面量单一事实源 = DebugNavBus.PAGE_NAMES；门禁单测
// （debugTest/DebugBridgeGraphGateTest）断言白名单 / 能力图 / 壳推导三者同集。
package com.goodhub.goodtools

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.appdebugbridge.DebugBridge
import com.appdebugbridge.DebugRouteRegistry
import com.appdebugbridge.DebugScreenshot
import com.appdebugbridge.action.DebugActions
import com.appdebugbridge.actions.ActionDescriptor
import com.appdebugbridge.actions.ActionResult
import com.appdebugbridge.capabilities.CapabilityRegistry
import com.appdebugbridge.capabilities.EdgeKind
import com.appdebugbridge.capabilities.NodeScope
import com.appdebugbridge.capabilities.configure
import com.appdebugbridge.ui.collectDebugUiTree

object DebugBridgeInstaller {
    private const val TAG = "GoodToolsApp"

    /** 路由白名单（DebugRouteRegistry 消费）：由 PAGE_NAMES 单一事实源派生。 */
    internal val routes: Map<String, () -> Unit> =
        DebugNavBus.PAGE_NAMES.associateWith { page -> { DebugNavBus.navigate(page) } }

    /** 宿主自定义动作 handler 逻辑（ActionRegistry 校验与执行分派共用同一实现）。 */
    private fun navigateAction(args: Map<String, Any?>): Map<String, Any?> {
        val path = args["path"]?.toString()
        return when {
            path == null -> mapOf("ok" to false, "error" to "missing_path")
            !routes.containsKey(path) -> mapOf("ok" to false, "error" to "unknown_route")
            else -> {
                // 桥执行线程非主线程；壳是 Compose 状态写，必须切主线程。
                Handler(Looper.getMainLooper()).post { DebugNavBus.navigate(path) }
                mapOf("ok" to true)
            }
        }
    }

    /** 能力图节点显示名：固定结构页手书，域详情页从能力 hub 卡片派生（新增域自动同步）。 */
    private val nodeNames: Map<String, String> = buildMap {
        putAll(
            mapOf(
                "home" to "首页", "capabilities" to "能力页",
                "settings" to "设置页", "service" to "MCP 服务页",
            ),
        )
        domainEntries().forEach { put(it.domain, it.name) }
    }

    /** 能力图构造（装配与门禁单测共用）：nodeId = PAGE_NAMES（自动派生域清单），
     *  每节点挂 RESET 兜底边，保证 currentNode 未知或任意页面都能规划出落定路径。 */
    internal fun buildCapabilityRegistry(): CapabilityRegistry = CapabilityRegistry().apply {
        actionRegistry.register(
            ActionDescriptor("app_navigate", "全局路由直达（白名单页面）") { args, _ ->
                val r = navigateAction(args)
                ActionResult(r["ok"] == true, (r["error"] as? String))
            },
        )
        configure {
            domain("main", "主流程", "home") {
                node("home", nodeNames["home"] ?: "首页") {
                    DebugNavBus.PAGE_NAMES.filterNot { it == "home" }.forEach { target ->
                        edge("home_to_$target", target) {
                            step("app_navigate", mapOf("path" to target))
                        }
                    }
                }
                DebugNavBus.PAGE_NAMES.filterNot { it == "home" }.forEach { target ->
                    node(target, nodeNames[target] ?: target) {
                        resetEdge(target)
                    }
                }
            }
        }.freeze()
    }

    /** 失败只留痕、不阻断 App 启动；路由白名单 = 壳真实页面清单。 */
    fun install(app: Application) {
        try {
            val actions = DebugActions(
                rootProvider = { GoodToolsApp.currentActivity?.window?.decorView },
                routeRegistry = DebugRouteRegistry(routes),
            )
            val bridge = DebugBridge(
                uiTreeProvider = {
                    collectDebugUiTree(GoodToolsApp.currentActivity?.window?.decorView)
                },
                actionHandler = { actionId, args ->
                    // app_navigate 是宿主自定义动作（ActionRegistry 只管 freeze 校验，
                    // 执行分派仍走本 handler），须在此并入；其余动作交 DebugActions。
                    if (actionId == "app_navigate") navigateAction(args) else actions.execute(actionId, args)
                },
                screenshotProvider = {
                    DebugScreenshot.capture(GoodToolsApp.currentActivity) ?: ByteArray(0)
                },
                capabilityRegistry = buildCapabilityRegistry(),
                currentNodeProvider = { DebugNavBus.currentRoute },
                stateRevisionProvider = { DebugNavBus.stateRevision },
            )
            bridge.start()
            // token 仅经 logcat 输出（AI 客户端抓取入口），不落盘不进包。
            Log.i(TAG, "[debug-bridge] listening on 127.0.0.1:${bridge.port} token=${bridge.token}")
        } catch (e: Exception) {
            Log.w(TAG, "debug-bridge 装配失败（不阻断启动）：${e.message}")
        }
    }

    /** NodeScope 扩展：RESET 兜底边（回首页）——防 NO_RESET_EDGE_AVAILABLE。
     *  edgeId 全图唯一（freeze 校验），故带节点前缀。 */
    private fun NodeScope.resetEdge(nodeId: String) {
        edge("${nodeId}_reset_to_home", "home", kind = EdgeKind.RESET) {
            step("app_navigate", mapOf("path" to "home"))
        }
    }
}

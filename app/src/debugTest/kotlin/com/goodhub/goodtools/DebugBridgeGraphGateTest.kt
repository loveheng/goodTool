// 机械门禁：调试桥页面字面量三处同源断言（方案 B）。
// 新增/改名/删除页面时只应改 DebugNavBus.PAGE_NAMES 与能力图声明；
// 任一处漏改 → 本测试变红（:app:testDebugUnitTest，门禁链一部分）。
package com.goodhub.goodtools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DebugBridgeGraphGateTest {

    /** 能力图 nodeId 集合 == 页面白名单（含 freeze 校验：悬空边/重复 id/未注册动作会在此抛异常）。 */
    @Test
    fun capability_graph_nodes_match_page_names() {
        val registry = DebugBridgeInstaller.buildCapabilityRegistry().freeze()
        assertEquals(DebugNavBus.PAGE_NAMES, registry.nodes().map { it.nodeId }.toSet())
        assertEquals("home", registry.entryNodeId())
    }

    /** 路由白名单（DebugRouteRegistry 来源）键集合 == 页面白名单。 */
    @Test
    fun route_registry_keys_match_page_names() {
        assertEquals(DebugNavBus.PAGE_NAMES, DebugBridgeInstaller.routes.keys)
    }

    /** 壳路由推导：取值不越白名单，且全白名单可被推导覆盖（逐页可达性）。 */
    @Test
    fun shell_route_derivation_covers_page_names() {
        val produced = mutableSetOf<String>()
        for (tab in 0..2) {
            for (servicePage in listOf(false, true)) {
                for (detail in (DebugNavBus.PAGE_NAMES + null)) {
                    val route = DebugNavBus.deriveRoute(tab, detail, servicePage)
                    if (route != null) {
                        assertTrue(DebugNavBus.PAGE_NAMES.contains(route), "路由越出白名单: $route")
                        produced += route
                    }
                }
            }
        }
        assertEquals(DebugNavBus.PAGE_NAMES, produced)
    }

    /** 页面 → 壳效果：白名单每页必须有定义（防 AppShell handler 分支漏写致导航静默无效）。 */
    @Test
    fun shell_route_effect_defined_for_all_page_names() {
        DebugNavBus.PAGE_NAMES.forEach { page ->
            assertNotNull(DebugNavBus.shellRouteEffect(page), "页面缺少壳效果: $page")
        }
    }

    /** 固定结构页 pin：壳 Tab / 服务页属结构性页面，PAGE_NAMES 域部分改由
     *  能力 hub 卡片（DOMAIN_IDS）自动派生，此断言仅钉住结构页防误删。 */
    @Test
    fun shell_page_names_pinned() {
        assertEquals(
            setOf("home", "capabilities", "settings", "service"),
            DebugNavBus.SHELL_PAGE_NAMES,
        )
    }
}

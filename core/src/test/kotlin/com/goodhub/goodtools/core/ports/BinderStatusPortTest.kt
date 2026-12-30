// BinderStatusPort 状态机回归（ui-rewrite #23 断连透出）：迁移通知 + 幂等上报 + 监听移除。
package com.goodhub.goodtools.core.ports

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BinderStatusPortTest {

    @Test
    fun `初始态为未连接且无时间戳`() {
        val port = InMemoryBinderStatusPort()
        assertEquals(BinderConnectionState.UNBOUND, port.state, "初始应为 UNBOUND")
        assertNull(port.lastChangedAt, "未上报过不应有时间戳")
    }

    @Test
    fun `上报驱动状态迁移并通知监听`() {
        val port = InMemoryBinderStatusPort()
        val seen = mutableListOf<BinderConnectionState>()
        port.addListener { seen.add(port.state) }
        port.report(BinderConnectionState.CONNECTED, at = 1_000L)
        port.report(BinderConnectionState.DISCONNECTED, at = 2_000L)
        assertEquals(BinderConnectionState.DISCONNECTED, port.state, "末次上报应生效")
        assertEquals(2_000L, port.lastChangedAt, "时间戳应取最近一次变化")
        assertEquals(
            listOf(BinderConnectionState.CONNECTED, BinderConnectionState.DISCONNECTED),
            seen,
            "监听应按序收到两次迁移",
        )
    }

    @Test
    fun `同态重复上报幂等不通知不刷新时间戳`() {
        val port = InMemoryBinderStatusPort()
        var notified = 0
        port.addListener { notified++ }
        port.report(BinderConnectionState.CONNECTED, at = 1_000L)
        port.report(BinderConnectionState.CONNECTED, at = 9_999L)
        assertEquals(1, notified, "同态重复上报不应通知")
        assertEquals(1_000L, port.lastChangedAt, "幂等上报不应刷新时间戳")
    }

    @Test
    fun `移除监听后不再通知`() {
        val port = InMemoryBinderStatusPort()
        var notified = 0
        val listener: () -> Unit = { notified++ }
        port.addListener(listener)
        port.removeListener(listener)
        port.report(BinderConnectionState.CONNECTED)
        assertEquals(0, notified, "移除后不应通知")
    }
}

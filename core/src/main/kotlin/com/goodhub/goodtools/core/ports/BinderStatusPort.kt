// Binder 生产通道连接状态端口（ui-rewrite #23）：McpBinderService 生命周期钩子写，
// 调试页读——断连此前无状态源（仅 onDestroy，无 onBind/onUnbind 广播），宿主断连在
// 调试页不可见。:core 纯 JVM（R4）：状态本体是内存事实，平台侧只负责上报时机。
package com.goodhub.goodtools.core.ports

import java.util.concurrent.CopyOnWriteArrayList

/** Binder 通道连接状态。 */
enum class BinderConnectionState {
    /** 宿主从未绑定（本进程启动后无 goodhub 连接过）。 */
    UNBOUND,
    /** 宿主已绑定，Binder 通道可用。 */
    CONNECTED,
    /** 曾连接后断开（宿主解绑或服务被销毁）。 */
    DISCONNECTED,
}

/** Binder 通道状态端口：写侧 = 服务生命周期回调，读侧 = 调试页状态行。 */
interface BinderStatusPort {
    val state: BinderConnectionState

    /** 最近一次状态变化的 epoch ms；从未变化为 null。 */
    val lastChangedAt: Long?

    /** 上报状态；与当前态相同为幂等空操作（不通知监听、不刷新时间戳）。 */
    fun report(state: BinderConnectionState, at: Long = System.currentTimeMillis())

    fun addListener(listener: () -> Unit)

    fun removeListener(listener: () -> Unit)
}

/** 内存实现：GoodToolsRuntime 单点暴露，服务（写）与调试页（读）共用同例。 */
class InMemoryBinderStatusPort : BinderStatusPort {

    @Volatile
    override var state: BinderConnectionState = BinderConnectionState.UNBOUND
        private set

    @Volatile
    override var lastChangedAt: Long? = null
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    override fun report(state: BinderConnectionState, at: Long) {
        if (this.state == state) return
        this.state = state
        lastChangedAt = at
        listeners.forEach { it() }
    }

    override fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    override fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }
}

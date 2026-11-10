// Application 级运行时锚点：MainActivity（HTTP 调试通道）与 McpBinderService
// （Binder 生产通道）共用同一份 :core 装配，避免双通道能力漂移。
package com.goodhub.goodtools

import android.app.Application
import android.content.Context

class GoodToolsApp : Application() {
    companion object {
        @Volatile
        private var runtime: GoodToolsRuntime? = null

        /** 懒建单例：冷启不做装配重活；Binder 随调随起时也能拿到同一实例。 */
        fun runtime(context: Context): GoodToolsRuntime =
            runtime ?: synchronized(this) {
                runtime ?: GoodToolsRuntime(context.applicationContext).also { runtime = it }
            }
    }
}

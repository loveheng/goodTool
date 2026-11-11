// release 变体：调试桥为 debugImplementation 依赖，Release 包零桥接面。
package com.goodhub.goodtools

import android.app.Application

object DebugBridgeInstaller {
    fun install(app: Application) = Unit
}

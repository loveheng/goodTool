// 前台服务保活（McpController.foregroundStarter 的宿主实现）。
// 对齐生产壳 flutter_foreground_task 的「常驻通知 + START_STICKY」口径；
// Android 14 需 FOREGROUND_SERVICE(_DATA_SYNC) 权限 + manifest foregroundServiceType。
package com.goodhub.goodtools

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

class McpForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "MCP 服务",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "本地 MCP 服务端保活" }
        manager.createNotificationChannel(channel)
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mcp)
            .setContentTitle("goodTools MCP 服务")
            .setContentText("本地 MCP 服务端运行中")
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "mcp_service"
        const val NOTIFICATION_ID = 1001

        /** 后台启动受限时异常上抛，由 McpController 的 [DEGRADE][fg_unavailable] 透出，
         *  不阻断回环 HTTP 服务（fail-open 是内核既定取舍）。 */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, McpForegroundService::class.java))
        }
    }
}

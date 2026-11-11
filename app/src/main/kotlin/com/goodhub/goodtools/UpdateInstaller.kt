// 系统安装器通道（源 = lib/update/installer.dart + 旧版 MainActivity 原生实现）。
// 用 PackageInstaller 会话 API 直接读本地 APK 写入安装会话，绕开
// ACTION_VIEW + FileProvider 的跨应用 URI 授权在 Android 14+ 上
// 不稳定导致「软件包无效」的坑。
package com.goodhub.goodtools

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import java.io.File

class UpdateInstaller(private val context: Context) {

    /** 本应用是否已获「安装未知应用」授权（Android 14+ 自更新前置）。 */
    fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** 拉起系统「安装未知应用」授权开关页（直达本应用条目）。 */
    fun openUnknownSourceSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * 拉起系统安装器安装 APK（Android 14+ 可靠的自更新方式）：
     * 会话写入 → commit → 系统安装器接管。返回会话提交状态串；
     * 安装最终结果经 [ACTION_INSTALL_STATUS] 广播回执（[registerStatusReceiver] 接收）。
     */
    fun installApk(path: String): String {
        val apk = File(path)
        if (!apk.exists()) throw IllegalArgumentException("安装包不存在：$path")
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            apk.inputStream().use { input ->
                session.openWrite("update.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val pending = PendingIntent.getBroadcast(
                context,
                sessionId,
                Intent(ACTION_INSTALL_STATUS).setPackage(context.packageName),
                PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
            return "install_committed_session_$sessionId"
        } finally {
            session.close()
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "com.goodhub.goodtools.ACTION_INSTALL_STATUS"
        private const val TAG = "UpdateInstaller"

        /** 安装结果回执接收：注册一次（GoodToolsApp.onCreate），状态只进日志。 */
        fun registerStatusReceiver(context: Context) {
            context.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(recv: Context, intent: Intent) {
                        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
                        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                        Log.i(TAG, "install status=$status message=$message")
                    }
                },
                IntentFilter(ACTION_INSTALL_STATUS),
                Context.RECEIVER_NOT_EXPORTED,
            )
        }
    }
}

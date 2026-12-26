// 本地 ZIP 备份（geo S3 §4.3）：MediaStore Downloads 落盘 + 分享。
// ZIP 纯算下沉 :core（BackupZip，T3：UI 层禁直调 Store 类型）——本壳只做
// 快照数据收集（port 只读）+ 系统落盘；附件为图库 URI 引用，ZIP 只含快照数据不打包照片。
package com.goodhub.goodtools

import android.content.Context
import android.os.Environment
import com.goodhub.goodtools.core.service.GeoMarker
import com.goodhub.goodtools.core.service.MarkerGroup
import com.goodhub.goodtools.core.service.exportBackupZip
import java.io.OutputStream

object BackupExporter {

    /** 打包标记快照 + 附件 → Download 目录；返回文件名，失败抛异常由调用方转 notice。 */
    fun exportZip(context: Context, markers: List<GeoMarker>, groups: List<MarkerGroup>): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US)
            .format(java.util.Date())
        val fileName = "goodtools_backup_$stamp.zip"

        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/zip")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Download 目录写入被拒")
        resolver.openOutputStream(uri)?.use { out ->
            writeZip(out, markers, context)
        } ?: throw IllegalStateException("Download 目录写入流打开失败")
        return fileName
    }

    private fun writeZip(out: OutputStream, markers: List<GeoMarker>, context: Context) {
        // 图库引用模式：附件为 MediaStore URI（照片本体在用户图库），ZIP 只含快照数据不打包照片。
        exportBackupZip(out, markers, emptyList()) { null }
    }
}

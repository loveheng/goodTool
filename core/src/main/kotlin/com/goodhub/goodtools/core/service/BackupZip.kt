// 备份 ZIP 纯算（geo S3）：快照 JSON + 附件打包——纯 JVM（R4 禁 android.*）。
// 附件内容以回调注入（:app 沙盒读取），core 不接触文件系统与存储类型（R5/T3 口径）。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.service.exportMarkersJson
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 打包标记快照（全量保真 JSON）+ 附件到输出流。
 *  attachmentContent：相对路径 → 文件字节；返回 null = 断链跳过（不中断备份）。 */
fun exportBackupZip(
    out: OutputStream,
    markers: List<GeoMarker>,
    groups: List<MarkerGroup>,
    attachmentContent: (String) -> ByteArray?,
) {
    ZipOutputStream(out).use { zip ->
        zip.putNextEntry(ZipEntry("goodtools_markers.json"))
        zip.write(exportMarkersJson(markers, groups).toByteArray())
        zip.closeEntry()
        // 图库引用模式：附件为 MediaStore URI（照片本体在用户图库），ZIP 只含快照数据不打包照片。
    }
}

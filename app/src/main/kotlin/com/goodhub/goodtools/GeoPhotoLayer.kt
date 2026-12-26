// 图库照片层（geo 照片上地图）：查询图库带拍摄 GPS 的照片，按坐标渲染在地图画布上。
// 与收藏标记彻底解耦（用户裁决）：照片只和地图有关系，不挂在任何 marker 上。
// 口径：
// - 数据源 = MediaStore.Images（LIMIT 内取最近照片），GPS 从 EXIF 读取（MediaStore 的
//   LATITUDE/LONGITUDE 列在多数机型不填充，不可靠）；
// - 全程挂 IO 调度器（EXIF 文件读取，单张毫秒级，LIMIT 内总量可控）；
// - fail-closed：无 READ_MEDIA_IMAGES 权限/查询失败 = 空列表，照片层不显示（不崩）。
package com.goodhub.goodtools

import android.content.Context
import android.media.ExifInterface
import android.provider.MediaStore
import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一枚「地图照片」：图库照片的拍摄坐标（GCJ-02 直用，见下）与引用。 */
data class GeoPhotoOverlay(
    val uri: String,
    val lat: Double,
    val lng: Double,
)

object GeoPhotoLayer {

    private const val LIMIT = 200

    /** 查询图库最近照片中带拍摄 GPS 的（EXIF），返回按拍摄时间倒序的地图照片列表。
     *  挂 IO 调度器；无权限/查询失败返回空列表（fail-closed）。 */
    suspend fun queryGeoPhotos(context: Context): List<GeoPhotoOverlay> = withContext(Dispatchers.IO) {
        runCatching { queryImpl(context) }.getOrDefault(emptyList())
    }

    private fun queryImpl(context: Context): List<GeoPhotoOverlay> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
        )
        val photos = mutableListOf<GeoPhotoOverlay>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext() && photos.size < LIMIT) {
                // EXIF 从 content URI 流读取：scoped storage 下禁止直接文件路径访问（Android 11+）。
                val uri = "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/${cursor.getLong(idCol)}"
                val exif = runCatching {
                    context.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use {
                        ExifInterface(it)
                    }
                }.getOrNull() ?: continue
                val latLong = FloatArray(2)
                if (!exif.getLatLong(latLong)) continue
                // EXIF GPS 是 WGS-84：地图渲染要求 GCJ-02（境内偏移、境外直通，CoordConvert 统一口径）。
                val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(latLong[0].toDouble(), latLong[1].toDouble()))
                photos += GeoPhotoOverlay(uri, gcj.lat, gcj.lng)
            }

        }
        return photos
    }
}

// 离线地图端口（R4 纯 Kotlin 投影）：城市/省级离线包的查询与下载管理。
// 实现在 :app（AmapOfflineMapPort 包 AMap OfflineMapManager）；UI 只消费投影。
package com.goodhub.goodtools.core.ports

/** 离线地图包投影（省级或城市级）。state 为 SDK 原始状态码透传，progress 0-100。 */
data class OfflinePackageView(
    val name: String,
    val code: String,
    /** 行政区划码（省级=省代码，城市=城市 adcode；前 2 位为省归属，UI 分组依据）。 */
    val adcode: String,
    val state: Int,
    val progress: Int,
    val sizeBytes: Long,
    val version: String?,
)

interface OfflineMapPort {
    /** 全部省级离线包（含各包状态/进度/大小）；需网络拉取，失败回空表。 */
    fun provinces(): List<OfflinePackageView>

    /** 全部城市级离线包（含各包状态/进度/大小）；需网络拉取，失败回空表。 */
    fun cities(): List<OfflinePackageView>

    /** 按省份名下载省级离线包；返回是否成功发起。 */
    fun download(provinceName: String): Boolean

    /** 按城市名下载城市级离线包；返回是否成功发起。 */
    fun downloadCity(cityName: String): Boolean

    /** 暂停下载（按省份/城市名）。 */
    fun pause(name: String): Boolean

    /** 删除离线包（按 code）。 */
    fun remove(code: String): Boolean
}

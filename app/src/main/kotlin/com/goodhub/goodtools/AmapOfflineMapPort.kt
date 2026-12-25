// 离线地图端口实现（R1/R5 口径）：包装 AMap OfflineMapManager，
// 下载/删除写路径仅供 UI 测距 tab 离线管理卡使用；进度读取走 SDK 快照（轮询刷新）。
package com.goodhub.goodtools

import android.content.Context
import com.amap.api.maps.offlinemap.OfflineMapProvince
import com.amap.api.maps.offlinemap.OfflineMapManager
import com.goodhub.goodtools.core.ports.OfflineMapPort
import com.goodhub.goodtools.core.ports.OfflinePackageView

class AmapOfflineMapPort(private val context: Context) : OfflineMapPort {

    /** completeCode 跨版本兼容：11.3.300 合并包 getter 为规范 getCompleteCode（属性直读），
     *  9.8.3 低版本轮次 getter 为 getcompleteCode（非 JavaBean，属性语法不可见）——按名反射取。 */
    private fun OfflineMapProvince.completeCodeCompat(): Int {
        val m = this@completeCodeCompat::class.java.methods.first {
            it.name.equals("getcompleteCode", ignoreCase = true) && it.parameterCount == 0
        }
        return m.invoke(this) as Int
    }

    // 构造 throws Exception（SDK 签名如此）：懒加载捕获，失败回 null 并在访问点 fail-closed。
    private val manager: OfflineMapManager? by lazy {
        try {
            OfflineMapManager(
                context.applicationContext,
                object : OfflineMapManager.OfflineMapDownloadListener {
                    override fun onDownload(state: Int, completeCode: Int, cityName: String) = Unit
                    override fun onCheckUpdate(isNew: Boolean, name: String) = Unit
                    override fun onRemove(success: Boolean, code: String, name: String) = Unit
                },
            )
        } catch (e: Exception) {
            null
        }
    }

    override fun provinces(): List<OfflinePackageView> {
        val m = manager ?: return emptyList()
        return try {
            m.offlineMapProvinceList.map { p ->
                OfflinePackageView(
                    name = p.provinceName,
                    code = p.provinceCode,
                    adcode = p.provinceCode,
                    state = p.state,
                    progress = p.completeCodeCompat(),
                    sizeBytes = p.size,
                    version = p.version,
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun cities(): List<OfflinePackageView> {
        val m = manager ?: return emptyList()
        return try {
            m.offlineMapCityList.map { c ->
                OfflinePackageView(
                    name = c.city,
                    code = c.code,
                    adcode = c.adcode,
                    state = c.state,
                    // SDK 命名不一致：OfflineMapCity 为 getcompleteCode（小写 c），属性语法无法映射
                    progress = c.getcompleteCode(),
                    sizeBytes = c.size,
                    version = c.version,
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun download(provinceName: String): Boolean {
        val m = manager ?: return false
        return try {
            m.downloadByProvinceName(provinceName)
            true
        } catch (e: Exception) {
            false
        }
    }

    override fun downloadCity(cityName: String): Boolean {
        val m = manager ?: return false
        return try {
            m.downloadByCityName(cityName)
            true
        } catch (e: Exception) {
            false
        }
    }

    override fun pause(name: String): Boolean {
        val m = manager ?: return false
        return try {
            m.pauseByName(name)
            true
        } catch (e: Exception) {
            false
        }
    }

    override fun remove(code: String): Boolean {
        val m = manager ?: return false
        return try {
            m.remove(code)
            true
        } catch (e: Exception) {
            false
        }
    }
}

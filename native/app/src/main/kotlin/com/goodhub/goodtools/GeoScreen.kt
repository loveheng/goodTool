// 地图子页：高德 REST 静态图 + LBS 搜索 + 坐标纠偏（零 Native Key）。
// 静态图 URL 与 LBS 均走 :core 类型化端口；与 MCP geo 工具面共用同一份 AmapHttpProvider。
// 位图用 JDK/Android 原生 HttpURLConnection + BitmapFactory 异步加载，零新依赖。
package com.goodhub.goodtools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.GeoLbsPort
import com.goodhub.goodtools.core.ports.GeoMapPort
import com.goodhub.goodtools.core.ports.GeoPort
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoStaticMapView
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "GeoScreen"

private fun loadBitmap(url: String): Bitmap? {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 8_000
    conn.readTimeout = 8_000
    return try {
        conn.connect()
        conn.inputStream.use { BitmapFactory.decodeStream(it) }
    } finally {
        conn.disconnect()
    }
}

@Composable
fun GeoScreen(
    geoMapPort: GeoMapPort,
    geoLbsPort: GeoLbsPort,
    geoPort: GeoPort,
    onBack: () -> Unit,
) {
    val main = remember { Handler(Looper.getMainLooper()) }
    var query by remember { mutableStateOf("") }
    var searchView by remember { mutableStateOf<GeoSearchView?>(null) }
    var searching by remember { mutableStateOf(false) }
    var lat by remember { mutableStateOf("39.9042") }
    var lng by remember { mutableStateOf("116.4074") }
    var mapView by remember { mutableStateOf<GeoStaticMapView?>(null) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var loadingMap by remember { mutableStateOf(false) }
    var convertView by remember { mutableStateOf<GeoView?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun refreshMap(latValue: Double, lngValue: Double) {
        loadingMap = true
        Thread {
            // 异常转类型化失败视图并留日志，fail-visible 非静默降级。
            val view = try {
                geoMapPort.staticMapUrl(latValue, lngValue, label = "选点")
            } catch (e: Exception) {
                Log.w(TAG, "静态图 URL 构建异常: ${e.message}")
                GeoStaticMapView(ok = false, errorCode = "ERR_GEO_STATIC_MAP", message = e.message)
            }
            val bitmap = if (view.ok && view.url != null) {
                try {
                    loadBitmap(view.url!!)
                } catch (e: Exception) {
                    Log.w(TAG, "静态图下载失败: ${e.message}")
                    null
                }
            } else {
                null
            }
            main.post {
                mapView = view
                image = bitmap?.asImageBitmap()
                loadingMap = false
            }
        }.start()
    }

    fun runSearch(keywords: String) {
        searching = true
        Thread {
            val view = try {
                geoLbsPort.searchPlaces(keywords)
            } catch (e: Exception) {
                Log.w(TAG, "LBS 搜索异常: ${e.message}")
                GeoSearchView(ok = false, errorCode = "ERR_GEO_SEARCH", message = e.message)
            }
            main.post {
                searchView = view
                searching = false
            }
        }.start()
    }

    fun coordinates(): Pair<Double, Double>? {
        val latValue = lat.toDoubleOrNull()
        val lngValue = lng.toDoubleOrNull()
        if (latValue == null || lngValue == null) {
            notice = "请输入合法经纬度"
            return null
        }
        notice = null
        return latValue to lngValue
    }

    fun pick(place: PlaceView) {
        lat = place.lat.toString()
        lng = place.lng.toString()
        refreshMap(place.lat, place.lng)
    }

    val currentNotice = notice

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("地图", style = MaterialTheme.typography.headlineSmall)
        }
        Text("高德 REST 静态图与 LBS 先行，零 Native Key；未配 Web Key 时 fail-closed 回机器码。")
        if (currentNotice != null) Text(currentNotice)

        GeoSearchCard(
            query = query,
            onQueryChange = { query = it },
            onSearch = { if (query.isNotBlank()) runSearch(query.trim()) },
            view = searchView,
            loading = searching,
            onPick = { place -> pick(place) },
        )
        GeoStaticMapCard(
            lat = lat,
            onLatChange = { lat = it },
            lng = lng,
            onLngChange = { lng = it },
            onRefresh = {
                val point = coordinates()
                if (point != null) refreshMap(point.first, point.second)
            },
            view = mapView,
            image = image,
            loading = loadingMap,
        )
        GeoConvertCard(
            onConvert = {
                val point = coordinates()
                if (point != null) convertView = geoPort.convertPoint(point.first, point.second)
            },
            view = convertView,
        )
    }
}

// 地图子页组件：LBS 搜索卡、静态图卡与坐标纠偏卡。
package com.goodhub.goodtools

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoStaticMapView
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView

@Composable
fun GeoSearchCard(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    view: GeoSearchView?,
    loading: Boolean,
    onPick: (PlaceView) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("LBS 搜索", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("地点关键词") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = onSearch) { Text("搜索") }
            if (loading) {
                Text("搜索中…")
            } else if (view == null) {
                Text("输入关键词搜索地点（geocode + POI 双源合并）。")
            } else if (!view.ok) {
                val code = view.errorCode ?: "ERROR"
                Text("$code：${view.message ?: "未知错误"}")
            } else {
                if (view.places.isEmpty()) Text("查无此地点")
                for (place in view.places.take(8)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(place.name)
                            val address = place.address
                            if (address != null) Text(address)
                            Text(place.formatted)
                        }
                        TextButton(onClick = { onPick(place) }) { Text("设为选点") }
                    }
                }
                for (warning in view.warnings) {
                    Text("告警：$warning")
                }
            }
        }
    }
}

@Composable
fun GeoStaticMapCard(
    lat: String,
    onLatChange: (String) -> Unit,
    lng: String,
    onLngChange: (String) -> Unit,
    onRefresh: () -> Unit,
    view: GeoStaticMapView?,
    image: ImageBitmap?,
    loading: Boolean,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("高德静态图", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = lat,
                onValueChange = onLatChange,
                label = { Text("纬度") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = lng,
                onValueChange = onLngChange,
                label = { Text("经度") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = onRefresh) { Text("刷新静态图") }
            if (loading) {
                Text("加载中…")
            } else if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = "高德静态图",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                )
            } else if (view == null) {
                Text("点击刷新按选点生成静态图（需高德 Web Key）。")
            } else {
                val code = view.errorCode ?: "ERROR"
                Text("$code：${view.message ?: "静态图未就绪"}")
                if (code == "ERR_AMAP_KEY_MISSING") {
                    Text("请到设置页配置高德 Web 服务 Key。")
                }
            }
        }
    }
}

@Composable
fun GeoConvertCard(onConvert: () -> Unit, view: GeoView?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("坐标纠偏", style = MaterialTheme.typography.titleMedium)
            Button(onClick = onConvert) { Text("按当前经纬度换算三系") }
            if (view == null) {
                Text("WGS84 → GCJ02 → BD09（纯内核，零出网）。")
            } else if (!view.ok) {
                val code = view.errorCode ?: "ERROR"
                Text("$code：${view.message ?: "未知错误"}")
            } else {
                for (point in view.points) {
                    Text("${point.label}：${point.formatted}")
                }
            }
        }
    }
}

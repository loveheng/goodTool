// 天气子页四张卡片：输入态局部自持，动作全部由主屏注入。
package com.goodhub.goodtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.CitySearchView
import com.goodhub.goodtools.core.ports.WeatherCityOptionView
import com.goodhub.goodtools.core.ports.WeatherView
import com.goodhub.goodtools.core.service.WeatherCity

@Composable
fun CityListCard(
    cities: List<WeatherCity>,
    onSelect: (WeatherCity) -> Unit,
    onDelete: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("已添加城市（${cities.size}）", style = MaterialTheme.typography.titleMedium)
            if (cities.isEmpty()) Text("暂无城市；可在下方按坐标或搜索添加。")
            for (city in cities) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(city.name)
                        Text("${city.lat}, ${city.lng}")
                    }
                    TextButton(onClick = { onSelect(city) }) { Text("天气") }
                    TextButton(onClick = { onDelete(city.id) }) { Text("删除") }
                }
            }
        }
    }
}

@Composable
fun CityAddCard(onAdd: (String, Double, Double, String?) -> Unit) {
    var name by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf("") }
    var lng by remember { mutableStateOf("") }
    var locationId by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("按坐标添加", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("城市名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = lat,
                onValueChange = { lat = it },
                label = { Text("纬度") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = lng,
                onValueChange = { lng = it },
                label = { Text("经度") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = locationId,
                onValueChange = { locationId = it },
                label = { Text("LocationId（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val currentError = error
            if (currentError != null) Text(currentError)
            Button(onClick = {
                val latValue = lat.toDoubleOrNull()
                val lngValue = lng.toDoubleOrNull()
                if (name.isBlank() || latValue == null || lngValue == null) {
                    error = "请填写名称与合法经纬度"
                } else {
                    error = null
                    onAdd(name.trim(), latValue, lngValue, locationId.trim().takeIf { it.isNotEmpty() })
                    name = ""
                    lat = ""
                    lng = ""
                    locationId = ""
                }
            }) { Text("添加城市") }
        }
    }
}

@Composable
fun CitySearchCard(
    search: CitySearchView?,
    onSearch: (String) -> Unit,
    onAddOption: (WeatherCityOptionView) -> Unit,
) {
    var query by remember { mutableStateOf("") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("城市搜索", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("城市名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = {
                if (query.isNotBlank()) onSearch(query.trim())
            }) { Text("搜索") }

            if (search != null) {
                if (!search.ok) {
                    val code = search.errorCode ?: "ERROR"
                    val message = search.message ?: "未知错误"
                    Text("$code：$message")
                    val suggestion = search.suggestion
                    if (suggestion != null) Text("建议：$suggestion")
                } else if (search.options.isEmpty()) {
                    Text("查无此城（成功空列表）")
                } else {
                    for (option in search.options) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(option.name)
                                Text("${option.lat}, ${option.lng}")
                            }
                            TextButton(onClick = { onAddOption(option) }) { Text("添加") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WeatherDetailCard(view: WeatherView) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("天气详情", style = MaterialTheme.typography.titleMedium)
            if (!view.ok) {
                val code = view.errorCode ?: "ERROR"
                val message = view.message ?: "未知错误"
                Text("$code：$message")
                val suggestion = view.suggestion
                if (suggestion != null) {
                    Text("建议：$suggestion（和风 Key 与 Host 可在设置页配置）")
                }
            } else {
                Text("城市：${view.city ?: "—"}")
                Text("更新：${view.updateTime ?: "—"}")
                val now = view.now
                if (now != null) {
                    Text("实况：${now.text}")
                    Text("温度 ${now.temp ?: "—"} / 体感 ${now.feelsLike ?: "—"} / 湿度 ${now.humidity ?: "—"}")
                    Text("风：${now.windDir ?: "—"} ${now.windScale ?: "—"}")
                }
                for (day in view.days) {
                    Text("${day.date} ${day.textDay} ${day.tempRange}")
                }
                for (alert in view.alerts) {
                    Text("预警：${alert.title} ${alert.severity ?: ""}")
                    val description = alert.description
                    if (description != null) Text(description)
                }
                if (view.isCached) Text("（命中缓存）")
            }
        }
    }
}

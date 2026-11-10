// 天气子页：城市列表 / 增删 / 搜索与天气详情，全部走类型化端口。
// 出网取数与城市写都放后台线程，结果切主线程再动 Compose 状态。
package com.goodhub.goodtools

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
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.CitySearchView
import com.goodhub.goodtools.core.ports.WeatherPort
import com.goodhub.goodtools.core.ports.WeatherView
import com.goodhub.goodtools.core.service.WeatherCity

private const val TAG = "WeatherScreen"

@Composable
fun WeatherScreen(port: WeatherPort, cityPort: WeatherCityPort, onBack: () -> Unit) {
    var cities by remember { mutableStateOf(cityPort.cities()) }
    var view by remember { mutableStateOf<WeatherView?>(null) }
    var search by remember { mutableStateOf<CitySearchView?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val main = remember { Handler(Looper.getMainLooper()) }

    fun applyCityResult(result: CityWriteResult) {
        cities = result.cities
        notice = if (result.ok) {
            "城市列表已更新"
        } else {
            buildString {
                append(result.errorCode ?: "WRITE_FAILED")
                result.message?.let { append("：$it") }
                result.suggestion?.let { append("（$it）") }
            }
        }
    }

    fun writeCity(block: () -> CityWriteResult) {
        Thread {
            // 异常转类型化失败结果并留日志，fail-visible 非静默降级。
            val result = try {
                block()
            } catch (e: Exception) {
                Log.w(TAG, "城市写异常: ${e.message}")
                CityWriteResult(false, cityPort.cities(), "WRITE_EXCEPTION", e.message)
            }
            main.post { applyCityResult(result) }
        }.start()
    }

    fun loadWeather(city: WeatherCity) {
        loading = true
        Thread {
            val result = try {
                port.forecast(lat = city.lat, lng = city.lng, days = 3)
            } catch (e: Exception) {
                Log.w(TAG, "天气取数异常: ${e.message}")
                WeatherView(ok = false, errorCode = "WEATHER_UI_EXCEPTION", message = e.message)
            }
            main.post {
                view = result
                loading = false
            }
        }.start()
    }

    fun runSearch(query: String) {
        Thread {
            val result = try {
                port.searchCity(query)
            } catch (e: Exception) {
                Log.w(TAG, "城市搜索异常: ${e.message}")
                CitySearchView(ok = false, errorCode = "CITY_SEARCH_EXCEPTION", message = e.message)
            }
            main.post { search = result }
        }.start()
    }

    val currentNotice = notice
    val currentView = view

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("天气", style = MaterialTheme.typography.headlineSmall)
        }
        Text("与 MCP 工具面共用同一 WeatherProvider（缓存与频控同源）；未配和风 Key 时 fail-closed 回机器码。")
        if (currentNotice != null) Text(currentNotice)

        CityListCard(
            cities = cities,
            onSelect = { city -> loadWeather(city) },
            onDelete = { id -> writeCity { cityPort.delete(id) } },
        )
        CityAddCard { name, lat, lng, locationId ->
            writeCity { cityPort.add(name, lat, lng, locationId) }
        }
        CitySearchCard(
            search = search,
            onSearch = { query -> runSearch(query) },
            onAddOption = { option ->
                writeCity {
                    cityPort.add(option.name, option.lat, option.lng, option.locationId)
                }
            },
        )

        if (loading) Text("取数中…")
        if (currentView != null) WeatherDetailCard(currentView)
    }
}

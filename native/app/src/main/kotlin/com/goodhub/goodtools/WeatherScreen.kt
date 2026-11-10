// 天气子页：手风琴城市卡 + 底部胶囊搜索条，对齐 lib/ui/weather_page.dart。
// 与 MCP 工具面共用同一 WeatherProvider（缓存与频控同源）；城市增删经 dispatchUser。
// 出网取数与城市写都放后台线程，结果切主线程再动 Compose 状态。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.goodhub.goodtools.core.ports.CitySearchView
import com.goodhub.goodtools.core.ports.WeatherPort
import com.goodhub.goodtools.core.ports.WeatherView
import com.goodhub.goodtools.core.service.WeatherCity

private const val TAG = "WeatherScreen"

@Composable
fun WeatherScreen(
    port: WeatherPort,
    cityPort: WeatherCityPort,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onMessage: (String) -> Unit = {},
) {
    var cities by remember { mutableStateOf(cityPort.cities()) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf<WeatherView?>(null) }
    var search by remember { mutableStateOf<CitySearchView?>(null) }
    var query by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }
    var deleted by remember { mutableStateOf<WeatherCity?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    val main = remember { Handler(Looper.getMainLooper()) }
    val nav = LocalShellNav.current

    fun applyCityResult(result: CityWriteResult) {
        cities = result.cities
        noticeOk = result.ok
        notice = if (result.ok) {
            "城市列表已更新"
        } else {
            buildString {
                append(result.errorCode ?: "WRITE_FAILED")
                result.message?.let { append("：$it") }
                result.suggestion?.let { append("（$it）") }
            }
        }
        if (!result.ok) onMessage("城市写入失败：${result.errorCode ?: "WRITE_FAILED"}")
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

    fun runSearch(text: String) {
        Thread {
            val result = try {
                port.searchCity(text)
            } catch (e: Exception) {
                Log.w(TAG, "城市搜索异常: ${e.message}")
                CitySearchView(ok = false, errorCode = "CITY_SEARCH_EXCEPTION", message = e.message)
            }
            main.post { search = result }
        }.start()
    }

    fun deleteCity(city: WeatherCity) {
        deleted = city
        if (expandedId == city.id) expandedId = null
        writeCity { cityPort.delete(city.id) }
    }

    val currentNotice = notice
    val currentView = view
    val missingConfig = currentView?.errorCode?.let {
        it.contains("KEY_MISSING") || it.contains("HOST")
    } == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space12),
    ) {
        PageHeader(
            title = "天气",
            subtitle = "与 MCP 工具面共用同一 Provider（缓存与频控同源）",
            showBack = showBack,
            actions = {
                IconButton(onClick = { showAdd = !showAdd }) {
                    Icon(Icons.Filled.Add, contentDescription = "按坐标添加城市", tint = AppPalette.onSurfaceVariant)
                }
            },
        )
        if (currentNotice != null) {
            FeedbackBanner(currentNotice, noticeOk)
            val removed = deleted
            if (removed != null) {
                TextButton(onClick = {
                    writeCity {
                        cityPort.add(removed.name, removed.lat, removed.lng, removed.locationId)
                    }
                    deleted = null
                }) { Text("撤销删除「${removed.name}」") }
            }
        }
        if (cities.isEmpty()) {
            EmptyState("还没有城市，从下方搜索添加", "支持行政区，如「朝阳区」")
        }
        for (city in cities) {
            WeatherCityCard(
                city = city,
                expanded = expandedId == city.id,
                view = if (expandedId == city.id) currentView else null,
                loading = loading && expandedId == city.id,
                onToggle = {
                    if (expandedId == city.id) {
                        expandedId = null
                    } else {
                        expandedId = city.id
                        view = null
                        loadWeather(city)
                    }
                },
                onDelete = { deleteCity(city) },
            )
        }
        if (missingConfig) {
            GuidanceCard(
                message = "和风天气未正确配置",
                detail = currentView.message ?: "请检查 API Key 与账号专属 Host",
                actionLabel = "去设置",
                onAction = nav.openSettings,
            )
        }
        Text(
            "左滑删除 · 点卡片展开/收起详情",
            style = AppType.micro,
            color = AppPalette.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        WeatherSearchBar(
            query = query,
            onQueryChange = { query = it },
            onSearch = { if (query.isNotBlank()) runSearch(query.trim()) },
            search = search,
            onAddOption = { option ->
                writeCity {
                    cityPort.add(option.name, option.lat, option.lng, option.locationId)
                }
            },
        )
        if (showAdd) {
            CityAddCard { name, lat, lng, locationId ->
                writeCity { cityPort.add(name, lat, lng, locationId) }
            }
        }
    }
}

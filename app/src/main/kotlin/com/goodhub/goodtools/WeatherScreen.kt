// 天气子页：手风琴城市卡 + 底部胶囊搜索条，对齐 lib/ui/weather_page.dart。
// 与 MCP 工具面共用同一 WeatherProvider（缓存与频控同源）；城市增删经 dispatchUser。
// 出网取数与城市写都放后台线程，结果切主线程再动 Compose 状态。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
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
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }
    var deleted by remember { mutableStateOf<WeatherCity?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    // 预报天数（weather.md 口径 1~7 天；UI 提供常用 1/3/7 三档）。
    var days by remember { mutableIntStateOf(3) }
    val main = remember { Handler(Looper.getMainLooper()) }
    val nav = LocalShellNav.current

    fun applyCityResult(result: CityWriteResult, successText: String? = null) {
        cities = result.cities
        noticeOk = result.ok
        notice = if (result.ok) {
            successText ?: "城市列表已更新"
        } else {
            buildString {
                append(result.errorCode ?: "WRITE_FAILED")
                result.message?.let { append("：$it") }
                result.suggestion?.let { append("（$it）") }
            }
        }
        if (!result.ok) onMessage("城市写入失败：${result.errorCode ?: "WRITE_FAILED"}")
    }

    fun writeCity(successText: String? = null, block: () -> CityWriteResult) {
        Thread {
            // 异常转类型化失败结果并留日志，fail-visible 非静默降级。
            val result = try {
                block()
            } catch (e: Exception) {
                Log.w(TAG, "城市写异常: ${e.message}")
                CityWriteResult(false, cityPort.cities(), "WRITE_EXCEPTION", e.message)
            }
            main.post { applyCityResult(result, successText) }
        }.start()
    }

    fun loadWeather(city: WeatherCity, daysValue: Int) {
        loading = true
        Thread {
            val result = try {
                port.forecast(lat = city.lat, lng = city.lng, days = daysValue)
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
        searching = true
        Thread {
            val result = try {
                port.searchCity(text)
            } catch (e: Exception) {
                Log.w(TAG, "城市搜索异常: ${e.message}")
                CitySearchView(ok = false, errorCode = "CITY_SEARCH_EXCEPTION", message = e.message)
            }
            main.post {
                search = result
                searching = false
            }
        }.start()
    }

    // 删除离场动画态：被删城市先留在列表播放 shrink+fade，再真正移除。
    val removing = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()

    // 逐城摘要预热（对齐旧版 _aggregateSummaries）：列表加载后串行取 1 天摘要
    // （300ms 步进防频控，与 Provider TTL 缓存同源），未展开卡摘要行直接消费。
    // 失败城市单列集合：摘要行显示「获取失败」而非无解的「—℃」（避免误读为无数据）。
    val summaries = remember { mutableStateMapOf<String, WeatherView>() }
    val summaryFailed = remember { mutableStateListOf<String>() }
    LaunchedEffect(cities) {
        for (city in cities) {
            if (summaries.containsKey(city.id)) continue
            val result = withContext(Dispatchers.IO) {
                runCatching { port.forecast(lat = city.lat, lng = city.lng, days = 1) }.getOrNull()
            }
            if (result != null && result.ok) {
                summaries[city.id] = result
                summaryFailed.remove(city.id)
            } else if (!summaryFailed.contains(city.id)) {
                summaryFailed.add(city.id)
            }
            delay(300)
        }
    }

    fun deleteCity(city: WeatherCity) {
        deleted = city
        if (expandedId == city.id) expandedId = null
        removing.add(city.id)
        // 乐观移除（对齐旧版 Dismissible）：滑过阈值立即删，失败经写结果回滚列表；
        // 撤销 = 重加城市（「撤销删除」按钮保留）。
        scope.launch {
            delay(180)
            removing.remove(city.id)
            if (deleted == null) return@launch
            writeCity(successText = "已删除 ${city.name}") { cityPort.delete(city.id) }
        }
    }

    val currentNotice = notice
    // 撤销删除倒计时：入口独立于 notice 展示（写操作提示会覆盖撤销入口），
    // 5 秒未撤销即放弃，倒计时归零自动收口。
    var undoSeconds by remember { mutableStateOf(0) }
    LaunchedEffect(deleted) {
        if (deleted != null) {
            undoSeconds = 5
            while (undoSeconds > 0 && deleted != null) {
                delay(1000)
                undoSeconds--
            }
            if (undoSeconds <= 0) deleted = null
        }
    }
    val currentView = view
    val missingConfig = currentView?.errorCode?.let {
        it.contains("KEY_MISSING") || it.contains("HOST")
    } == true
    // 依赖门两处出引导卡：取数与搜索任一缺 Key/Host 都给「去设置」（对齐 weather.md UI 范式）。
    val searchMissingConfig = search?.errorCode?.let {
        it.contains("KEY_MISSING") || it.contains("HOST")
    } == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space12),
    ) {
        PageHeader(
            showMenu = !showBack,
            title = "天气",
            subtitle = "添加城市，查看实时与逐日预报",
            showBack = showBack,
            actions = {
                IconButton(onClick = { showAdd = !showAdd }) {
                    Icon(Icons.Filled.Add, contentDescription = "按坐标添加城市", tint = AppPalette.onSurfaceVariant)
                }
            },
        )
        // 搜索条固定页头下方：原在滚动列末尾，城市多时被推到列表底、添加城市要滚到底找入口。
        WeatherSearchBar(
            query = query,
            onQueryChange = { query = it },
            onSearch = { if (query.isNotBlank()) runSearch(query.trim()) },
            search = search,
            searching = searching,
            onAddOption = { option ->
                writeCity {
                    cityPort.add(option.name, option.lat, option.lng, option.locationId)
                }
            },
        )
        // 主内容区包进可拖拽抽屉（折叠/展开两档 snap，180ms easeOut 非 Spring；
        // 把手拖拽 / 点按切换，对齐 weather.md DraggableScrollableSheet 口径）。
        BottomSheetPanel(
            modifier = Modifier.fillMaxWidth(),
            collapsedHeight = 300.dp,
            expandedHeight = 560.dp,
        ) {
        if (currentNotice != null) {
            FeedbackBanner(currentNotice, noticeOk)
        }
        // 撤销删除横幅：独立于 notice，不随其他写操作提示消失。
        val removed = deleted
        if (removed != null) {
            FeedbackBanner(
                "已删除「${removed.name}」（${undoSeconds}s 内可撤销）",
                ok = true,
            )
            TextButton(onClick = {
                writeCity {
                    cityPort.add(removed.name, removed.lat, removed.lng, removed.locationId)
                }
                deleted = null
            }) { Text("撤销删除") }
        }
        // 预报天数选择：切换档位时已展开城市立即按新天数重取。
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (option in listOf(1, 3, 7)) {
                FilterChip(
                    selected = days == option,
                    onClick = {
                        days = option
                        val expandedCity = expandedId?.let { id -> cities.find { it.id == id } }
                        if (expandedCity != null) {
                            view = null
                            loadWeather(expandedCity, option)
                        }
                    },
                    label = { Text("预报 $option 天", style = AppType.compact) },
                )
            }
        }
        if (cities.isEmpty()) {
            EmptyState("还没有城市，用上方搜索条添加", "支持行政区，如「朝阳区」")
        }
        for (city in cities) {
            AnimatedVisibility(
                visible = !removing.contains(city.id),
                exit = shrinkVertically(animationSpec = tween(180)) + fadeOut(tween(180)),
            ) {
                WeatherCityCard(
                    city = city,
                    expanded = expandedId == city.id,
                    view = if (expandedId == city.id) currentView else null,
                    loading = loading && expandedId == city.id,
                    summary = summaries[city.id],
                    summaryFailed = summaryFailed.contains(city.id),
                    onToggle = {
                        if (expandedId == city.id) {
                            expandedId = null
                        } else {
                            expandedId = city.id
                            view = null
                            loadWeather(city, days)
                        }
                    },
                    onDelete = { deleteCity(city) },
                )
            }
        }
        if (missingConfig) {
            GuidanceCard(
                message = "和风天气未正确配置",
                detail = currentView.message ?: "请检查 API Key 与账号专属 Host",
                actionLabel = "去设置",
                onAction = nav.openSettings,
            )
        }
        if (searchMissingConfig) {
            GuidanceCard(
                message = "和风天气未正确配置",
                detail = search?.message ?: "请检查 API Key 与账号专属 Host",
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
        if (showAdd) {
            CityAddCard { name, lat, lng, locationId ->
                writeCity { cityPort.add(name, lat, lng, locationId) }
            }
        }
        }
    }
}

// 天气子页：手风琴城市卡 + 底部胶囊搜索条，对齐 lib/ui/weather_page.dart。
// 与 MCP 工具面共用同一 WeatherProvider（缓存与频控同源）；城市增删经 dispatchUser。
// 出网取数与城市写都放后台线程，结果切主线程再动 Compose 状态。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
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
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    // 抽屉受控升档状态提前声明：runSearch 完成回调需要引用（结果/引导渲染在
    // 抽屉内容里，折叠态下完全不可见——表现为「点了搜索没反应」）。
    var sheetExpanded by remember { mutableStateOf(false) }
    // 返回键收起搜索面板（无把手模式下唯一的收起通道；键盘打开时首次返回先收键盘）。
    BackHandler(enabled = sheetExpanded) { sheetExpanded = false }
    // 展开态置顶搜索框的焦点控制器：切到展开态时编程重聚焦，键盘不闪断。
    val topSearchFocus = remember { FocusRequester() }
    LaunchedEffect(sheetExpanded) { if (sheetExpanded) topSearchFocus.requestFocus() }
    // 预报天数（weather.md 口径 1~7 天；UI 提供常用 1/3/7 三档）。
    var days by remember { mutableIntStateOf(3) }
    val scope = rememberCoroutineScope()
    val nav = LocalShellNav.current

    fun applyCityResult(result: CityWriteResult, successText: String? = null, announce: Boolean = true) {
        cities = result.cities
        noticeOk = result.ok
        // announce=false：删除走专用撤销横幅，再发一条「已删除」notice 即双横幅重复。
        if (announce) notice = if (result.ok) {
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

    fun writeCity(
        successText: String? = null,
        announce: Boolean = true,
        onSuccess: (() -> Unit)? = null,
        block: () -> CityWriteResult,
    ) {
        Thread {
            // 异常转类型化失败结果并留日志，fail-visible 非静默降级。
            val result = try {
                block()
            } catch (e: Exception) {
                Log.w(TAG, "城市写异常: ${e.message}")
                CityWriteResult(false, cityPort.cities(), "WRITE_EXCEPTION", e.message)
            }
            scope.launch {
                applyCityResult(result, successText, announce)
                if (result.ok) onSuccess?.invoke()
            }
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
            scope.launch {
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
            scope.launch {
                search = result
                searching = false
                // 搜索完成即升档：结果 / 查无此城 / 未配置引导都在抽屉内容里，
                // 不升档则全部渲染在折叠线以下（用户视角 = 点了没反应）。
                sheetExpanded = true
                // 互斥：搜索切到搜索模式，收起坐标表单（两条添加途径不同屏堆叠）。
                showAdd = false
            }
        }.start()
    }

    // 删除离场动画态：被删城市先留在列表播放 shrink+fade，再真正移除。
    val removing = remember { mutableStateListOf<String>() }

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
            // announce=false：删除反馈由撤销横幅承担，避免双横幅重复。
            writeCity(announce = false) { cityPort.delete(city.id) }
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

    // 根布局 imePadding：键盘弹出时内容避让——本机 e2e 下 adjustResize 不缩窗（纯遮盖），
    // 裸搜索框停在屏幕底会被输入法整个盖住；manifest adjustResize 负责禁用系统
    // adjustPan 平移，两者组合（缺一：只有 pan 顶状态栏，只有 imePadding 沉键盘下）。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space12),
    ) {
        PageHeader(
            showMenu = !showBack,
            title = "天气",
            subtitle = "添加城市，查看实时与逐日预报",
            showBack = showBack,
            actions = {
                // 坐标添加独立入口：功能分离口径——搜索抽屉只承载搜索，
                // 坐标添加是独立页面（全屏 Dialog），不经搜索抽屉。
                TextButton(onClick = { showAdd = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = AppPalette.onSurfaceVariant)
                    Text("坐标添加", style = AppType.compact, color = AppPalette.onSurfaceVariant)
                }
            },
        )
        // 搜索条固定页头下方：原在滚动列末尾，城市多时被推到列表底、添加城市要滚到底找入口。
        // 写操作反馈横幅（页面层）：常显，不随抽屉升降被裁。
        if (currentNotice != null) {
            FeedbackBanner(currentNotice, noticeOk)
        }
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
        if (!sheetExpanded) {
        // 常态内容区：城市列表（可滚动）——底部搜索框仅折叠态显示。
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppDimens.space12),
        ) {
            // 预报天数选择：切换档位时已展开城市立即按新天数重取；无城市时无意义，随空态收敛隐藏。
            if (cities.isNotEmpty()) Row(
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
                // 空态收敛：居中图标 + 主文案块（原两团文字在 60% 空白里漂浮）。
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space48),
                ) {
                    Icon(
                        Icons.Filled.Place,
                        contentDescription = null,
                        tint = AppPalette.textMuted,
                        modifier = Modifier.size(AppDimens.space48),
                    )
                    Text(
                        "还没有城市，点底部搜索条添加",
                        style = AppType.compact,
                        color = AppPalette.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = AppDimens.space12),
                    )
                    Text(
                        "支持行政区，如「朝阳区」",
                        style = AppType.micro,
                        color = AppPalette.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = AppDimens.space4),
                    )
                }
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
            // 有城市才提示手势（空态下无卡片可滑，提示无操作对象）。
            if (cities.isNotEmpty()) {
                Text(
                    "左滑删除 · 点卡片展开/收起详情",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        }
        if (sheetExpanded) {
            // 展开态：搜索框置顶（页头正下方、键盘上方），结果列表在下滚动
            //（clipToBounds 防止行内容画出区域叠压搜索框——实证 34_six 第 6 行叠压）。
            Column(modifier = Modifier.padding(horizontal = AppDimens.space16)) {
                WeatherSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = { if (query.isNotBlank()) runSearch(query.trim()) },
                    search = search,
                    searching = searching,
                    focusRequester = topSearchFocus,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .clipToBounds()
                    .padding(horizontal = AppDimens.space16),
                verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
            ) {
                if (searchMissingConfig) {
                    GuidanceCard(
                        message = "和风天气未正确配置",
                        detail = search?.message ?: "请检查 API Key 与账号专属 Host",
                        actionLabel = "去设置",
                        onAction = nav.openSettings,
                    )
                }
                WeatherSearchResults(
                    search = search,
                    searching = searching,
                    onAddOption = { option ->
                        // 添加成功即清搜索结果与关键词：残留可被重复点击重复添加。
                        writeCity(successText = "已添加「${option.name}」", onSuccess = {
                            search = null
                            query = ""
                        }) {
                            cityPort.add(option.name, option.lat, option.lng, option.locationId)
                        }
                    },
                )
            }
        } else {
            // 折叠态：底部裸搜索框（无面板壳）；聚焦即切换到展开态。
            Column(modifier = Modifier.padding(horizontal = AppDimens.space16)) {
                WeatherSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = { if (query.isNotBlank()) runSearch(query.trim()) },
                    search = search,
                    searching = searching,
                    onFieldFocused = { sheetExpanded = true },
                )
            }
        }
    }

    // 坐标添加独立页面（功能分离口径）：全屏 Dialog，与搜索抽屉互不嵌套。
    // 提交成功即关闭并回页面层横幅反馈。
    if (showAdd) {
        Dialog(
            onDismissRequest = { showAdd = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = AppPalette.surface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(AppDimens.space16),
                    verticalArrangement = Arrangement.spacedBy(AppDimens.space12),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showAdd = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = AppPalette.onSurface)
                        }
                        Text("按坐标添加", style = AppType.titleMedium, color = AppPalette.onSurface)
                    }
                    CityAddCard { name, lat, lng, locationId ->
                        writeCity(
                            successText = "已添加「$name」",
                            onSuccess = { showAdd = false },
                        ) {
                            cityPort.add(name, lat, lng, locationId)
                        }
                    }
                }
            }
        }
    }
}

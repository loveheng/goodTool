// 应用外壳：抽屉三 Tab（首页 / 能力 / 设置）+ 首页钉选域 + 域子页 + MCP 服务隐藏页。
// 对齐 lib/ui/home_shell.dart：无底部 NavigationBar（避免吞掉日历纵向手势），
// 抽屉入口为左缘手势与页头 ☰ 双通道；ShellNav 经 CompositionLocal 下发。
package com.goodhub.goodtools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private const val DEFAULT_PINNED_DOMAIN = "calendar"

@Composable
fun AppShell(runtime: GoodToolsRuntime) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var servicePage by rememberSaveable { mutableStateOf(false) }
    var pinned by rememberSaveable {
        mutableStateOf(runtime.settingsPort.snapshot().homePinnedDomain ?: DEFAULT_PINNED_DOMAIN)
    }

    val onMessage: (String) -> Unit = { message ->
        scope.launch { snackbar.showSnackbar(message) }
    }

    fun closeDrawer() {
        scope.launch { drawerState.close() }
    }

    /** 当前路由上报：推导逻辑收敛在 DebugNavBus.deriveRoute（单一事实源，门禁单测同源断言）；
     *  变化才递增 revision，同值幂等。在导航状态变更点显式调用，不依赖重组时机。 */
    fun syncRoute() {
        DebugNavBus.reportRoute(DebugNavBus.deriveRoute(tab, detail, servicePage))
    }

    fun selectTab(index: Int) {
        tab = index
        detail = null
        servicePage = false
        syncRoute()
        closeDrawer()
    }

    BackHandler(enabled = detail != null || servicePage || drawerState.isOpen) {
        when {
            drawerState.isOpen -> closeDrawer()
            servicePage -> { servicePage = false; syncRoute() }
            detail != null -> { detail = null; syncRoute() }
        }
    }

    val nav = ShellNavActions(
        openDrawer = { scope.launch { drawerState.open() } },
        openSettings = { selectTab(2) },
        openDomain = { domain -> detail = domain; syncRoute() },
        back = { detail = null; syncRoute() },
    )

    CompositionLocalProvider(LocalShellNav provides nav) {
        // 调试桥导航总线挂载：页面 → 壳效果的映射收敛在 DebugNavBus.shellRouteEffect
        // （单一事实源，门禁断言全页面有定义；杜绝 when 分支漏写致导航静默无效）。
        DisposableEffect(Unit) {
            DebugNavBus.handler = { page ->
                when (val effect = DebugNavBus.shellRouteEffect(page)) {
                    is ShellRouteEffect.Tab -> selectTab(effect.index)
                    is ShellRouteEffect.Detail -> {
                        servicePage = false
                        detail = effect.domain
                    }
                    is ShellRouteEffect.Service -> {
                        detail = null
                        servicePage = true
                    }
                    null -> Unit // 未登记页面：与白名单硬边界一致，静默忽略
                }
                syncRoute()
            }
            onDispose { DebugNavBus.handler = null }
        }
        // 调试桥当前路由上报：推导逻辑收敛在 DebugNavBus.deriveRoute（单一事实源，门禁单测同源断言）。
        // snapshotFlow 观察 tab/detail/servicePage 变化并上报，不依赖重组时机；变化才递增 revision，同值幂等。
        LaunchedEffect(Unit) {
            snapshotFlow { DebugNavBus.deriveRoute(tab, detail, servicePage) }
                .collect { DebugNavBus.reportRoute(it) }
        }
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(drawerContainerColor = AppPalette.surfaceRaised) {
                    Column(
                        modifier = Modifier.padding(horizontal = AppDimens.space16, vertical = AppDimens.space16),
                        verticalArrangement = Arrangement.spacedBy(AppDimens.space4),
                    ) {
                        Text("工具", style = AppType.titleMedium, color = AppPalette.onSurface)
                        // 原副标「无头内核 · 人机同源」为架构内部口径，对使用者无意义，删。
                        // testTag：调试桥 AI 自动化测试锚点（stableId 优先消费），随语义树自动透出
                        NavigationDrawerItem(
                            label = { Text("首页", style = AppType.listItem) },
                            selected = tab == 0 && detail == null && !servicePage,
                            onClick = { selectTab(0) },
                            icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .testTag("tab_home"),
                        )
                        NavigationDrawerItem(
                            label = { Text("能力", style = AppType.listItem) },
                            selected = tab == 1 && detail == null && !servicePage,
                            onClick = { selectTab(1) },
                            icon = { Icon(Icons.Filled.Build, contentDescription = null) },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .testTag("tab_capabilities"),
                        )
                        NavigationDrawerItem(
                            label = { Text("设置", style = AppType.listItem) },
                            selected = tab == 2 && detail == null && !servicePage,
                            onClick = { selectTab(2) },
                            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .testTag("tab_settings"),
                        )
                    }
                }
            },
        ) {
            Scaffold(
                containerColor = AppPalette.surface,
                snackbarHost = { SnackbarHost(snackbar) },
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AppPalette.surface)
                        .padding(padding),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = AppDimens.contentMaxWidth)
                            .fillMaxHeight()
                            .padding(horizontal = AppDimens.space16, vertical = AppDimens.space8),
                    ) {
                        when {
                            servicePage -> McpServiceScreen(
                                controller = runtime.controller,
                                onBack = { servicePage = false },
                                showBack = true,
                            )
                            detail != null -> DomainContent(
                                domain = detail ?: DEFAULT_PINNED_DOMAIN,
                                runtime = runtime,
                                onBack = { detail = null },
                                showBack = true,
                                onMessage = onMessage,
                                onOpenCapabilities = { selectTab(1) },
                            )
                            tab == 0 -> Column {
                                // 首页本体 = 钉住域二级页直接内嵌（旧版决策：不叠任何外层 UI）。
                                // 臃肿标注行已删（用户口径）；换钉入口在能力页图钉。
                                DomainContent(
                                    domain = pinned,
                                    runtime = runtime,
                                    onBack = {},
                                    showBack = false,
                                    onMessage = onMessage,
                                    onOpenCapabilities = { selectTab(1) },
                                )
                            }
                            tab == 1 -> CapabilitiesScreen(
                                settingsPort = runtime.settingsPort,
                                pinned = pinned,
                                // 钉选持久写：原只改内存单值，退出 app 即丢（走查实证钉选取消失效）；
                                // 经 SettingsPort → CommandGateway.dispatchUser（R1 唯一写入口），
                                // 状态以写后快照为准。
                                onPinned = { domain ->
                                    val result = runtime.settingsPort.setHomePinnedDomain(domain)
                                    if (result.ok) pinned = result.snapshot.homePinnedDomain ?: domain
                                    else scope.launch { snackbar.showSnackbar(result.message ?: "钉选失败") }
                                },
                                onOpenDomain = { domain -> detail = domain },
                                onMessage = onMessage,
                            )
                            else -> SettingsScreen(
                                port = runtime.settingsPort,
                                onOpenService = { servicePage = true },
                                onMessage = onMessage,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 域页面单点渲染：首页钉选与能力 hub 共用同一份 composable 合约。 */
@Composable
private fun DomainContent(
    domain: String,
    runtime: GoodToolsRuntime,
    onBack: () -> Unit,
    showBack: Boolean,
    onMessage: (String) -> Unit,
    onOpenCapabilities: () -> Unit = {},
) {
    when (domain) {
        "calculator" -> CalculatorScreen(runtime.calculatorPort, onBack, showBack, onMessage, runtime.draftPort)
        "calendar" -> CalendarScreen(
            runtime.calendarPort,
            runtime.calendarSnapshotPort,
            onBack,
            showBack,
            onMessage,
        )
        "geo" -> GeoScreen(
            runtime.geoMapPort,
            runtime.geoLbsPort,
            runtime.geoPort,
            runtime.locationSensor,
            runtime.geoFavoritePort,
            runtime.weatherPort,
            runtime.weatherCityPort,
            onBack,
            showBack,
            onMessage,
        )
        "weather" -> WeatherScreen(
            runtime.weatherPort,
            runtime.weatherCityPort,
            onBack,
            showBack,
            onMessage,
        )
        else -> EmptyState(
            "未知域：$domain",
            "请到能力页重新选择",
            actionLabel = "去能力页",
            onAction = onOpenCapabilities,
        )
    }
}

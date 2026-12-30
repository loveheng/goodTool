// 应用外壳：底 Tab 三栏（首页 / 能力 / 设置）+ 首页钉选域 + 域子页 push + MCP 服务隐藏页。
// 2026-11-14 经典化裁决：抽屉导航（开抽屉→选 Tab 两跳）退役，改底部 NavigationBar——
// 单手可达 + 域子页全屏 push（底栏隐藏，返回返回列表），对齐主流 app 导航范式。
// testTag tab_home / tab_capabilities / tab_settings 保留（调试桥 AI 自动化锚点，与旧版同值）。
package com.goodhub.goodtools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.ScaffoldDefaults
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private const val DEFAULT_PINNED_DOMAIN = "calendar"

@Composable
fun AppShell(runtime: GoodToolsRuntime) {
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
    }

    BackHandler(enabled = detail != null || servicePage) {
        when {
            servicePage -> { servicePage = false; syncRoute() }
            detail != null -> { detail = null; syncRoute() }
        }
    }

    val nav = ShellNavActions(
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
        Scaffold(
            containerColor = AppPalette.surface,
            snackbarHost = { SnackbarHost(snackbar) },
            // 域子页 / 服务页全屏 push：底栏隐藏（push 层不存在 Tab 语义），返回即回列表。
            // 地图页 edge-to-edge（2026-11-14）：零内容 inset——地图画到物理屏边（状态栏/
            // 导航栏之下），悬浮层 inset 自理；其他页保持 Scaffold 默认安全区（零回归）。
            contentWindowInsets = if (detail == "geo") WindowInsets(0, 0, 0, 0)
            else ScaffoldDefaults.contentWindowInsets,
            bottomBar = {
                if (detail == null && !servicePage) {
                    NavigationBar(containerColor = AppPalette.surfaceRaised) {
                        NavigationBarItem(
                            selected = tab == 0,
                            onClick = { selectTab(0) },
                            icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                            label = { Text("首页") },
                            modifier = Modifier.testTag("tab_home"),
                        )
                        NavigationBarItem(
                            selected = tab == 1,
                            onClick = { selectTab(1) },
                            icon = { Icon(Icons.Filled.Build, contentDescription = null) },
                            label = { Text("能力") },
                            modifier = Modifier.testTag("tab_capabilities"),
                        )
                        NavigationBarItem(
                            selected = tab == 2,
                            onClick = { selectTab(2) },
                            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                            label = { Text("设置") },
                            modifier = Modifier.testTag("tab_settings"),
                        )
                    }
                }
            },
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
                        // 地图页全屏（2026-11-15 审查裁决）：绕开 720dp 宽闸与横向边距——
                        // 画布在任何屏宽（宽屏/分屏/平板）都贴边全幅；其他页保持安全宽。
                        .widthIn(max = if (detail == "geo") Dp.Infinity else AppDimens.contentMaxWidth)
                        .fillMaxHeight()
                        .then(
                            if (detail == "geo") Modifier
                            else Modifier.padding(horizontal = AppDimens.space16, vertical = AppDimens.space8),
                        ),
                ) {
                    when {
                        servicePage -> McpServiceScreen(
                            controller = runtime.controller,
                            binderStatus = runtime.binderStatus,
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
                            onOpenSettings = { selectTab(2) },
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
                                onOpenSettings = { selectTab(2) },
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

/** 域页面单点渲染：首页钉选与能力 hub 共用同一份 composable 合约。 */
@Composable
private fun DomainContent(
    domain: String,
    runtime: GoodToolsRuntime,
    onBack: () -> Unit,
    showBack: Boolean,
    onMessage: (String) -> Unit,
    onOpenCapabilities: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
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
            runtime.geoMarkerPort,
            runtime.geoMeasurePort,
            runtime.geoSketchPort,
            runtime.offlineMapPort,
            runtime.geoTrackPort,
            runtime.weatherPort,
            runtime.weatherCityPort,
            onBack,
            showBack,
            onMessage,
            onOpenSettings = onOpenSettings,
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

// 阶段 2 控制台壳：三 Tab（仪表盘 / 能力 / 设置）+ 能力域子页的轻量导航。
// 不引入 navigation-compose：域子页用单个 detail 状态切换，零新依赖。
package com.goodhub.goodtools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = GoodToolsApp.runtime(this)
        // 前台 Activity 才恢复 HTTP 调试服务开关；Binder 通道不依赖本控。
        runtime.restoreIfNeeded()
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    var tab by remember { mutableStateOf(0) }
                    var detail by remember { mutableStateOf<String?>(null) }
                    Scaffold(
                        topBar = {
                            if (detail == null) {
                                TabRow(selectedTabIndex = tab) {
                                    Tab(
                                        selected = tab == 0,
                                        onClick = { tab = 0 },
                                        text = { Text("仪表盘") },
                                    )
                                    Tab(
                                        selected = tab == 1,
                                        onClick = { tab = 1 },
                                        text = { Text("能力") },
                                    )
                                    Tab(
                                        selected = tab == 2,
                                        onClick = { tab = 2 },
                                        text = { Text("设置") },
                                    )
                                }
                            }
                        },
                    ) { padding ->
                        Column(Modifier.padding(padding)) {
                            when {
                                detail == "calculator" -> CalculatorScreen(runtime.calculatorPort) {
                                    detail = null
                                }
                                detail == "calendar" -> CalendarScreen(
                                    runtime.calendarPort,
                                    runtime.calendarSnapshotPort,
                                ) { detail = null }
                                detail == "geo" -> GeoScreen(
                                    runtime.geoMapPort,
                                    runtime.geoLbsPort,
                                    runtime.geoPort,
                                ) { detail = null }
                                detail == "weather" -> WeatherScreen(
                                    runtime.weatherPort,
                                    runtime.weatherCityPort,
                                ) { detail = null }
                                tab == 0 -> StatusScreen(runtime.controller)
                                tab == 1 -> CapabilitiesScreen(
                                    onOpenCalculator = { detail = "calculator" },
                                    onOpenCalendar = { detail = "calendar" },
                                    onOpenWeather = { detail = "weather" },
                                    onOpenGeo = { detail = "geo" },
                                )
                                else -> SettingsScreen(runtime.settingsPort)
                            }
                        }
                    }
                }
            }
        }
    }
}

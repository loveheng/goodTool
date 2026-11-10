// 日历子页：42 格月网格 + 当日离线信息层 + 当日事件/标记只读快照。
// 数据全部来自 :core 类型化端口（CalendarPort / CalendarSnapshotPort），零平台源直连。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import com.goodhub.goodtools.core.ports.DayFacts
import java.time.LocalDate

private const val TAG = "CalendarScreen"

@Composable
fun CalendarScreen(
    port: CalendarPort,
    snapshotPort: CalendarSnapshotPort,
    onBack: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    val main = remember { Handler(Looper.getMainLooper()) }
    var year by remember { mutableStateOf(today.year) }
    var month by remember { mutableStateOf(today.monthValue) }
    var selectedDate by remember { mutableStateOf<String?>(null) }
    var snapshot by remember { mutableStateOf<CalendarSnapshotView?>(null) }
    var snapshotLoading by remember { mutableStateOf(false) }

    val cells = remember(year, month) { port.monthGrid(year, month) }
    val facts: DayFacts? = selectedDate?.let { port.dayFacts(it) }

    fun resetSelection() {
        selectedDate = null
        snapshot = null
        snapshotLoading = false
    }

    fun loadSnapshot(date: String) {
        snapshotLoading = true
        Thread {
            // 异常转类型化失败快照并留日志，fail-visible 非静默降级。
            val result = try {
                snapshotPort.snapshot(date)
            } catch (e: Exception) {
                Log.w(TAG, "当日快照读取异常: ${e.message}")
                CalendarSnapshotView(
                    date = date,
                    errorCode = "ERR_CALENDAR_SNAPSHOT_FAILED",
                    message = e.message,
                )
            }
            main.post {
                snapshot = result
                snapshotLoading = false
            }
        }.start()
    }

    fun shiftMonth(delta: Int) {
        val d = LocalDate.of(year, month, 1).plusMonths(delta.toLong())
        year = d.year
        month = d.monthValue
        resetSelection()
    }

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("日历", style = MaterialTheme.typography.headlineSmall)
        }
        Text("离线信息层 + 当日只读快照（事件 / 标记 / 子源告警）；未授权时离线农历与节假日仍可见。")

        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { shiftMonth(-1) }) { Text("上月") }
            Text("$year 年 $month 月", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { shiftMonth(1) }) { Text("下月") }
            TextButton(onClick = {
                year = today.year
                month = today.monthValue
                resetSelection()
            }) { Text("今天") }
        }

        Row(Modifier.fillMaxWidth()) {
            for (label in listOf("一", "二", "三", "四", "五", "六", "日")) {
                Text(
                    label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        for (row in 0 until 6) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val cell = cells.getOrNull(row * 7 + col)
                    if (cell != null) {
                        DayCellView(
                            cell = cell,
                            selected = selectedDate == cell.date,
                            isToday = cell.date == today.toString(),
                            onClick = {
                                selectedDate = cell.date
                                loadSnapshot(cell.date)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        val date = selectedDate
        val currentFacts = facts
        if (date != null && currentFacts != null) {
            DayFactsCard(date, currentFacts)
        }
        CalendarSnapshotCard(snapshot, snapshotLoading)
    }
}

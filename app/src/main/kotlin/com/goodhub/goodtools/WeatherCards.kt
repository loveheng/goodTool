// 天气子页组件：手风琴城市卡（左滑删除 + 展开详情）、胶囊搜索条、按坐标添加。
// 对齐 lib/ui/weather_page.dart 的摘要行 / 逐日 / 预警 / 引导卡口径。
package com.goodhub.goodtools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.CitySearchView
import com.goodhub.goodtools.core.ports.WeatherCityOptionView
import com.goodhub.goodtools.core.ports.WeatherView
import com.goodhub.goodtools.core.service.WeatherCity
import kotlin.math.roundToInt

@Composable
fun WeatherCityCard(
    city: WeatherCity,
    expanded: Boolean,
    view: WeatherView?,
    loading: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    summary: WeatherView? = null,
    summaryFailed: Boolean = false,
) {
    // 手势为主、点按兜底（§4.8）：快甩（连续左拖）过阈值直接删除=手势主通道；
    // 慢拖停驻露出态点删除键=兜底；误滑点卡片即弹回。手势不因兜底按钮而降级。
    var offsetX by remember { mutableStateOf(0f) }
    val revealX = -160f
    Box(Modifier.fillMaxWidth()) {
        if (offsetX < -8f) {
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppDimens.space72)
                    .background(AppPalette.danger, RoundedCornerShape(AppDimens.radiusMd))
                    .padding(horizontal = AppDimens.space16)
                    .clickable(onClick = onDelete),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "删除", tint = AppPalette.onStatus)
            }
        }
        SectionCard(
            title = city.name,
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .pointerInput(Unit) {
                    var lastDelta = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { lastDelta = 0f },
                        onDragEnd = {
                            val flung = lastDelta < -10f && offsetX < -40f
                            if (flung || offsetX <= -200f) {
                                onDelete()
                                offsetX = 0f
                            } else {
                                offsetX = if (offsetX <= -120f) revealX else 0f
                            }
                            lastDelta = 0f
                        },
                        onDragCancel = { offsetX = 0f },
                        onHorizontalDrag = { _, delta ->
                            lastDelta = delta
                            offsetX = (offsetX + delta).coerceIn(-200f, 0f)
                        },
                    )
                }
                .clickable {
                    if (offsetX <= revealX / 2) offsetX = 0f else onToggle()
                },
            trailing = {
                Text(
                    if (expanded) "▲ 收起" else "▼ 展开",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                )
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = AppPalette.l1Info, modifier = Modifier.size(AppDimens.space16))
                Spacer(Modifier.width(AppDimens.space8))
                // 摘要来源：展开卡取 view，未展开卡取预热缓存（对齐旧版 _summaries）。
                val effective = view ?: summary
                val temp = effective?.now?.temp
                TelemetryText(
                    when {
                        temp != null -> "$temp℃"
                        summaryFailed -> "摘要获取失败 · 点卡查看"
                        else -> "—℃"
                    },
                )
                Spacer(Modifier.width(AppDimens.space8))
                Text(
                    when {
                        loading -> "读取中…"
                        view?.ok == false -> "取数失败 · 点击展开看原因"
                        effective?.now != null -> effective.now?.text ?: "暂无实时数据"
                        else -> "点击展开天气"
                    },
                    style = AppType.compact,
                    color = AppPalette.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (expanded) "点击收起" else "点击展开",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                )
            }
            if (expanded) {
                Spacer(Modifier.height(AppDimens.space4))
                when {
                    loading -> LoadingLine("读取中…")
                    view != null && !view.ok -> ErrorLine(
                        code = view.errorCode ?: "ERROR",
                        message = view.message,
                        suggestion = view.suggestion,
                    )
                    view != null -> WeatherDetailBody(view)
                }
            }
        }
    }
}

@Composable
private fun WeatherDetailBody(view: WeatherView) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space4)) {
        val now = view.now
        if (now != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(now.text, style = AppType.listItem, color = AppPalette.onSurface)
                Spacer(Modifier.width(AppDimens.space8))
                TelemetryText("${now.temp ?: "—"}℃", color = AppPalette.l1Ok)
                val feelsLike = now.feelsLike
                if (feelsLike != null) {
                    Spacer(Modifier.width(AppDimens.space8))
                    TelemetryText("体感 $feelsLike℃")
                }
            }
            Text(
                "湿度 ${now.humidity ?: "—"}% · 风 ${now.windDir ?: "—"} ${now.windScale ?: "—"} 级",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }
        Spacer(Modifier.height(AppDimens.space8))
        for (day in view.days) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TelemetryText(day.date, modifier = Modifier.width(AppDimens.space96))
                Spacer(Modifier.width(AppDimens.space8))
                Text(day.textDay, style = AppType.compact, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
                TelemetryText(day.tempRange)
            }
        }
        for (alert in view.alerts) {
            Text(
                "${alert.severity ?: ""}${alert.title}",
                style = AppType.compact,
                color = AppPalette.danger,
            )
            val description = alert.description
            if (description != null) {
                Text(description, style = AppType.micro, color = AppPalette.textMuted)
            }
        }
        // 更新时间行条件渲染（对齐旧版）：无更新时间且非缓存回放时不渲染该行。
        if (view.updateTime != null || view.isCached) {
            Text(
                if (view.updateTime != null) {
                    "更新时间 ${view.updateTime}${if (view.isCached) " · 缓存回放" else ""}"
                } else {
                    "缓存回放"
                },
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }
    }
}

/** 底部胶囊搜索条：提交只走键盘搜索键，无独立搜索按钮（对齐旧版手势优先口径）。 */
@Composable
fun WeatherSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    search: CitySearchView?,
    onAddOption: (WeatherCityOptionView) -> Unit,
    searching: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                AppPalette.surfaceRaised,
                RoundedCornerShape(topStart = AppDimens.radiusLg, topEnd = AppDimens.radiusLg),
            )
            .border(
                AppDimens.borderWidth,
                AppPalette.hairline,
                RoundedCornerShape(topStart = AppDimens.radiusLg, topEnd = AppDimens.radiusLg),
            )
            .padding(AppDimens.space16),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        Box(
            modifier = Modifier
                .width(AppDimens.space40)
                .height(AppDimens.space4)
                .background(AppPalette.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(AppDimens.space2))
                .align(Alignment.CenterHorizontally),
        )
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("搜索城市，添加到天气列表") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            // 显式搜索钮：提交只靠 IME 搜索键对部分输入法不可用（九键/滑行键盘无该键），
            // 双通道兜底（§4.8）。
            trailingIcon = {
                IconButton(onClick = onSearch) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "搜索")
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(AppDimens.radiusPill),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.fillMaxWidth(),
        )
        when {
            searching -> LoadingLine("搜索城市中…")
            search == null -> Text(
                "输入城市名搜索，点结果即添加（上限 10 个，键盘搜索键提交）",
                style = AppType.compact,
                color = AppPalette.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            !search.ok -> ErrorLine(
                code = search.errorCode ?: "ERROR",
                message = search.message,
                suggestion = search.suggestion,
            )
            search.options.isEmpty() -> Text(
                "查无此城，换个写法试试（支持行政区，如「朝阳区」）",
                style = AppType.compact,
                color = AppPalette.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            else -> for (option in search.options) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(option.name, style = AppType.compact, color = AppPalette.onSurface)
                        TelemetryText("${option.lat}, ${option.lng}", color = AppPalette.dataRef)
                    }
                    TextButton(onClick = { onAddOption(option) }) { Text("添加") }
                }
                AppDivider()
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

    SectionCard(title = "按坐标添加") {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("城市名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            OutlinedTextField(
                value = lat,
                onValueChange = { lat = it },
                label = { Text("纬度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = lng,
                onValueChange = { lng = it },
                label = { Text("经度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = locationId,
            onValueChange = { locationId = it },
            label = { Text("LocationId（可选）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val currentError = error
        if (currentError != null) Text(currentError, style = AppType.compact, color = AppPalette.danger)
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

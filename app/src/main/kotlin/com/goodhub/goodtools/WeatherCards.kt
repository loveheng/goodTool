// 天气子页组件：手风琴城市卡（左滑删除 + 展开详情）、胶囊搜索条、按坐标添加。
// 对齐 lib/ui/weather_page.dart 的摘要行 / 逐日 / 预警 / 引导卡口径。
package com.goodhub.goodtools

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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
                            // 手感口径（2026-11-12 手测反馈）：轻滑只露钮不误删——
                            // 删除须拉满近整行（≤-195f）或快甩且已过露钮位（≤-160f）；
                            // 过露钮位半程（≤-120f）松手回弹到露钮停留，可点删除键兜底。
                            val flung = lastDelta < -20f && offsetX <= -160f
                            if (flung || offsetX <= -195f) {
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
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("删除") { onDelete(); true })
                }
                .clickable(
                    onClickLabel = if (expanded) "收起天气预报" else "展开天气预报",
                    role = Role.Button,
                ) {
                    if (offsetX <= revealX / 2) offsetX = 0f else onToggle()
                },
            trailing = {
                // 箭头随展开态旋转（200ms，禁 Spring，对齐基线 AnimatedRotation 口径）；
                // 文字「收起/展开」保留作第二通道（§6 双通道纪律）。
                val rotation by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = tween(200),
                    label = "weatherCardArrow",
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = AppPalette.textMuted,
                        modifier = Modifier.rotate(rotation),
                    )
                    Text(
                        if (expanded) "收起" else "展开",
                        style = AppType.micro,
                        color = AppPalette.textMuted,
                    )
                }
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
    searching: Boolean = false,
    // 搜索框获得焦点即触发（结果区展开）。
    onFieldFocused: () -> Unit = {},
    // 展开态置顶实例的焦点控制器（折叠→展开切换时编程重聚焦，键盘不闪断）。
    focusRequester: FocusRequester? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        // 假把手已删：搜索卡不是抽屉，真把手在下方 BottomSheetPanel（双把手紧邻造成拖拽语义混乱）。
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("搜索城市") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            // 聚焦即回调：结果区展开（点搜索框准备输入时 peek 不足以呈现输入上下文）。
            modifier = Modifier
                .fillMaxWidth()
                .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                .onFocusChanged { if (it.isFocused) onFieldFocused() },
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
        )
    }
}

/** 搜索结果区：与搜索框分离渲染（排在搜索框上方，展开态显示；无面板壳）。 */
@Composable
fun WeatherSearchResults(
    search: CitySearchView?,
    searching: Boolean,
    onAddOption: (WeatherCityOptionView) -> Unit,
) {
    // 局部量触发可空智能转换：未搜索（null）不渲染任何内容，结果区只在有实质内容时出现。
    val result = search
    when {
        searching -> LoadingLine("搜索城市中…")
        result == null -> Unit
        !result.ok -> ErrorLine(
            code = result.errorCode ?: "ERROR",
            message = result.message,
            suggestion = result.suggestion,
        )
        result.options.isEmpty() -> Text(
            "查无此城，换个写法试试（支持行政区，如「朝阳区」）",
            style = AppType.compact,
            color = AppPalette.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        else -> Column {
            Text(
                "搜索结果",
                style = AppType.micro,
                color = AppPalette.textMuted,
                modifier = Modifier.padding(bottom = AppDimens.space4),
            )
            for (option in result.options) {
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
    var showAdvanced by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    // 提交逻辑抽取：主钮与键盘 Done 动作共用——键盘弹出时主钮被遮（抽屉内容无
    // 滚动余量），键盘流「经度 → Done」是可靠的提交通道。
    fun submit() {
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
    }

    SectionCard(title = "按坐标添加") {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("城市名称") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Next) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            OutlinedTextField(
                value = lat,
                onValueChange = { lat = it },
                label = { Text("纬度") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Next) }),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = lng,
                onValueChange = { lng = it },
                label = { Text("经度") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.weight(1f),
            )
        }
        // LocationId 折叠进「高级选项」：实现细节字段不占据普通用户视口。
        if (showAdvanced) {
            OutlinedTextField(
                value = locationId,
                onValueChange = { locationId = it },
                label = { Text("LocationId") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                "高级选项（LocationId）",
                style = AppType.micro,
                color = AppPalette.textMuted,
                modifier = Modifier
                    .clickable { showAdvanced = true }
                    .padding(vertical = AppDimens.space4),
            )
        }
        val currentError = error
        if (currentError != null) Text(currentError, style = AppType.compact, color = AppPalette.danger)
        // 主钮通栏：表单字段全部通栏，收尾按钮同宽形成视觉收束；键盘流提交见经度 Done。
        Button(
            onClick = { submit() },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("添加城市") }
    }
}

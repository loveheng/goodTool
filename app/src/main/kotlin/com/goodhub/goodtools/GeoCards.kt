// 地图页分段面板组件：搜索 / 路线 / 测距 / 纠偏。
// 面板外层已承载卡片，内部只用标题 + 分隔线，避免双层边框。
package com.goodhub.goodtools

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.ports.CitySearchView
import com.goodhub.goodtools.core.ports.FavoritePlaceView
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView
import com.goodhub.goodtools.core.ports.RouteView
import com.goodhub.goodtools.core.ports.WeatherCityOptionView
import com.goodhub.goodtools.core.ports.groupFavoritesByFolder

private val ROUTE_MODES = listOf("步行" to "walking", "骑行" to "cycling", "驾车" to "driving", "公交" to "transit")

@Composable
fun GeoSearchCard(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    view: GeoSearchView?,
    loading: Boolean,
    onPick: (PlaceView) -> Unit,
    onPickAsOrigin: (PlaceView) -> Unit,
    onPickAsDestination: (PlaceView) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("搜索地点", style = AppType.titleSmall, color = AppPalette.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("地点 / 地址") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(AppDimens.space8))
            Button(onClick = onSearch) { Text("搜索") }
        }
        if (loading) {
            LoadingLine("搜索中…")
        } else if (view == null) {
            EmptyState("输入关键词搜索地点", "geocode + POI 双源合并，与 MCP 工具面同源")
        } else if (!view.ok) {
            ErrorLine(view.errorCode ?: "ERROR", view.message)
        } else {
            if (view.places.isEmpty()) EmptyState("查无此地点")
            // 截断 10 条（对齐基线 >10 条截断口径）。
            for (place in view.places.take(10)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = AppDimens.space4),
                ) {
                    Text(place.name, style = AppType.listItem, color = AppPalette.onSurface)
                    val address = place.address
                    if (address != null) {
                        Text(address, style = AppType.micro, color = AppPalette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TelemetryText(place.formatted, color = AppPalette.dataRef)
                    Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space4)) {
                        TextButton(onClick = { onPick(place) }) { Text("设为选点") }
                        TextButton(onClick = { onPickAsOrigin(place) }) { Text("设起点") }
                        TextButton(onClick = { onPickAsDestination(place) }) { Text("设终点") }
                    }
                }
                AppDivider()
            }
            for (warning in view.warnings) {
                Text("部分源失败：$warning", style = AppType.micro, color = AppPalette.l2Warn)
            }
        }
    }
}

@Composable
fun GeoRouteCard(
    origin: PlaceView?,
    destination: PlaceView?,
    city: String,
    onCityChange: (String) -> Unit,
    mode: String,
    onModeChange: (String) -> Unit,
    view: RouteView?,
    loading: Boolean,
    onPlan: () -> Unit,
    onUseMyLocation: () -> Unit = {},
    onClearOrigin: () -> Unit = {},
    onClearDestination: () -> Unit = {},
    onPickMode: () -> Unit = {},
    onPickModeDestination: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("路线规划", style = AppType.titleSmall, color = AppPalette.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("起点：${origin?.name ?: "未选"}", style = AppType.compact, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
            if (origin != null) {
                TextButton(onClick = onClearOrigin) { Text("清除起点", style = AppType.micro, color = AppPalette.textMuted) }
            } else {
                TextButton(onClick = onPickMode) { Text("点地图设起点", style = AppType.micro, color = AppPalette.l1Info) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("终点：${destination?.name ?: "未选"}", style = AppType.compact, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
            if (destination != null) {
                TextButton(onClick = onClearDestination) { Text("清除终点", style = AppType.micro, color = AppPalette.textMuted) }
            } else {
                TextButton(onClick = onPickModeDestination) { Text("点地图设终点", style = AppType.micro, color = AppPalette.l1Info) }
            }
        }
        // 默认起点 = 当前位置：路线规划自动以定位结果兜底；路线段另给「当前位置」快捷
        // chip 显式设定（对齐 geo.md「默认起点 = 当前位置」口径）。
        TextButton(onClick = onUseMyLocation) { Text("使用当前位置作为起点") }
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8), modifier = Modifier.fillMaxWidth()) {
            for ((label, key) in ROUTE_MODES) {
                OutlinedButton(onClick = { onModeChange(key) }, modifier = Modifier.weight(1f)) {
                    Text(
                        label,
                        style = AppType.micro,
                        color = if (mode == key) AppPalette.l1Info else AppPalette.onSurfaceVariant,
                    )
                }
            }
        }
        if (mode == "transit") {
            OutlinedTextField(
                value = city,
                onValueChange = onCityChange,
                label = { Text("公交城市（公交模态必填）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(onClick = onPlan) { Text("规划路线") }
        if (loading) {
            LoadingLine("规划中…")
        } else if (view != null && !view.ok) {
            ErrorLine(view.errorCode ?: "ERROR", view.message)
        } else if (view != null) {
            TelemetryText("${view.mode ?: mode} · ${view.durationText} · ${view.distanceText}", color = AppPalette.l1Ok)
            val taxi = view.taxiCost
            if (taxi != null) TelemetryText("打车约 ¥$taxi")
            val steps = view.steps.take(12)
            for ((index, step) in steps.withIndex()) {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4)) {
                    TelemetryText("${index + 1}", color = AppPalette.l2Accent)
                    Spacer(Modifier.width(AppDimens.space8))
                    Column(Modifier.weight(1f)) {
                        Text(step.instruction, style = AppType.compact, color = AppPalette.onSurface)
                        val orientation = step.orientation
                        if (orientation != null) {
                            Text(orientation, style = AppType.micro, color = AppPalette.textMuted)
                        }
                    }
                }
            }
            if (view.steps.size > steps.size) {
                Text("仅显示前 12 步（共 ${view.steps.size} 步）", style = AppType.micro, color = AppPalette.textMuted)
            }
        }
    }
}

@Composable
fun GeoMeasureCard(
    points: List<GeoPoint>,
    view: GeoView?,
    pickActive: Boolean = false,
    onTogglePick: () -> Unit = {},
    onClear: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("测距", style = AppType.titleSmall, color = AppPalette.onSurface)
        Text(
            "激活「测距打点」后点地图落点（上限 2 点），纯内核直线距离零出网",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        TelemetryText("打点进度：${points.size}/2", color = AppPalette.dataRef)
        points.forEachIndexed { index, point ->
            TelemetryText("点${index + 1}：%.6f, %.6f".format(point.lat, point.lng), color = AppPalette.dataRef)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            Button(onClick = onTogglePick, modifier = Modifier.weight(1f)) {
                Text(if (pickActive) "取消打点" else "激活打点")
            }
            OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f)) { Text("清除打点") }
        }
        if (view != null && !view.ok) {
            ErrorLine(view.errorCode ?: "ERROR", view.message)
        } else if (view != null) {
            TelemetryText(view.distanceText, color = AppPalette.l1Ok)
        }
    }
}

@Composable
fun GeoConvertCard(
    lat: String,
    lng: String,
    onConvert: (Double, Double) -> Unit,
    view: GeoView?,
) {
    // 独立输入控制器（对齐旧版 _lat/_lng 独立 TextFieldController）：纠偏输入
    // 不回写画布选点，避免「输纠偏坐标把地图拖走」的耦合。
    var latText by remember { mutableStateOf(lat) }
    var lngText by remember { mutableStateOf(lng) }
    var inputError by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("坐标纠偏", style = AppType.titleSmall, color = AppPalette.onSurface)
        Text("输入 WGS-84 坐标，同屏查看三坐标系结果（无需 Key 与权限）", style = AppType.micro, color = AppPalette.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            OutlinedTextField(
                value = latText,
                onValueChange = { latText = it },
                label = { Text("纬度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = lngText,
                onValueChange = { lngText = it },
                label = { Text("经度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Button(onClick = {
            val latValue = latText.toDoubleOrNull()
            val lngValue = lngText.toDoubleOrNull()
            if (latValue != null && lngValue != null) {
                inputError = null
                onConvert(latValue, lngValue)
            } else {
                inputError = "请输入合法的经纬度数字（纬度 -90~90，经度 -180~180）"
            }
        }) { Text("换算") }
        inputError?.let {
            Text(it, style = AppType.compact, color = AppPalette.danger)
        }
        if (view != null && !view.ok) {
            ErrorLine(view.errorCode ?: "ERROR", view.message)
        } else if (view != null) {
            for (point in view.points) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        point.label,
                        style = AppType.compact,
                        color = AppPalette.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryText(point.formatted, color = AppPalette.dataRef)
                }
            }
        } else {
            EmptyState("WGS84 → GCJ02 → BD09", "纯内核换算，零出网")
        }
    }
}

@Composable
fun GeoFavoriteCard(
    favorites: List<FavoritePlaceView>,
    lat: String,
    lng: String,
    onAdd: (String, Double, Double, String?) -> Unit,
    onDelete: (String) -> Unit,
    onPick: (PlaceView) -> Unit,
    onOrigin: (PlaceView) -> Unit,
    onDestination: (PlaceView) -> Unit,
    onFillCurrentLocation: () -> Unit = {},
) {
    var name by remember { mutableStateOf("") }
    var favLat by remember { mutableStateOf(lat) }
    var favLng by remember { mutableStateOf(lng) }
    var folder by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val groups = groupFavoritesByFolder(favorites)
    val existingFolders = favorites.map { it.folder }.filter { it.isNotBlank() }.distinct()
    // 删除两段确认：首击进入待确认态（3 秒未确认自动复位），再击才真正删除——
    // 收藏删除无撤销通道，防单次误触不可逆。
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingDeleteId) {
        if (pendingDeleteId != null) {
            kotlinx.coroutines.delay(3000)
            if (pendingDeleteId != null) pendingDeleteId = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("收藏地点", style = AppType.titleSmall, color = AppPalette.onSurface)
        if (favorites.isEmpty()) {
            EmptyState("暂无收藏", "按当前选点坐标在下方添加")
        } else {
            for (group in groups) {
                Text(
                    "${group.folder.ifBlank { "未分类" }}（${group.places.size}）",
                    style = AppType.compact,
                    color = AppPalette.onSurfaceVariant,
                )
                for (place in group.places) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4)) {
                        Text(place.name, style = AppType.listItem, color = AppPalette.onSurface)
                        TelemetryText(place.formatted, color = AppPalette.dataRef)
                        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space4)) {
                            TextButton(onClick = { onPick(place.toPlaceView()) }) { Text("选点") }
                            TextButton(onClick = { onOrigin(place.toPlaceView()) }) { Text("起点") }
                            TextButton(onClick = { onDestination(place.toPlaceView()) }) { Text("终点") }
                            val confirming = pendingDeleteId == place.id
                            TextButton(onClick = {
                                if (confirming) {
                                    pendingDeleteId = null
                                    onDelete(place.id)
                                } else {
                                    pendingDeleteId = place.id
                                }
                            }) {
                                Text(
                                    if (confirming) "确认删除？" else "删除",
                                    color = if (confirming) AppPalette.danger else AppPalette.textMuted,
                                )
                            }
                        }
                    }
                    AppDivider()
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            OutlinedTextField(
                value = favLat,
                onValueChange = { favLat = it },
                label = { Text("纬度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = favLng,
                onValueChange = { favLng = it },
                label = { Text("经度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        TextButton(onClick = {
            onFillCurrentLocation()
            favLat = lat
            favLng = lng
        }) { Text("填入当前位置", color = AppPalette.l1Info) }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("收藏名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = folder,
            onValueChange = { folder = it },
            label = { Text("收藏夹（可选）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (existingFolders.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space4), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                for (existing in existingFolders) {
                    OutlinedButton(onClick = { folder = existing }) { Text(existing, style = AppType.micro) }
                }
            }
        }
        val currentError = error
        if (currentError != null) Text(currentError, style = AppType.compact, color = AppPalette.danger)
        Button(onClick = {
            val latValue = favLat.toDoubleOrNull()
            val lngValue = favLng.toDoubleOrNull()
            if (name.isBlank() || latValue == null || lngValue == null) {
                error = "请填写名称与合法坐标"
            } else {
                error = null
                onAdd(name.trim(), latValue, lngValue, folder.trim().takeIf { it.isNotEmpty() })
                // 成功后清名称/坐标但保留收藏夹（连续录入同夹，对齐旧版 _addFavorite）。
                name = ""
                favLat = ""
                favLng = ""
            }
        }) { Text("添加收藏") }
    }
}

private fun FavoritePlaceView.toPlaceView(): PlaceView = PlaceView(
    name = name,
    lat = lat,
    lng = lng,
    address = address,
)

@Composable
fun GeoWeatherCard(
    lat: String,
    lng: String,
    view: CitySearchView?,
    loading: Boolean,
    onLookup: (Double, Double) -> Unit,
    onAdd: (WeatherCityOptionView) -> Unit,
    pickActive: Boolean = false,
    onTogglePick: () -> Unit = {},
) {
    val latValue = lat.toDoubleOrNull()
    val lngValue = lng.toDoubleOrNull()
    var lookupError by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("选点加城市", style = AppType.titleSmall, color = AppPalette.onSurface)
        Text(
            "按当前选点坐标反查行政区，加入天气城市列表（与天气页同库）",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        TelemetryText("$lat, $lng", color = AppPalette.dataRef)
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            Button(onClick = onTogglePick, modifier = Modifier.weight(1f)) {
                Text(if (pickActive) "取消选点" else "激活地图选点")
            }
            Button(onClick = {
                if (latValue != null && lngValue != null) {
                    lookupError = null
                    onLookup(latValue, lngValue)
                } else {
                    lookupError = "当前选点坐标无效，重新选点后再反查"
                }
            }, modifier = Modifier.weight(1f)) { Text("反查所在城市") }
        }
        lookupError?.let {
            Text(it, style = AppType.compact, color = AppPalette.danger)
        }
        when {
            loading -> LoadingLine("反查中…")
            view == null -> EmptyState("点击反查获取候选城市")
            !view.ok -> ErrorLine(
                code = view.errorCode ?: "ERROR",
                message = view.message,
                suggestion = view.suggestion,
            )
            view.options.isEmpty() -> Text(
                "该坐标无匹配城市（海域或无人区），换个点试试",
                style = AppType.compact,
                color = AppPalette.textMuted,
            )
            else -> for (option in view.options) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        option.name,
                        style = AppType.compact,
                        color = AppPalette.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onAdd(option) }) { Text("添加") }
                }
                AppDivider()
            }
        }
    }
}

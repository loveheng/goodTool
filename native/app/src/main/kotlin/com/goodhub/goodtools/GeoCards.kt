// 地图页分段面板组件：搜索 / 路线 / 测距 / 纠偏。
// 面板外层已承载卡片，内部只用标题 + 分隔线，避免双层边框。
package com.goodhub.goodtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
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
            for (place in view.places.take(8)) {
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
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("路线规划", style = AppType.titleSmall, color = AppPalette.onSurface)
        Text(
            "起点 / 终点来自搜索结果（搜索段「设起点 / 设终点」）",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        Text("起点：${origin?.name ?: "未选"}", style = AppType.compact, color = AppPalette.onSurface)
        Text("终点：${destination?.name ?: "未选"}", style = AppType.compact, color = AppPalette.onSurface)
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
    origin: PlaceView?,
    destination: PlaceView?,
    view: GeoView?,
    onMeasure: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("测距", style = AppType.titleSmall, color = AppPalette.onSurface)
        Text("按已选的两个点计算直线距离（纯内核，零出网）", style = AppType.micro, color = AppPalette.textMuted)
        TelemetryText(origin?.formatted ?: "起点未选", color = AppPalette.dataRef)
        TelemetryText(destination?.formatted ?: "终点未选", color = AppPalette.dataRef)
        Button(onClick = onMeasure) { Text("计算直线距离") }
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
    onLatChange: (String) -> Unit,
    lng: String,
    onLngChange: (String) -> Unit,
    onConvert: () -> Unit,
    view: GeoView?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("坐标纠偏", style = AppType.titleSmall, color = AppPalette.onSurface)
        Text("输入 WGS-84 坐标，同屏查看三坐标系结果（无需 Key 与权限）", style = AppType.micro, color = AppPalette.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            OutlinedTextField(
                value = lat,
                onValueChange = onLatChange,
                label = { Text("纬度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = lng,
                onValueChange = onLngChange,
                label = { Text("经度") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Button(onClick = onConvert) { Text("换算") }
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
) {
    var name by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val groups = groupFavoritesByFolder(favorites)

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
                            TextButton(onClick = { onDelete(place.id) }) { Text("删除") }
                        }
                    }
                    AppDivider()
                }
            }
        }
        Text("按当前选点坐标添加：$lat, $lng", style = AppType.micro, color = AppPalette.textMuted)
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
        val currentError = error
        if (currentError != null) Text(currentError, style = AppType.compact, color = AppPalette.danger)
        Button(onClick = {
            val latValue = lat.toDoubleOrNull()
            val lngValue = lng.toDoubleOrNull()
            if (name.isBlank() || latValue == null || lngValue == null) {
                error = "请填写名称与合法选点坐标"
            } else {
                error = null
                onAdd(name.trim(), latValue, lngValue, folder.trim().takeIf { it.isNotEmpty() })
                name = ""
                folder = ""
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
) {
    val latValue = lat.toDoubleOrNull()
    val lngValue = lng.toDoubleOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("选点加城市", style = AppType.titleSmall, color = AppPalette.onSurface)
        Text(
            "按当前选点坐标反查行政区，加入天气城市列表（与天气页同库）",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        TelemetryText("$lat, $lng", color = AppPalette.dataRef)
        Button(onClick = {
            if (latValue != null && lngValue != null) onLookup(latValue, lngValue)
        }) { Text("反查所在城市") }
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

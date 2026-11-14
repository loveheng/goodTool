// 地图页分段面板组件：搜索 / 路线 / 测距 / 纠偏。
// 面板外层已承载卡片，内部只用标题 + 分隔线，避免双层边框。
package com.goodhub.goodtools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
    view: GeoSearchView?,
    loading: Boolean,
    onPick: (PlaceView) -> Unit,
    onPickAsOrigin: (PlaceView) -> Unit,
    onPickAsDestination: (PlaceView) -> Unit,
    /** 到这里（安静纸面 spec §5 搜索直通路线）：终点=结果地，起点=我的位置兜底，直接规划。 */
    onGoHere: (PlaceView) -> Unit = {},
    /** 收藏此地点（B 方案快照来源一）：预填名称/地址/坐标，切收藏 tab。 */
    onFavorite: (PlaceView) -> Unit = {},
) {
    // 搜索输入已上收为面板门面（spec §5：门面即真搜索框），本卡只承载结果列表。
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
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
                    // 坐标行退役（用户裁决「人类用户看不懂坐标」）：名称 + 地址即人类可读定位。
                    // 动作平铺（用户裁决）：MoreVert 溢出菜单退役——动作与结果行平铺直读，
                    // 免开菜单的点击税；横滑兜底窄屏。
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    ) {
                        TextButton(onClick = { onGoHere(place) }) { Text("到这里", color = AppPalette.l1Info) }
                        TextButton(onClick = { onFavorite(place) }) { Text("收藏") }
                        TextButton(onClick = { onPick(place) }) { Text("选点") }
                        TextButton(onClick = { onPickAsOrigin(place) }) { Text("起点") }
                        TextButton(onClick = { onPickAsDestination(place) }) { Text("终点") }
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
    onClearOrigin: () -> Unit = {},
    onClearDestination: () -> Unit = {},
    onPickMode: () -> Unit = {},
    onPickModeDestination: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("路线规划", style = AppType.titleSmall, color = AppPalette.onSurface)
        // 功能代替按钮（安静纸面 spec §5）：行即入口——点击行进入对应选点模式，
        // 已选时行尾 ✕ 清除；「点地图设起点/终点」文字钮退役。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "点地图设起点") { onPickMode() },
        ) {
            Text("起点：${origin?.name ?: "点地图选"}", style = AppType.compact, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
            if (origin != null) {
                Icon(Icons.Filled.Close, contentDescription = "清除起点", tint = AppPalette.textMuted, modifier = Modifier.size(AppDimens.space20).clickable(onClickLabel = "清除起点") { onClearOrigin() })
            } else {
                Icon(Icons.Filled.Place, contentDescription = null, tint = AppPalette.l1Info, modifier = Modifier.size(AppDimens.space20))
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "点地图设终点") { onPickModeDestination() },
        ) {
            Text("终点：${destination?.name ?: "点地图选"}", style = AppType.compact, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
            if (destination != null) {
                Icon(Icons.Filled.Close, contentDescription = "清除终点", tint = AppPalette.textMuted, modifier = Modifier.size(AppDimens.space20).clickable(onClickLabel = "清除终点") { onClearDestination() })
            } else {
                Icon(Icons.Filled.Place, contentDescription = null, tint = AppPalette.l1Info, modifier = Modifier.size(AppDimens.space20))
            }
        }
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
        // 网络动作显式触发（安静纸面 spec §5）：两端齐才可规划，未齐按钮文案自带原因。
        Button(onClick = onPlan, enabled = origin != null && destination != null, modifier = Modifier.fillMaxWidth()) {
            Text(if (origin == null) "先选起点" else if (destination == null) "再选终点" else "规划路线")
        }
        if (loading) {
            LoadingLine("规划中…")
        } else if (view != null && !view.ok) {
            ErrorLine(view.errorCode ?: "ERROR", view.message)
        } else if (view != null) {
            TelemetryText("${view.mode ?: mode} · ${view.durationText} · ${view.distanceText}")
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
        // 打点坐标行退役（人类用户看不懂坐标）：进度 + 距离结果即全部信息。
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            Button(onClick = onTogglePick, modifier = Modifier.weight(1f)) {
                Text(if (pickActive) "取消打点" else "激活打点")
            }
            OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f)) { Text("清除打点") }
        }
        if (view != null && !view.ok) {
            ErrorLine(view.errorCode ?: "ERROR", view.message)
        } else if (view != null) {
            TelemetryText(view.distanceText)
        }
    }
}

@Composable
fun GeoFavoriteCard(
    favorites: List<FavoritePlaceView>,
    lat: String,
    lng: String,
    /** 收藏快照（B 方案）：草稿一旦成立不被后续点选覆盖——所见即所存。 */
    draft: PlaceView?,
    /** 快照来源："search" / "map"。 */
    draftSource: String?,
    /** 收藏当前选点（对图上 marker 做快照；重复点击=用最新选点重取）。 */
    onUseCurrentPick: () -> Unit,
    onAdd: (String, Double, Double, String?) -> Unit,
    onDelete: (String) -> Unit,
    onPick: (PlaceView) -> Unit,
    onOrigin: (PlaceView) -> Unit,
    onDestination: (PlaceView) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // 快照成立时预填名称（搜索来源带地点名；地图选点留空待命名）。
    LaunchedEffect(draft) { name = draft?.name.orEmpty() }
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
                        // 坐标遥测退役（人类用户看不懂坐标）：有地址显地址，无则只留名称。
                    // 按钮收敛：行内主操作「选点」+ 删除两段式确认；起点/终点收进溢出菜单。
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppDimens.space4)) {
                        TextButton(onClick = { onPick(place.toPlaceView()) }) { Text("选点") }
                        val confirming = pendingDeleteId == place.id
                        if (confirming) {
                            TextButton(onClick = {
                                pendingDeleteId = null
                                onDelete(place.id)
                            }) {
                                Text("确认删除？", color = AppPalette.danger)
                            }
                        } else {
                            var favMenu by remember(place.id) { mutableStateOf(false) }
                            IconButton(onClick = { favMenu = true }, modifier = Modifier.size(AppDimens.space28)) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "更多操作（设起点/设终点/删除）", tint = AppPalette.textMuted)
                            }
                            DropdownMenu(expanded = favMenu, onDismissRequest = { favMenu = false }) {
                                DropdownMenuItem(text = { Text("设为起点") }, onClick = { favMenu = false; onOrigin(place.toPlaceView()) })
                                DropdownMenuItem(text = { Text("设为终点") }, onClick = { favMenu = false; onDestination(place.toPlaceView()) })
                                DropdownMenuItem(
                                    text = { Text("删除", color = AppPalette.danger) },
                                    onClick = { favMenu = false; pendingDeleteId = place.id },
                                )
                            }
                        }
                    }
                    }
                    AppDivider()
                }
            }
        }
        // B 方案快照模型：草稿一旦成立不被后续点选覆盖（所见即所存）。
        when {
            draft != null -> {
                // 来源行：保存前一眼确认存的是哪。
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (draftSource == "search") "来自：搜索 · ${draft.name.ifBlank { "未命名地点" }}" else "来自：地图选点",
                        style = AppType.micro,
                        color = AppPalette.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // 重取 = 用最新选点覆盖快照（「收藏当前选点」动作本身）。
                    TextButton(onClick = onUseCurrentPick) { Text("重取当前选点", style = AppType.micro, color = AppPalette.l1Info) }
                }
            }
            else -> {
                // 尚无快照：对图上 marker 一键快照；或从搜索结果菜单「收藏此地点」。
                OutlinedButton(onClick = onUseCurrentPick, enabled = lat.toDoubleOrNull() != null && lng.toDoubleOrNull() != null, modifier = Modifier.fillMaxWidth()) {
                    Text(if (lat.toDoubleOrNull() != null) "收藏当前选点" else "先点地图选点，再收藏")
                }
                Text("也可在搜索结果菜单选「收藏此地点」", style = AppType.micro, color = AppPalette.textMuted)
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(if (draftSource == "map") "收藏名称（默认「地图选点」，可改名）" else "收藏名称") },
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
            val latValue = draft?.lat ?: lat.toDoubleOrNull()
            val lngValue = draft?.lng ?: lng.toDoubleOrNull()
            if (latValue == null || lngValue == null) {
                error = "还没有收藏点：点地图选点，或从搜索结果菜单收藏"
            } else {
                error = null
                // 名称兜底：地图选点快照无名称时用「地图选点」，不阻塞保存。
                val finalName = name.trim().ifBlank { if (draftSource == "map") "地图选点" else "" }
                if (finalName.isBlank()) {
                    error = "请填写名称"
                } else {
                    onAdd(finalName, latValue, lngValue, folder.trim().takeIf { it.isNotEmpty() })
                    // 成功后清名称但保留收藏夹（连续录入同夹，对齐旧版 _addFavorite）。
                    name = ""
                }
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

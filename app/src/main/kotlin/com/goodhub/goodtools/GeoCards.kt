// 地图页分段面板组件：搜索 / 路线 / 测距 / 纠偏。
// 面板外层已承载卡片，内部只用标题 + 分隔线，避免双层边框。
package com.goodhub.goodtools

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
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
import com.goodhub.goodtools.ui.primitives.CollapsibleBlockShell
import com.goodhub.goodtools.core.ports.GeoSearchView
import com.goodhub.goodtools.core.ports.GeoView
import com.goodhub.goodtools.core.ports.PlaceView
import com.goodhub.goodtools.core.ports.WeatherCityOptionView
import com.goodhub.goodtools.core.ports.groupFavoritesByFolder

@Composable
fun GeoSearchCard(
    view: GeoSearchView?,
    loading: Boolean,
    onPick: (PlaceView) -> Unit,
    /** 收藏此地点（B 方案快照来源一）：预填名称/地址/坐标，切收藏 tab。 */
    onFavorite: (PlaceView) -> Unit = {},
    /** Key 缺失类错误的「去设置配置 Key」动作入口（geo.md 配置引导承诺）。 */
    onOpenSettings: () -> Unit = {},
) {
    // 搜索输入已上收为面板门面（spec §5：门面即真搜索框），本卡只承载结果列表。
    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        if (loading) {
            LoadingLine("搜索中…")
        } else if (view == null) {
            EmptyState("输入关键词搜索地点", "geocode + POI 双源合并，与 MCP 工具面同源")
        } else if (!view.ok) {
            val code = view.errorCode ?: "ERROR"
            // geo.md 承诺「引导 UI 弹配置卡片」：Key 缺失类错误给出去设置的动作入口。
            ErrorLine(
                code,
                view.message,
                actionLabel = if ("KEY_MISSING" in code) "去设置配置 Key" else null,
                onAction = if ("KEY_MISSING" in code) onOpenSettings else null,
            )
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
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TextButton(onClick = { onFavorite(place) }) { Text("收藏") }
                        TextButton(onClick = { onPick(place) }) { Text("选点") }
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

/** 离线地图管理卡（P2，测距 tab 内嵌）：省→市两级分组展示，省头展开城市行；2s 轮询刷新下载进度。 */
@Composable
fun GeoOfflineMapCard(port: com.goodhub.goodtools.core.ports.OfflineMapPort) {
    var provinces by remember { mutableStateOf(emptyList<com.goodhub.goodtools.core.ports.OfflinePackageView>()) }
    var cities by remember { mutableStateOf(emptyList<com.goodhub.goodtools.core.ports.OfflinePackageView>()) }
    var loaded by remember { mutableStateOf(false) }
    // 展开的省代码前缀集合（默认全部收起，点省头展开城市行）。
    var expanded by remember { mutableStateOf(emptySet<String>()) }

    // 初始拉取 + 2s 轮询（下载进度刷新）；port 实现内部挂 IO，此处挂起调用。
    LaunchedEffect(Unit) {
        while (true) {
            provinces = port.provinces()
            cities = port.cities()
            loaded = true
            kotlinx.coroutines.delay(2000)
        }
    }

    if (!loaded) {
        Text("加载中…", style = AppType.compact, color = AppPalette.textMuted)
        return
    }
    if (provinces.isEmpty()) {
        EmptyState("暂无离线数据", "请检查网络后重试")
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        // 城市 adcode 前 2 位 = 省代码前 2 位（SDK 无直接省归属字段，行政区划码匹配）。
        val citiesByProvince = cities.groupBy { it.adcode.take(2) }
        for (prov in provinces) {
            val prefix = prov.adcode.take(2)
            val provCities = citiesByProvince[prefix].orEmpty()
            val isOpen = prefix in expanded
            Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space4)) {
                // 省头：省名 + 省级包大小/状态/进度 + 省级包下载（或省级包删除）。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        prov.name,
                        style = AppType.listItem,
                        color = AppPalette.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { expanded = if (isOpen) expanded - prefix else expanded + prefix },
                    )
                    if (provCities.isNotEmpty() || prov.sizeBytes > 0) {
                        Text(
                            offlineStateLabel(prov) + " · " + prov.sizeBytes / 1024 / 1024 + " MB",
                            style = AppType.compact,
                            color = AppPalette.textMuted,
                            modifier = Modifier
                                .clickable { expanded = if (isOpen) expanded - prefix else expanded + prefix },
                        )
                    }
                    when {
                        prov.state == com.amap.api.maps.offlinemap.OfflineMapStatus.SUCCESS ->
                            TextButton(onClick = { port.remove(prov.code) }) { Text("删除", color = AppPalette.l2Warn) }
                        prov.state == com.amap.api.maps.offlinemap.OfflineMapStatus.LOADING ||
                            prov.state == com.amap.api.maps.offlinemap.OfflineMapStatus.UNZIP ||
                            prov.state == com.amap.api.maps.offlinemap.OfflineMapStatus.WAITING ->
                            TextButton(onClick = { port.pause(prov.name) }) { Text("暂停") }
                        else ->
                            TextButton(onClick = { port.download(prov.name) }) { Text("下载", color = AppPalette.l1Info) }
                    }
                }
                if (isOpen) {
                    for (c in provCities) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "　${c.name}（${offlineStateLabel(c)} · ${c.sizeBytes / 1024 / 1024} MB）",
                                style = AppType.compact,
                                color = AppPalette.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            when {
                                c.state == com.amap.api.maps.offlinemap.OfflineMapStatus.SUCCESS ->
                                    TextButton(onClick = { port.remove(c.code) }) { Text("删除", color = AppPalette.l2Warn) }
                                c.state == com.amap.api.maps.offlinemap.OfflineMapStatus.LOADING ||
                                    c.state == com.amap.api.maps.offlinemap.OfflineMapStatus.UNZIP ||
                                    c.state == com.amap.api.maps.offlinemap.OfflineMapStatus.WAITING ->
                                    TextButton(onClick = { port.pause(c.name) }) { Text("暂停") }
                                else ->
                                    TextButton(onClick = { port.downloadCity(c.name) }) { Text("下载", color = AppPalette.l1Info) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** SDK 状态码 → 中文标签（下载中带进度）。 */
private fun offlineStateLabel(p: com.goodhub.goodtools.core.ports.OfflinePackageView): String = when (p.state) {
    com.amap.api.maps.offlinemap.OfflineMapStatus.SUCCESS -> "已下载"
    com.amap.api.maps.offlinemap.OfflineMapStatus.LOADING -> "下载中 ${p.progress}%"
    com.amap.api.maps.offlinemap.OfflineMapStatus.UNZIP -> "解压中"
    com.amap.api.maps.offlinemap.OfflineMapStatus.WAITING -> "排队中"
    com.amap.api.maps.offlinemap.OfflineMapStatus.PAUSE -> "已暂停"
    com.amap.api.maps.offlinemap.OfflineMapStatus.CHECKUPDATES -> "检查更新"
    com.amap.api.maps.offlinemap.OfflineMapStatus.NEW_VERSION -> "有新版本"
    com.amap.api.maps.offlinemap.OfflineMapStatus.ERROR -> "失败"
    else -> "未下载"
}

/** 图层面板弹窗（P1）：浮钮 Layers 入口，四层整层开关（离线地图管理在测距 tab 面板）。 */
@Composable
fun MapLayersDialog(
    layers: MapLayersState,
    markerCount: Int,
    measureCount: Int,
    sketchCount: Int,
    photoCount: Int,
    onChange: (MapLayersState) -> Unit,
    onPhotoToggle: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("地图图层") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                LayerToggleRow("标记图层", markerCount, layers.markers, "layer_switch_markers") { onChange(layers.copy(markers = !layers.markers)) }
                LayerToggleRow("测距图层", measureCount, layers.measure, "layer_switch_measure") { onChange(layers.copy(measure = !layers.measure)) }
                LayerToggleRow("徒手画线图层", sketchCount, layers.sketch, "layer_switch_sketch") { onChange(layers.copy(sketch = !layers.sketch)) }
                LayerToggleRow("照片图层", photoCount, layers.photo, "layer_switch_photo") { onPhotoToggle() }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun LayerToggleRow(
    label: String,
    count: Int,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            "$label（$count）",
            style = AppType.listItem,
            color = AppPalette.onSurface,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

/** 类别中文名（五选一，契约 = docs/project/trip-plan.md §3.2）。 */
private val MARKER_CATEGORY_LABELS = listOf(
    "SCENIC" to "景点", "FOOD" to "餐饮", "HOTEL" to "住宿", "TRANSPORT" to "交通", "OTHER" to "其他",
)

/** 类别显隐 chips 行（与分组显隐同面板）。 */
@Composable
private fun MarkerVisibilityRow(
    label: String,
    entries: List<Pair<String, String>>,
    hidden: Set<String>,
    onToggle: (String) -> Unit,
    /** 仅显示此组（trip-plan 交互增强）：非空 = solo 互斥模式生效；onSolo(null) 恢复全量。 */
    solo: String? = null,
    onSolo: ((String?) -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        Text(label, style = AppType.micro, color = AppPalette.textMuted)
        for ((key, cn) in entries) {
            FilterChip(
                selected = if (solo != null) key == solo else key !in hidden,
                onClick = { onToggle(key) },
                label = { Text(cn, style = AppType.micro) },
            )
            if (onSolo != null) {
                TextButton(onClick = { onSolo(if (solo == key) null else key) }) {
                    Text("仅看", style = AppType.micro, color = AppPalette.l1Info)
                }
            }
        }
    }
}

/** 标记管理卡（trip-plan S2）：建标表单 + 去重提示 + 行动作 + 分组/类别显隐。 */
@Composable
fun GeoMarkerCard(
    markers: List<com.goodhub.goodtools.core.service.GeoMarker>,
    groups: List<com.goodhub.goodtools.core.service.MarkerGroup>,
    hiddenGroups: Set<String>,
    hiddenCategories: Set<String>,
    onToggleGroup: (String) -> Unit,
    onToggleCategory: (String) -> Unit,
    /** 仅显示此组（trip-plan 交互增强）：非空 = 地图/列表只渲染该组。 */
    soloGroupId: String? = null,
    onSoloGroup: ((String?) -> Unit)? = null,
    /** 仅显示此类别（类别 solo，与分组 solo 同构）：非空 = 地图/列表只渲染该类别。 */
    soloCategoryId: String? = null,
    onSoloCategory: ((String?) -> Unit)? = null,
    lat: String,
    lng: String,
    /** 建标草稿（B 方案快照）：来自搜索（名称预填）或地图选点（坐标预填）。 */
    draft: PlaceView?,
    draftSource: String?,
    onUseCurrentPick: () -> Unit,
    onAdd: (name: String, lat: Double, lng: Double, category: String, groupId: String?, note: String?, force: Boolean) -> MarkerWriteResult,
    onUpdate: (id: String, fields: Map<String, Any?>) -> MarkerWriteResult,
    onDelete: (id: String) -> MarkerWriteResult,
    onGroupAdd: (name: String) -> MarkerWriteResult,
    onPick: (lat: Double, lng: Double, name: String) -> Unit,
    /** 我的位置（GCJ-02）：非空才显示「5km 内」附近过滤 chip。 */
    myLocation: Pair<Double, Double>? = null,
) {
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("OTHER") }
    var note by remember { mutableStateOf("") }
    var groupId by remember { mutableStateOf<String?>(null) }
    var showNewGroup by remember { mutableStateOf(false) }
    var newGroupNameText by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var dedupPending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 类别文件夹化（用户裁决）：节头 = 类别文件夹（点击折叠/展开该节标记）。
    var expandedCategories by remember {
        mutableStateOf(MARKER_CATEGORY_LABELS.map { it.first }.toSet())
    }
    // 草稿成立时预填名称（搜索来源带 POI 名；地图选点留空待命名）。
    LaunchedEffect(draft) {
        name = draft?.name.orEmpty()
        dedupPending = false
    }

    // 面板过滤（geo S1 §4.1）：关键词子串 + 可选 5km 附近——本地过滤，不经网关。
    var filterText by remember { mutableStateOf("") }
    var nearOnly by remember { mutableStateOf(false) }
    val visible = markers.filter { m ->
        (m.groupId == null || m.groupId !in hiddenGroups) &&
            (soloCategoryId == null || m.category.name == soloCategoryId) &&
            m.category.name !in hiddenCategories
    }.filter { m ->
        val kw = filterText.trim()
        (kw.isEmpty() || m.name.contains(kw, ignoreCase = true) || (m.note?.contains(kw, ignoreCase = true) == true))
    }.filter { m ->
        if (!nearOnly) return@filter true
        val my = myLocation ?: return@filter true
        val dLat = (m.lat - my.first) * 111320.0
        val dLng = (m.lng - my.second) * 111320.0 * Math.cos(Math.toRadians(my.first))
        Math.sqrt(dLat * dLat + dLng * dLng) <= 5000.0
    }
    val editing = editingId?.let { id -> markers.firstOrNull { it.id == id } }
    // 编辑表单（内联渲染）：点击条目行时在该条目正下方展开（原列表末尾全局表单退役）。
    val editForm: @Composable () -> Unit = {
        Text(
            "编辑标记",
            style = AppType.titleSmall,
            color = AppPalette.onSurface,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("标记名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // 类别五选一（FilterChip，契约禁默认兜底——未选中即未提交）。
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            for ((key, cn) in MARKER_CATEGORY_LABELS) {
                FilterChip(selected = category == key, onClick = { category = key }, label = { Text(cn, style = AppType.micro) })
            }
        }
        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text("备注（可选）") },
            modifier = Modifier.fillMaxWidth(),
        )
        // 分组选择：既有分组 chips + 新建分组入口。
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(selected = groupId == null, onClick = { groupId = null }, label = { Text("未分组", style = AppType.micro) })
            for (g in groups) {
                FilterChip(selected = groupId == g.id, onClick = { groupId = g.id }, label = { Text(g.name, style = AppType.micro) })
            }
            FilterChip(selected = showNewGroup, onClick = { showNewGroup = true }, label = { Text("+ 新建分组", style = AppType.micro) })
        }
        if (showNewGroup) {
            OutlinedTextField(
                value = newGroupNameText,
                onValueChange = { newGroupNameText = it },
                label = { Text("新分组名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val currentError = error
        if (currentError != null) Text(currentError, style = AppType.compact, color = AppPalette.danger)
        Button(onClick = {
            if (showNewGroup) {
                val trimmed = newGroupNameText.trim()
                if (trimmed.isEmpty()) {
                    error = "新分组名不能为空"
                    return@Button
                }
                val r = onGroupAdd(trimmed)
                if (r.ok) {
                    groupId = r.groups.lastOrNull { it.name == trimmed }?.id
                    showNewGroup = false
                    newGroupNameText = ""
                    error = null
                } else {
                    error = "${r.errorCode}：${r.message}"
                }
                return@Button
            }
            val latValue = editing?.lat ?: draft?.lat ?: lat.toDoubleOrNull()
            val lngValue = editing?.lng ?: draft?.lng ?: lng.toDoubleOrNull()
            if (latValue == null || lngValue == null) {
                error = "还没有标记点：点地图选点，或从搜索结果转入"
                return@Button
            }
            if (name.isBlank()) {
                error = "标记名称不能为空"
                return@Button
            }
            val result = if (editing != null) {
                onUpdate(
                    editing.id,
                    mapOf("name" to name, "category" to category, "note" to note.ifBlank { null }, "groupId" to groupId),
                )
            } else {
                onAdd(name.trim(), latValue, lngValue, category, groupId, note.ifBlank { null }, dedupPending)
            }
            if (result.ok) {
                // 成功：清表单/草稿/去重待确认态。
                name = ""; note = ""; groupId = null; error = null
                dedupPending = false
                if (editingId != null) editingId = null
            } else if (result.errorCode == "MARKER_DUPLICATE_HINT") {
                // 50m 同名/10m 同点：给「仍要创建」出口，不静默合并不静默拒绝。
                dedupPending = true
                error = "${result.message}（确认去重后可仍要创建）"
            } else {
                error = "${result.errorCode}：${result.message}"
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Text("保存修改")
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
        Text("标记（${markers.size}）", style = AppType.titleSmall, color = AppPalette.onSurface)
        // 面板过滤（geo S1 §4.1）：关键词 + 可选 5km 附近（有定位才显示 chip）。
        OutlinedTextField(
            value = filterText,
            onValueChange = { filterText = it },
            placeholder = { Text("过滤标记（标题/备注）", style = AppType.compact, color = AppPalette.textMuted) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = AppPalette.textMuted, modifier = Modifier.size(AppDimens.space20)) },
            singleLine = true,
            textStyle = AppType.compact.copy(color = AppPalette.onSurface),
            modifier = Modifier.fillMaxWidth(),
        )
        if (myLocation != null) {
            FilterChip(
                selected = nearOnly,
                onClick = { nearOnly = !nearOnly },
                label = { Text("5km 内", style = AppType.micro) },
            )
        }
        MarkerVisibilityRow(
            "分组", groups.map { it.id to it.name }, hiddenGroups, onToggleGroup,
            solo = soloGroupId, onSolo = onSoloGroup,
        )
        MarkerVisibilityRow("类别", MARKER_CATEGORY_LABELS, hiddenCategories, onToggleCategory)
        AppDivider()

        if (visible.isEmpty() && (filterText.isNotBlank() || nearOnly || soloCategoryId != null)) {
            // 空态克制（§4.5）：直白文案 + 一键清筛选，不放占半屏插画。
            Text(
                "当前筛选没有匹配的标记",
                style = AppType.compact,
                color = AppPalette.textMuted,
                modifier = Modifier.padding(vertical = AppDimens.space4),
            )
            TextButton(onClick = {
                filterText = ""
                nearOnly = false
            }) { Text("清除筛选", color = AppPalette.l1Info) }
            TextButton(onClick = { onSoloCategory?.invoke(null) }) { Text("显示全部类别", color = AppPalette.l1Info) }
        } else if (visible.isEmpty()) {
            EmptyState("暂无标记", "长按地图选点，或在搜索结果里存为标记")
        } else {
            // 类别文件夹化（用户裁决）：按类别分节渲染——节头 = 文件夹（点击折叠/展开），节内标记满滑删除。
            for ((catKey, catLabel) in MARKER_CATEGORY_LABELS) {
                val section = visible.filter { it.category.name == catKey }
                if (section.isEmpty()) continue
                val expandedCat = catKey in expandedCategories
                val isSolo = onSoloCategory != null && soloCategoryId == catKey
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    // 选中态强反馈（2026-12-24 用户反馈：区别不明显）：solo = 高亮底色块，
                    // 未选中 = 素面，一眼可辨。
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isSolo) {
                                Modifier.background(
                                    AppPalette.surfaceRaised.copy(alpha = 0.72f),
                                    RoundedCornerShape(AppDimens.space8),
                                )
                            } else Modifier
                        )
                        // 点击节头 = 类别 solo（只看该类别，再点取消）；折叠/展开走尾部箭头。
                        .clickable { onSoloCategory?.invoke(if (isSolo) null else catKey) }
                        .padding(horizontal = AppDimens.space4, vertical = AppDimens.space4),
                ) {
                    Icon(
                        if (isSolo || expandedCat) Icons.Filled.FolderOpen else Icons.Filled.Folder,
                        contentDescription = null,
                        tint = if (isSolo) AppPalette.l1Info else AppPalette.textMuted,
                        modifier = Modifier.size(AppDimens.space20),
                    )
                    Text(
                        "$catLabel（${section.size}）",
                        style = AppType.listItem,
                        color = if (isSolo) AppPalette.l1Info else AppPalette.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = AppDimens.space8),
                    )
                    if (isSolo) {
                        Text(
                            "仅看",
                            style = AppType.micro,
                            color = AppPalette.l1Info,
                            modifier = Modifier.padding(end = AppDimens.space4),
                        )
                    }
                    Icon(
                        if (expandedCat) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (expandedCat) "收起" else "展开",
                        tint = AppPalette.textMuted,
                        modifier = Modifier
                            .size(AppDimens.space20)
                            .clickable {
                                expandedCategories = if (expandedCat) expandedCategories - catKey else expandedCategories + catKey
                            },
                    )
                }
                if (expandedCat) {
                    for (marker in section) {
                        val group = groups.firstOrNull { it.id == marker.groupId }
                        // 满滑即删壳（用户裁决：手势代替按钮）：右滑到底直接删（0.6 预警/0.75 武装触觉），
                        // 点击行 = 查看并编辑（行内「编辑/删除」按钮退役）。
                        CollapsibleBlockShell(
                            expanded = false,
                            onToggle = {},
                            onDelete = {
                                val r = onDelete(marker.id)
                                if (r.ok && editingId == marker.id) editingId = null
                            },
                            header = {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            editingId = marker.id
                                            name = marker.name
                                            category = marker.category.name
                                            note = marker.note.orEmpty()
                                            groupId = marker.groupId
                                            dedupPending = false
                                        }
                                        .padding(vertical = AppDimens.space4),
                                ) {
                                    Text(
                                        "${marker.name}（${MARKER_CATEGORY_LABELS.first { it.first == marker.category.name }.second}）" +
                                            (marker.rating?.let { "  ★$it" } ?: ""),
                                        style = AppType.listItem,
                                        color = AppPalette.onSurface,
                                    )
                                    group?.let { Text("分组：${it.name}", style = AppType.micro, color = AppPalette.textMuted) }
                                }
                            },
                        )
                        // 编辑表单内联：在编辑中条目正下方展开。
                        if (editingId == marker.id) editForm()
                        AppDivider()
                    }
                }
            }
        }
    }
}

private fun FavoritePlaceView.toPlaceView(): PlaceView = PlaceView(
    name = name,
    lat = lat,
    lng = lng,
    address = address,
)

/** 建标弹框（trip-plan §5 弹框化裁决）：落点就地录入——坐标与录入同容器，数据源头回归地图本体。
 *  表单逻辑与 GeoMarkerCard 同源（50m 去重提示内嵌 + force 重试）；保存经 dispatchUser（R1）。 */
@Composable
fun MarkerEntryDialog(
    draft: PlaceView,
    groups: List<com.goodhub.goodtools.core.service.MarkerGroup>,
    onDismiss: () -> Unit,
    onAdd: (name: String, lat: Double, lng: Double, category: String, note: String?, groupId: String?, force: Boolean) -> MarkerWriteResult,
) {
    var name by remember { mutableStateOf(draft.name) }
    var category by remember { mutableStateOf("OTHER") }
    var note by remember { mutableStateOf("") }
    var groupId by remember { mutableStateOf<String?>(null) }
    var dedupPending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
            modifier = Modifier
                .background(AppPalette.surface, RoundedCornerShape(AppDimens.space20))
                .padding(AppDimens.space16),
        ) {
            Text("新建标记", style = AppType.titleSmall, color = AppPalette.onSurface)
            Text(
                "落点：${"%.6f".format(draft.lat)}, ${"%.6f".format(draft.lng)}（GCJ-02）",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("标记名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                for ((key, cn) in MARKER_CATEGORY_LABELS) {
                    FilterChip(selected = category == key, onClick = { category = key }, label = { Text(cn, style = AppType.micro) })
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选）") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                FilterChip(selected = groupId == null, onClick = { groupId = null }, label = { Text("未分组", style = AppType.micro) })
                for (g in groups) {
                    FilterChip(selected = groupId == g.id, onClick = { groupId = g.id }, label = { Text(g.name, style = AppType.micro) })
                }
            }
            val currentError = error
            if (currentError != null) Text(currentError, style = AppType.compact, color = AppPalette.danger)
            Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
                Button(
                    onClick = {
                        if (name.trim().isEmpty()) {
                            error = "标记名称不能为空"
                            return@Button
                        }
                        val r = onAdd(name.trim(), draft.lat, draft.lng, category, note.ifBlank { null }, groupId, dedupPending)
                        if (r.ok) {
                            onDismiss()
                        } else if (r.errorCode == "MARKER_DUPLICATE_HINT") {
                            // 去重内嵌：提示 + 「仍要创建」（force 重试），不静默合并不静默拒绝。
                            dedupPending = true
                            error = "${r.message}（可仍要创建）"
                        } else {
                            error = "${r.errorCode}：${r.message}"
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (dedupPending) "仍要创建" else "保存标记")
                }
            }
        }
    }
}

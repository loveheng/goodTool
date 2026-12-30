// 全 app 共用组件：细边框卡 / 遥测轨 / 空态 / 错误行 / 引导卡 / 就绪药丸 / 页头。
// 对齐 lib/ui/components/app_components.dart 与 readiness_components.dart 的视觉契约。
package com.goodhub.goodtools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.graphicsLayer
import com.goodhub.goodtools.ui.primitives.PanelSurface
import com.goodhub.goodtools.ui.primitives.SheetHandle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 外壳导航能力（等价 Flutter 的 ShellNav InheritedWidget）。
 *  2026-11-14 经典化：抽屉退役，Tab 切换收归底部 NavigationBar，本类只剩跨页跳转与返回。 */
data class ShellNavActions(
    val openSettings: () -> Unit,
    val openDomain: (String) -> Unit,
    val back: () -> Unit,
)

val LocalShellNav = staticCompositionLocalOf<ShellNavActions> {
    error("ShellNavActions 未提供：页面必须挂在 AppShell 内")
}

enum class Readiness { Ready, Missing, Denied }

/** 页头：（子页）返回 + 标题 + 副标题 + 右侧动作。
 *  ☰ 抽屉入口已随底 Tab 导航退役（2026-11-14 经典化裁决）；showMenu 参数保留兼容旧调用点，不再渲染。 */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showBack: Boolean = false,
    /** 已废弃：底 Tab 导航后无抽屉入口，保留参数仅为旧调用点兼容。 */
    showMenu: Boolean = true,
    /** 月标题跨半页换字时做克制同向淡入滑移（对齐日历外壳 2026-10-27 打磨口径）。 */
    animatedTitle: Boolean = false,
    /**
     * 分段标题槽（苹果日历口径，2026-11-12 手测反馈）：非空时替代整串 title 动画，
     * 由调用方拆段自绘（如 年/月 分离）——不变的分段不重放动画，只动变化的段。
     */
    titleContent: (@Composable RowScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val nav = LocalShellNav.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = AppDimens.minTouchTarget),
    ) {
        if (showBack) {
            IconButton(onClick = nav.back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = AppPalette.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f)) {
            when {
                titleContent != null -> Row { titleContent() }
                animatedTitle -> {
                var prevTitle by remember { mutableStateOf(title) }
                val slide = remember { Animatable(0f) }
                LaunchedEffect(title) {
                    if (title != prevTitle) {
                        // 克制同向淡入滑移（幅 ~12px + 淡入，对齐 2026-10-27 打磨口径）。
                        slide.snapTo(12f)
                        slide.animateTo(0f, tween(120, easing = EaseOut))
                        prevTitle = title
                    }
                }
                Crossfade(
                    targetState = title,
                    modifier = Modifier.fillMaxWidth().graphicsLayer { translationX = slide.value },
                    label = "pageHeaderTitle",
                    animationSpec = tween(120),
                ) { t ->
                    Text(
                        t,
                        style = AppType.titleMedium,
                        color = AppPalette.onSurface,
                    )
                }
            }
            else -> Text(title, style = AppType.titleMedium, color = AppPalette.onSurface)
            }
            if (subtitle != null) {
                Text(subtitle, style = AppType.micro, color = AppPalette.textMuted)
            }
        }
        actions()
    }
}

/** 卡片基座：surfaceRaised 底 + 1dp hairline 细边 + 10dp 圆角 + 16dp 内边距。
 *  title 可空：无标题时省去标题行与间距（弹出层内卡片直接呈现内容）。 */
@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(AppPalette.surfaceRaised, RoundedCornerShape(AppDimens.radiusMd))
            .border(AppDimens.borderWidth, AppPalette.hairline, RoundedCornerShape(AppDimens.radiusMd))
            .padding(AppDimens.space16),
    ) {
        if (title != null || trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (title != null) {
                    Text(title, style = AppType.titleMedium, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (trailing != null) trailing()
            }
            Spacer(Modifier.height(AppDimens.space12))
        }
        content()
    }
}

/** 遥测轨：等宽字 + codeBg 微深底 + 4dp 圆角；数值/端口/坐标/时间戳一律走此件。 */
@Composable
fun TelemetryText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = AppPalette.onSurfaceVariant,
) {
    Box(
        modifier = modifier
            .background(AppPalette.codeBg, RoundedCornerShape(AppDimens.radiusBadge))
            .padding(horizontal = AppDimens.space8, vertical = AppDimens.space4),
    ) {
        Text(text, style = AppType.telemetry, color = color)
    }
}

/** 空态：居中人话 + 微标注，限宽 560dp；可选动作按钮给可操作出口（文案级引导 ≠ 操作级出口）。 */
@Composable
fun EmptyState(
    message: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxWidth().heightIn(min = AppDimens.emptyStateMinHeight),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = AppDimens.emptyStateMaxWidth),
        ) {
            Text(message, style = AppType.body, color = AppPalette.onSurfaceVariant, textAlign = TextAlign.Center)
            if (detail != null) {
                Text(detail, style = AppType.micro, color = AppPalette.textMuted, textAlign = TextAlign.Center)
            }
            if (actionLabel != null && onAction != null) {
                Button(onClick = onAction, modifier = Modifier.padding(top = AppDimens.space8)) {
                    Text(actionLabel)
                }
            }
        }
    }
}

/** 错误行：机器码 + 人话（danger 色与文字双通道），可选自愈建议与可选动作入口（如「去设置」）。 */
@Composable
fun ErrorLine(
    code: String,
    message: String?,
    suggestion: String? = null,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text("$code：${message ?: "未知错误"}", style = AppType.compact, color = AppPalette.danger)
        if (suggestion != null) {
            Text(suggestion, style = AppType.micro, color = AppPalette.textMuted)
        }
        if (actionLabel != null && onAction != null) {
            Text(
                "→ $actionLabel",
                style = AppType.compact,
                color = AppPalette.l1Info,
                modifier = Modifier
                    .padding(top = AppDimens.space4)
                    .clickable(onClick = onAction),
            )
        }
    }
}

/** 引导卡：L2 警示底 + 边框 + 可操作按钮（缺 Key / 缺权限）。 */
@Composable
fun GuidanceCard(
    message: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    actionLabel: String = "去设置",
) {
    val tint = AppPalette.l2Warn
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = 0.12f), RoundedCornerShape(AppDimens.radiusMd))
            .border(AppDimens.borderWidth, tint, RoundedCornerShape(AppDimens.radiusMd))
            .padding(AppDimens.space16),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        Text(message, style = AppType.compact, color = tint)
        if (detail != null) Text(detail, style = AppType.micro, color = AppPalette.textMuted)
        Button(onClick = onAction) { Text(actionLabel) }
    }
}

/** 状态点：色相 + 形状双通道（圆=就绪 / 方=缺失 / 三角=被拒）。 */
@Composable
fun StatusDot(state: Readiness, modifier: Modifier = Modifier) {
    val (shape, color) = when (state) {
        Readiness.Ready -> "●" to AppPalette.l1Ok
        Readiness.Missing -> "■" to AppPalette.terminalMuted
        Readiness.Denied -> "▲" to AppPalette.danger
    }
    // 形状本身是第二通道，状态文字由 ReadinessPill 显式给出（无障碍不降级）。
    Text(
        shape,
        color = color,
        fontSize = AppType.statusDotFontSize,
        modifier = modifier.sizeIn(minWidth = AppDimens.statusDotSize, minHeight = AppDimens.statusDotSize),
        textAlign = TextAlign.Center,
    )
}

/** 就绪药丸：状态点 + 域名 + 状态文字（不依赖颜色单通道）。 */
@Composable
fun ReadinessPill(label: String, state: Readiness, modifier: Modifier = Modifier) {
    val text = when (state) {
        Readiness.Ready -> "就绪"
        Readiness.Missing -> "未就绪"
        Readiness.Denied -> "被拒"
    }
    val color = when (state) {
        Readiness.Ready -> AppPalette.l1Ok
        Readiness.Missing -> AppPalette.terminalMuted
        Readiness.Denied -> AppPalette.danger
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
        modifier = modifier
            .border(AppDimens.borderWidth, AppPalette.hairline, RoundedCornerShape(AppDimens.radiusBadge))
            .padding(horizontal = AppDimens.space8, vertical = AppDimens.space4),
    ) {
        StatusDot(state)
        Text(label, style = AppType.compact, color = AppPalette.onSurface)
        Text(text, style = AppType.compact, color = color)
    }
}

/** 页内反馈条：成功 L1 / 失败 danger 各 12% 底。 */
@Composable
fun FeedbackBanner(text: String, ok: Boolean, modifier: Modifier = Modifier) {
    val tint = if (ok) AppPalette.l1Ok else AppPalette.danger
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = 0.12f), RoundedCornerShape(AppDimens.radiusMd))
            .border(AppDimens.borderWidth, tint, RoundedCornerShape(AppDimens.radiusMd))
            .padding(AppDimens.space12),
    ) {
        Text(text, style = AppType.compact, color = tint)
    }
}

/**
 * 删除撤销横幅（2026-11-15 满滑即删裁决配套）：消息 + 撤销钮，5 秒自动消失（onTimeout）。
 * 各滑删调用域接自己的快照恢复；onUndo 内须自清状态（横幅消失）。
 */
@Composable
fun UndoNoticeBar(message: String, onUndo: () -> Unit, onTimeout: () -> Unit, modifier: Modifier = Modifier) {
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(message) {
        delay(5000)
        leaving = true
        delay(260)
        onTimeout()
    }
    // P3 动效补课：入场展开+淡入、退场收合+淡出（状态突变→连续过渡）。
    AnimatedVisibility(
        visible = !leaving,
        enter = expandVertically(animationSpec = tween(220)) + fadeIn(tween(220)),
        exit = shrinkVertically(tween(220)) + fadeOut(tween(220)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .fillMaxWidth()
                .background(AppPalette.l1Info.copy(alpha = 0.12f), RoundedCornerShape(AppDimens.radiusMd))
                .border(AppDimens.borderWidth, AppPalette.l1Info, RoundedCornerShape(AppDimens.radiusMd))
                .padding(horizontal = AppDimens.space12, vertical = AppDimens.space8),
        ) {
            Text(message, style = AppType.compact, color = AppPalette.l1Info, modifier = Modifier.weight(1f))
            TextButton(onClick = onUndo) { Text("撤销", color = AppPalette.l1Info) }
        }
    }
}

/** 加载行：小进度圈 + 微标注，禁高亮扫光。 */
@Composable
fun LoadingLine(text: String = "读取中…", modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
        modifier = modifier.fillMaxWidth().padding(vertical = AppDimens.space8),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(AppDimens.iconSizeSmall),
            strokeWidth = AppDimens.space2,
            color = AppPalette.l1Info,
        )
        Text(text, style = AppType.micro, color = AppPalette.textMuted)
    }
}

/** 1dp hairline 分隔。 */
@Composable
fun AppDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(AppDimens.borderWidthThin)
            .background(AppPalette.hairline),
    )
}

/** 可点击行的 ≥44dp 热区补足（视觉不变）。 */
fun Modifier.tappable(onClick: () -> Unit): Modifier = this
    .heightIn(min = AppDimens.minTouchTarget)
    .clickable(onClick = onClick)

/** 减速缓动（对齐 ui-design.md「禁 Spring，用 Decelerate/Ease-Out」）。 */
private val EaseOut = CubicBezierEasing(0f, 0f, 0.2f, 1f)

/**
 * 底部抽屉面板：可拖拽把手在折叠 / 展开两档间 snap（180ms easeOut 非 Spring），点把手切换；
 * 内容区纵向滚动。对齐 geo / weather / calendar 三页 DraggableScrollableSheet 口径（把手 + snap 档位）。
 */
@Composable
fun BottomSheetPanel(
    modifier: Modifier = Modifier,
    collapsedHeight: Dp = AppDimens.space140,
    expandedHeight: Dp = AppDimens.space380,
    requestedExpanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    // 隐藏档（四态，2026-11-14 地图全屏裁决 + 2026-11-15 全屏档扩展）：默认关（向后兼容）；
    // anim 域 -1..2：-1=隐藏(0高)/0=折叠/1=展开/2=全屏（supportsFull 且 fullHeightPx>0 时）。
    supportsHidden: Boolean = false,
    requestedHidden: Boolean? = null,
    onHiddenChange: ((Boolean) -> Unit)? = null,
    // 全屏档（2026-11-15 功能区全屏裁决）：fullHeightPx = 父容器高 - 状态栏高（面板顶停状态栏之下）。
    supportsFull: Boolean = false,
    fullHeightPx: Float = 0f,
    requestedFull: Boolean? = null,
    onFullChange: ((Boolean) -> Unit)? = null,
    // null = 无把手模式（如天气搜索框直贴面板顶，靠字段聚焦升档而非把手拖拽）。
    handleContent: (@Composable () -> Unit)? = { SheetHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val collapsedPx = with(density) { collapsedHeight.toPx() }
    val expandedPx = with(density) { expandedHeight.toPx() }
    val fullAllowed = supportsFull && fullHeightPx > expandedPx
    val fullPx = if (fullAllowed) fullHeightPx else expandedPx
    val maxV = if (fullAllowed) 2f else 1f
    val range = (expandedPx - collapsedPx).coerceAtLeast(1f)
    // 四态单一事实源（2026-11-15）：隐藏(-1f)/超折叠(0f)/展开(1f)/全屏(2f) 由父侧三个
    // 状态合并出的唯一目标驱动，优先级 隐藏 > 全屏 > 展开（双效应竞态修复见 11-15 记录）。
    fun targetFor(h: Boolean?, e: Boolean?, f: Boolean?): Float = when {
        supportsHidden && h == true -> -1f
        fullAllowed && f == true -> 2f
        e == true -> 1f
        else -> 0f
    }
    val heightAnim = remember { Animatable(targetFor(requestedHidden, requestedExpanded, requestedFull)) }
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(requestedExpanded == true || requestedFull == true) }
    var hidden by remember { mutableStateOf(supportsHidden && requestedHidden == true) }
    var full by remember { mutableStateOf(fullAllowed && requestedFull == true) }

    // 收口到档位：动画 + 三回调一次对齐（拖拽松手/把手点按/程序化三入口共用，防失步）。
    suspend fun settleTo(target: Float) {
        if (heightAnim.targetValue != target) {
            val nowHidden = target < 0f
            if (nowHidden != hidden) {
                hidden = nowHidden
                onHiddenChange?.invoke(nowHidden)
            }
            if (fullAllowed) {
                val nowFull = target > 1.5f
                if (nowFull != full) {
                    full = nowFull
                    onFullChange?.invoke(nowFull)
                }
            }
            val nowExpanded = target >= 0.5f
            if (nowExpanded != expanded) {
                expanded = nowExpanded
                onExpandedChange?.invoke(nowExpanded)
            }
        }
        heightAnim.animateTo(target, tween(180, easing = EaseOut))
    }

    LaunchedEffect(requestedHidden, requestedExpanded, requestedFull) {
        settleTo(targetFor(requestedHidden, requestedExpanded, requestedFull))
    }

    // P2 nestedScroll 桥接（2026-11-15 去把手裁决配套）：内容列表滚到边界后面板接管——
    // 列表顶部继续下滑 = 面板降档，滚到底继续上滑 = 面板升档（Google Maps 模型）；
    // 抬手按当前位置吸最近档（velocity 传递留待）。
    val nestedConnection = remember(fullAllowed, range) {
        object : NestedScrollConnection {
            // 桥接一律在档位分数域（0=超折叠/1=展开/2=全屏）运算：px 增量经 range 归一，
            // 严禁与 collapsedPx/expandedPx 像素常量直接比较（首版单位错配真机实锤）。
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // pre-scroll 不吞手势：内容区下滑要优先滚卡片（收藏表单等可溢出内容），
                // 降档只在 post-scroll（列表到顶后剩余下滑）发生——否则卡片永远滚不动。
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                val maxF = if (fullAllowed) 2f else 1f
                if (dy > 0f && heightAnim.value > 0f) {
                    // 手指下移且列表已在顶部：面板降档（列表不动，剩余下滑给面板）。
                    val consumedPx = minOf(dy, heightAnim.value * range)
                    scope.launch { heightAnim.snapTo(heightAnim.value - consumedPx / range) }
                    return Offset(0f, consumedPx)
                }
                if (dy < 0f && heightAnim.value < maxF) {
                    // 手指上移且列表已滚到底：面板升档。
                    val consumedPx = minOf(-dy, (maxF - heightAnim.value) * range)
                    scope.launch { heightAnim.snapTo(heightAnim.value + consumedPx / range) }
                    return Offset(0f, -consumedPx)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(velocity: Velocity): Velocity {
                // 抬手吸最近档（分数域 0/1/2；隐藏不经 nested 域）。
                val targets = buildList {
                    add(0f)
                    add(1f)
                    if (fullAllowed) add(2f)
                }
                val nearest = targets.minByOrNull { kotlin.math.abs(it - heightAnim.value) } ?: return Velocity.Zero
                settleTo(nearest)
                return Velocity.Zero
            }
        }
    }

    // 四域高度：负域 -1..0 收起至 0（隐藏）；0..1 超折叠→展开；1..2 展开→全屏。
    val currentPx = when {
        heightAnim.value < 0f -> lerp(0f, collapsedPx, heightAnim.value + 1f)
        heightAnim.value <= 1f -> lerp(collapsedPx, expandedPx, heightAnim.value)
        else -> lerp(expandedPx, fullPx, heightAnim.value - 1f)
    }
    // L3 原语：面板外壳统一圆角/阴影，避免各页各写一份 Surface 参数。
    PanelSurface(
        modifier = modifier
            .fillMaxWidth()
            .nestedScroll(nestedConnection)
            .height(with(density) { currentPx.toDp() }),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                // 全屏档：内容自理状态栏让位（面板本体贴屏顶，状态栏图标浮于面板面之上）。
                .then(if (full) Modifier.statusBarsPadding() else Modifier),
        ) {
            if (handleContent != null) Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppDimens.space28)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            // 向下拖（delta>0）降档、向上拖（delta<0）升档；
                            // 域 -1..maxV：下探至隐藏（supportsHidden）、上探至全屏（fullAllowed）。
                            val newFrac = (heightAnim.value - delta / range)
                                .coerceIn(if (supportsHidden) -1f else 0f, maxV)
                            scope.launch { heightAnim.snapTo(newFrac) }
                        },
                        onDragStopped = {
                            val v = heightAnim.value
                            // 四档阈值：>1.5 全屏（fullAllowed）；>0.5 展开；>-0.5 超折叠；否则隐藏。
                            val target = when {
                                fullAllowed && v > 1.5f -> 2f
                                v > 0.5f -> 1f
                                v > -0.5f -> 0f
                                supportsHidden -> -1f
                                else -> 0f
                            }
                            scope.launch { settleTo(target) }
                        },
                    )
                    .semantics {
                        // 读屏感知面板档位：四档状态描述 + 点按标签（§6 双通道纪律）。
                        stateDescription = when {
                            hidden -> "已隐藏"
                            full -> "已全屏"
                            expanded -> "已展开"
                            else -> "已折叠"
                        }
                    }
                    .clickable(
                        // 把手循环：超折叠→展开→全屏→超折叠（全屏下快退超折叠，高德口径）。
                        onClickLabel = when {
                            full -> "退出全屏"
                            expanded && fullAllowed -> "放大到全屏"
                            expanded -> "收起面板"
                            else -> "展开面板"
                        },
                        role = androidx.compose.ui.semantics.Role.Button,
                    ) {
                        val target = when {
                            full -> 0f
                            expanded && fullAllowed -> 2f
                            else -> if (expanded) 0f else 1f
                        }
                        scope.launch { settleTo(target) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                handleContent()
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // 超折叠档禁滚（2026-11-15 用户报假可供性）：细栏唯一交互=点，
                    // 滑动不再被 16dp 微滚余量消费；展开/全屏档照常滚动（长列表视口）。
                    .verticalScroll(rememberScrollState(), enabled = expanded)
                    .padding(
                        horizontal = AppDimens.space16,
                        // 超折叠垂直 padding 归零：字段 56dp 贴满细栏，消掉微滚余量
                        //（space0 token，非裸 dp）。
                        vertical = if (expanded) AppDimens.space8 else AppDimens.space0,
                    ),
            ) {
                content()
            }
        }
    }
}



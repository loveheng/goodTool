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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import kotlinx.coroutines.launch

/** 外壳导航能力（等价 Flutter 的 ShellNav InheritedWidget）。 */
data class ShellNavActions(
    val openDrawer: () -> Unit,
    val openSettings: () -> Unit,
    val openDomain: (String) -> Unit,
    val back: () -> Unit,
)

val LocalShellNav = staticCompositionLocalOf<ShellNavActions> {
    error("ShellNavActions 未提供：页面必须挂在 AppShell 内")
}

enum class Readiness { Ready, Missing, Denied }

/** 页头：☰ 抽屉入口 + （子页）返回 + 标题 + 副标题 + 右侧动作。 */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showBack: Boolean = false,
    /** 子页面旧版无 ☰（仅返回）；Tab 页才渲染抽屉入口。 */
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
        if (showMenu) {
            IconButton(onClick = nav.openDrawer) {
                Icon(Icons.Filled.Menu, contentDescription = "导航", tint = AppPalette.onSurfaceVariant)
            }
        }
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

/** 错误行：机器码 + 人话（danger 色与文字双通道），可选自愈建议。 */
@Composable
fun ErrorLine(code: String, message: String?, suggestion: String? = null, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text("$code：${message ?: "未知错误"}", style = AppType.compact, color = AppPalette.danger)
        if (suggestion != null) {
            Text(suggestion, style = AppType.micro, color = AppPalette.textMuted)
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
            .padding(AppDimens.space12),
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
    // null = 无把手模式（如天气搜索框直贴面板顶，靠字段聚焦升档而非把手拖拽）。
    handleContent: (@Composable () -> Unit)? = { SheetHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val collapsedPx = with(density) { collapsedHeight.toPx() }
    val expandedPx = with(density) { expandedHeight.toPx() }
    val range = (expandedPx - collapsedPx).coerceAtLeast(1f)
    val heightAnim = remember { Animatable(if (requestedExpanded == true) 1f else 0f) }
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(requestedExpanded == true) }

    LaunchedEffect(requestedExpanded) {
        if (requestedExpanded == null) return@LaunchedEffect
        val target = if (requestedExpanded) 1f else 0f
        if (heightAnim.targetValue != target) {
            expanded = requestedExpanded
            onExpandedChange?.invoke(requestedExpanded)
            heightAnim.animateTo(target, tween(180, easing = EaseOut))
        }
    }

    val currentPx = lerp(collapsedPx, expandedPx, heightAnim.value)
    // L3 原语：面板外壳统一圆角/阴影，避免各页各写一份 Surface 参数。
    PanelSurface(
        modifier = modifier
            .fillMaxWidth()
            .height(with(density) { currentPx.toDp() }),
    ) {
        Column(Modifier.fillMaxSize()) {
            if (handleContent != null) Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppDimens.space28)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            // 向下拖（delta>0）收起、向上拖（delta<0）展开。
                            val newFrac = (heightAnim.value - delta / range).coerceIn(0f, 1f)
                            scope.launch { heightAnim.snapTo(newFrac) }
                        },
                        onDragStopped = {
                            val target = if (heightAnim.value > 0.5f) 1f else 0f
                            expanded = target > 0.5f
                            onExpandedChange?.invoke(expanded)
                            scope.launch { heightAnim.animateTo(target, tween(180, easing = EaseOut)) }
                        },
                    )
                    .semantics {
                        // 读屏感知面板档位：展开/折叠状态描述 + 点按标签（§6 双通道纪律）。
                        stateDescription = if (expanded) "已展开" else "已折叠"
                    }
                    .clickable(
                        onClickLabel = if (expanded) "收起面板" else "展开面板",
                        role = androidx.compose.ui.semantics.Role.Button,
                    ) {
                        val target = if (expanded) 0f else 1f
                        expanded = !expanded
                        onExpandedChange?.invoke(expanded)
                        scope.launch { heightAnim.animateTo(target, tween(180, easing = EaseOut)) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                handleContent()
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AppDimens.space16, vertical = AppDimens.space8),
            ) {
                content()
            }
        }
    }
}



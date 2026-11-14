// 设计系统 L3 原语组件层（S2-3）：L1 令牌 AppTheme → L2 主题 GoodToolsTheme → L3 原语 → 页面。
// 收录跨页重复手搓的最小可复用件；只吃令牌，禁裸 dp/sp（K2），禁持业务状态（状态归 ViewModel）。
package com.goodhub.goodtools.ui.primitives

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import com.goodhub.goodtools.AppDimens
import com.goodhub.goodtools.AppPalette
import kotlin.math.roundToInt

private val EaseOut = CubicBezierEasing(0f, 0f, 0.2f, 1f)

/**
 * 抽屉把手条（折叠/展开面板顶部的短横条）。
 * 对齐 AppComponents.BottomSheetPanel 与日历当日面板，消除两处重复的 Box 手搓。
 */
@Composable
fun SheetHandle(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(width = AppDimens.sheetHandleWidth, height = AppDimens.sheetHandleHeight)
            .background(
                AppPalette.textMuted.copy(alpha = 0.5f),
                RoundedCornerShape(AppDimens.sheetHandleRadius),
            ),
    )
}

/** 抽屉/浮层面板外壳：统一圆角、发丝描边、抬高阴影。 */
@Composable
fun PanelSurface(
    modifier: Modifier = Modifier,
    color: Color = AppPalette.surface,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(
            topStart = AppDimens.sheetCornerRadius,
            topEnd = AppDimens.sheetCornerRadius,
        ),
        color = color,
        shadowElevation = AppDimens.sheetElevation,
        tonalElevation = AppDimens.space0,
        content = content,
    )
}

/** 地图悬浮圆形图标按钮（定位/指北/缩放共用）。 */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    tint: Color = AppPalette.onSurface,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(AppDimens.roundButtonSize)
            // 细阴影抬离底图：深灰圆钮压在同色系瓦片上无层级感（地图浮钮场景）。
            .shadow(AppDimens.space4, CircleShape)
            .background(AppPalette.surfaceRaised.copy(alpha = 0.9f), CircleShape)
            .border(AppDimens.borderWidth, AppPalette.hairline, CircleShape),
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(AppDimens.roundButtonSize)) {
            Icon(
                icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(AppDimens.iconSizeLarge),
            )
        }
    }
}

/**
 * 折叠区块壳（2026-11-14 经典化裁决，计算器/天气城市卡共用容器原语）：
 * - 首行 header 两态共用（活组件槽：输入框等有状态件跨态不重建、焦点不丢）；
 * - 展开态在 header 下方追加 body + 底部 footer（结果行）；
 * - 折叠态支持左滑露删除钮 + 点删（两段确认，无撤销横幅）；展开态禁删（编辑中高危）；
 * - 展开状态驱动权归页面（聚焦/点击），壳不自持展开态，只做回弹与动画。
 */
@Composable
fun CollapsibleBlockShell(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** 两段删除回调：null = 本块不启用滑删。折叠态左滑过半露钮，点删除钮即删。 */
    onDelete: (() -> Unit)? = null,
    header: @Composable RowScope.() -> Unit,
    expandedBody: (@Composable ColumnScope.() -> Unit)? = null,
    expandedFooter: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val revealPx = with(density) { AppDimens.space72.toPx() }
    var offsetX by remember { mutableFloatStateOf(0f) }
    // 展开态禁删（编辑中），切回折叠也归位——删除手势只属于浏览态。
    LaunchedEffect(expanded) { if (expanded) offsetX = 0f }
    val swipeEnabled = onDelete != null && !expanded

    Box(modifier.fillMaxWidth()) {
        if (offsetX < -8f && onDelete != null) {
            // 删除露钮层（danger 底 + 右缘删除钮）：滑动本身是第一段，点钮是第二段。
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier
                    .matchParentSize()
                    .background(AppPalette.danger, RoundedCornerShape(AppDimens.radiusMd))
                    .clickable(onClickLabel = "删除") { onDelete() },
            ) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除",
                    tint = AppPalette.onStatus,
                    modifier = Modifier.padding(horizontal = AppDimens.space24),
                )
            }
        }
        Column(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .then(
                    if (swipeEnabled) {
                        Modifier.pointerInput(Unit) {
                            var lastDelta = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { lastDelta = 0f },
                                onHorizontalDrag = { _, delta ->
                                    lastDelta = delta
                                    offsetX = (offsetX + delta).coerceIn(-revealPx, 0f)
                                },
                                onDragEnd = {
                                    // 过半吸附露钮位，未过半弹回：露钮停留态即「第二段等待」。
                                    offsetX = if (offsetX <= -revealPx / 2f) -revealPx else 0f
                                    lastDelta = 0f
                                },
                                onDragCancel = { offsetX = 0f },
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .animateContentSize(tween(180, easing = EaseOut)),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                    .clickable(
                        onClickLabel = if (expanded) "收起" else "展开",
                        role = Role.Button,
                    ) {
                        if (offsetX < 0f) offsetX = 0f else onToggle()
                    },
            ) {
                header()
            }
            if (expanded) {
                expandedBody?.invoke(this)
                expandedFooter?.invoke(this)
            }
        }
    }
}

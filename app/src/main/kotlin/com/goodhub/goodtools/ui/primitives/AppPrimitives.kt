// 设计系统 L3 原语组件层（S2-3）：L1 令牌 AppTheme → L2 主题 GoodToolsTheme → L3 原语 → 页面。
// 收录跨页重复手搓的最小可复用件；只吃令牌，禁裸 dp/sp（K2），禁持业务状态（状态归 ViewModel）。
package com.goodhub.goodtools.ui.primitives

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.scale
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalFocusManager
import com.goodhub.goodtools.BottomSheetPanel
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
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
/**
 * 页面级 Back 收起展开块（2026-11-15 用户裁决）：任一能力页存在展开的折叠块时，
 * 返回手势优先收起（onCollapseAll）且消费事件不弹页；无展开块时放行 Back 弹回上一页。
 * 各页接自己的展开态计数（如天气页 expandedId 非空计 1）；新能力页凡用折叠壳必须接线。
 */
@Composable
fun BackCollapseExpandedBlocks(expandedCount: Int, onCollapseAll: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = expandedCount > 0) { onCollapseAll() }
}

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
    val scope = rememberCoroutineScope()
    var rowWidthPx by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val offsetX = remember { Animatable(0f) }
    // 展开态禁删（编辑中），切回折叠也归位——删除手势只属于浏览态。
    LaunchedEffect(expanded) { if (expanded) offsetX.snapTo(0f) }
    val swipeEnabled = onDelete != null && !expanded

    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidthPx = it.width.toFloat() },
    ) {
        if (offsetX.value < -8f && onDelete != null) {
            // 滑程反馈层（满滑即删 + P4 曲线化）：danger 自 0.25 行宽 smoothstep 渐显，
            // 图标 0.5 起渐入+缩放（连续函数，无离散突现）；纯反馈不可点。
            val progress = if (rowWidthPx > 0f) (-offsetX.value / rowWidthPx).coerceIn(0f, 1f) else 0f
            val tintT = ((progress - 0.25f) / 0.5f).coerceIn(0f, 1f)
            val tintAlpha = tintT * tintT * (3f - 2f * tintT)
            val iconT = ((progress - 0.5f) / 0.2f).coerceIn(0f, 1f)
            val iconAlpha = iconT * iconT * (3f - 2f * iconT)
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        AppPalette.danger.copy(alpha = tintAlpha),
                        RoundedCornerShape(AppDimens.radiusMd),
                    ),
            ) {
                if (iconAlpha > 0.02f) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "松手删除",
                        tint = AppPalette.onStatus.copy(alpha = iconAlpha),
                        modifier = Modifier
                            .padding(horizontal = AppDimens.space24)
                            .scale(0.7f + 0.3f * iconAlpha),
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .then(
                    if (swipeEnabled) {
                        Modifier.pointerInput(Unit) {
                            var armed = false
                            var warned = false
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    armed = false
                                    warned = false
                                },
                                onHorizontalDrag = { _, delta ->
                                    if (armed) return@detectHorizontalDragGestures
                                    val v = (offsetX.value + delta).coerceIn(-rowWidthPx, 0f)
                                    scope.launch { offsetX.snapTo(v) }
                                    // P2 阈值可感知：0.6 行宽预警轻震（快到了）→ 0.75 触发重震（删了）。
                                    if (!warned && rowWidthPx > 0f && v <= -rowWidthPx * 0.6f) {
                                        warned = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    if (!armed && rowWidthPx > 0f && v <= -rowWidthPx * 0.75f) {
                                        armed = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        // P1b 退场：行滑出全宽再 onDelete（列表收合由容器 animateContentSize 补）。
                                        scope.launch {
                                            offsetX.animateTo(
                                                -rowWidthPx,
                                                tween(200, easing = FastOutLinearInEasing),
                                            )
                                            onDelete()
                                            offsetX.snapTo(0f)
                                        }
                                    }
                                },
                                // P1a spring 回弹：未达阈松手带速度感弹回（瞬跳根治）。
                                onDragEnd = {
                                    if (!armed) {
                                        scope.launch {
                                            offsetX.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                            )
                                        }
                                    }
                                },
                                onDragCancel = {
                                    if (!armed) {
                                        scope.launch {
                                            offsetX.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                            )
                                        }
                                    }
                                },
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
                        if (offsetX.value < 0f) {
                            scope.launch {
                                offsetX.animateTo(
                                    0f,
                                    spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                )
                            }
                        } else onToggle()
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

/** 四档面板档位：隐藏（0 高）/ 超折叠细栏 / 展开 / 全屏。 */
enum class PanelLevel { HIDDEN, COLLAPSED, EXPANDED, FULL }

/**
 * 四档面板统一接入层（ADR-20261115-1）：壳持有全部面板行为——档位状态机、
 * 拖拽/把手/Back 分级降档、隐藏态清焦点、spring 动效；接入方只注入超折叠
 * 细栏内容与展开档内容，经 levelRequest/onLevelChange 双向驱动。
 * 接入规约：collapsedBar 若含可聚焦字段，聚焦时由接入方把 levelRequest 升 EXPANDED。
 */
@Composable
fun PanelScaffold(
    modifier: Modifier = Modifier,
    /** 全屏档高度 = 宿主 Box 实测高（onSizeChanged），未测量时全屏档不可达。 */
    fullHeightPx: Float = 0f,
    /** 外部程序化驱动档位（点图隐藏/召唤等）；null = 壳自持当前档。 */
    levelRequest: PanelLevel? = null,
    /** 档位落定回调（拖拽/把手/程序化统一走此口）。 */
    onLevelChange: ((PanelLevel) -> Unit)? = null,
    /** 超折叠细栏内容（56dp，如搜索字段）——展开/全屏档仍显示于内容顶部。 */
    collapsedBar: @Composable () -> Unit,
    /** 展开/全屏档内容（仅这两档组合）。 */
    expandedContent: @Composable ColumnScope.() -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var currentLevel by remember { mutableStateOf(levelRequest ?: PanelLevel.COLLAPSED) }
    // BottomSheetPanel 三态镜像：三回调各自回写，聚合出唯一档位上报（防中间态错报）。
    var mHidden by remember { mutableStateOf(false) }
    var mFull by remember { mutableStateOf(false) }
    var mExpanded by remember { mutableStateOf(false) }

    fun report() {
        val level = when {
            mHidden -> PanelLevel.HIDDEN
            mFull -> PanelLevel.FULL
            mExpanded -> PanelLevel.EXPANDED
            else -> PanelLevel.COLLAPSED
        }
        if (level != currentLevel) {
            currentLevel = level
            onLevelChange?.invoke(level)
        }
    }

    // Back 分级降档（对齐地图面板口径）：EXPANDED/FULL 降一档消费事件，COLLAPSED/HIDDEN 放行。
    BackHandler(enabled = currentLevel == PanelLevel.EXPANDED || currentLevel == PanelLevel.FULL) {
        onLevelChange?.invoke(
            if (currentLevel == PanelLevel.FULL) PanelLevel.EXPANDED else PanelLevel.COLLAPSED,
        )
    }
    // 隐藏态清焦点：IME 残留会顶占地图可见区（面板收起后键盘仍半屏）。
    LaunchedEffect(currentLevel) {
        if (currentLevel == PanelLevel.HIDDEN) focusManager.clearFocus()
    }

    // 条件表达式里的 composable lambda 字面量会被解析成语句块（Unit?）——先绑显式类型再入条件。

    BottomSheetPanel(
        modifier = modifier,
        collapsedHeight = AppDimens.space56,
        expandedHeight = AppDimens.space420,
        supportsHidden = true,
        requestedHidden = if (levelRequest == null) null else levelRequest == PanelLevel.HIDDEN,
        onHiddenChange = { mHidden = it; report() },
        supportsFull = true,
        fullHeightPx = fullHeightPx,
        requestedFull = if (levelRequest == null) null else levelRequest == PanelLevel.FULL,
        onFullChange = { mFull = it; report() },
        requestedExpanded = if (levelRequest == null) null else levelRequest >= PanelLevel.EXPANDED,
        onExpandedChange = { mExpanded = it; report() },
        // 把手视觉件退役（2026-11-15 用户裁决）：顶缘保留透明拖拽/点按热区（28dp），
        // 档位手势与点按循环不丢——视觉交给内容顶缘圆角+阴影的自然分层暗示。
        handleContent = if (currentLevel >= PanelLevel.EXPANDED) {
            { Spacer(Modifier.fillMaxWidth().height(AppDimens.space28)) }
        } else null,
    ) {
        collapsedBar()
        if (currentLevel >= PanelLevel.EXPANDED) {
            expandedContent()
        }
    }
}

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
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
        IconButton(onClick = nav.openDrawer) {
            Icon(Icons.Filled.Menu, contentDescription = "导航", tint = AppPalette.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = AppType.titleMedium, color = AppPalette.onSurface)
            if (subtitle != null) {
                Text(subtitle, style = AppType.micro, color = AppPalette.textMuted)
            }
        }
        actions()
    }
}

/** 卡片基座：surfaceRaised 底 + 1dp hairline 细边 + 10dp 圆角 + 16dp 内边距。 */
@Composable
fun SectionCard(
    title: String,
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
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(title, style = AppType.titleMedium, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
            if (trailing != null) trailing()
        }
        Spacer(Modifier.height(AppDimens.space12))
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

/** 空态：居中人话 + 微标注，限宽 560dp。 */
@Composable
fun EmptyState(message: String, detail: String? = null, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxWidth().heightIn(min = 88.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = AppDimens.emptyStateMaxWidth),
        ) {
            Text(message, style = AppType.body, color = AppPalette.onSurfaceVariant, textAlign = TextAlign.Center)
            if (detail != null) {
                Text(detail, style = AppType.micro, color = AppPalette.textMuted, textAlign = TextAlign.Center)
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
        fontSize = 11.sp,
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
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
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

// 原生 UI 视觉 token（对齐 lib/ui/tokens/app_tokens.dart 的暗色主口径）。
// 唯一出处：语义色 / 排印双轨 / 几何标尺；组件与页面禁散落魔法值。
package com.goodhub.goodtools

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 暗色语义色板（固定 dark，对齐 Flutter 版 themeMode: ThemeMode.dark）。 */
object AppPalette {
    val surface = Color(0xFF18181B)
    val surfaceRaised = Color(0xFF27272A)
    val surfaceSunken = Color(0xFF09090B)
    val onSurface = Color(0xFFE4E4E7)
    val onSurfaceVariant = Color(0xFFA1A1AA)
    val textMuted = Color(0xFF71717A)
    val onStatus = Color(0xFF0B0B0F)
    val l1Ok = Color(0xFF34D399)
    val l1Info = Color(0xFF06B6D4)
    val l2Warn = Color(0xFFF59E0B)
    val l2Accent = Color(0xFFFB923C)
    val danger = Color(0xFFFB7185)
    val dangerDeep = Color(0xFFBE123C)
    val dataRef = Color(0xFF818CF8)
    val terminalMuted = Color(0xFF6B7280)
    val hairline = Color(0xFF343436)
    val codeBg = Color(0xFF2A2A2D)
}

/** 几何标尺：4dp 基线网格，圆角分级，宽屏限宽。 */
object AppDimens {
    val grid = 4.dp
    val space4 = 4.dp
    val space6 = 6.dp
    val space8 = 8.dp
    val space10 = 10.dp
    val space12 = 12.dp
    val space14 = 14.dp
    val space16 = 16.dp
    val radiusBadge = 4.dp
    val radiusSm = 8.dp
    val radiusMd = 10.dp
    val radiusLg = 12.dp
    val radiusPill = 24.dp
    val borderWidth = 1.dp
    val borderWidthThin = 0.5.dp
    val contentMaxWidth = 720.dp
    val emptyStateMaxWidth = 560.dp
    val minTouchTarget = 44.dp
    val statusDotSize = 7.dp
}

/** 双轨排印：阅读轨（系统字）/ 遥测轨（等宽），字号阶梯封闭。 */
object AppType {
    private val reading = FontFamily.Default
    private val mono = FontFamily.Monospace

    val titleLarge = TextStyle(fontFamily = reading, fontSize = 20.sp, fontWeight = FontWeight.W600, lineHeight = 26.sp)
    val titleMedium = TextStyle(fontFamily = reading, fontSize = 17.sp, fontWeight = FontWeight.W600, lineHeight = 23.sp)
    val titleSmall = TextStyle(fontFamily = reading, fontSize = 15.sp, fontWeight = FontWeight.W500, lineHeight = 21.sp)
    val body = TextStyle(fontFamily = reading, fontSize = 15.sp, fontWeight = FontWeight.W400, lineHeight = 22.5.sp)
    val listItem = TextStyle(fontFamily = reading, fontSize = 14.sp, fontWeight = FontWeight.W400, lineHeight = 21.sp)
    val compact = TextStyle(fontFamily = reading, fontSize = 14.sp, fontWeight = FontWeight.W500, lineHeight = 17.5.sp)
    val telemetry = TextStyle(fontFamily = mono, fontSize = 12.sp, fontWeight = FontWeight.W400, lineHeight = 16.2.sp)
    val telemetryDense = TextStyle(fontFamily = mono, fontSize = 11.sp, fontWeight = FontWeight.W400, lineHeight = 14.3.sp)
    val micro = TextStyle(fontFamily = mono, fontSize = 10.5.sp, fontWeight = FontWeight.W500, lineHeight = 13.1.sp)
    val dayNumber = TextStyle(fontFamily = reading, fontSize = 22.sp, fontWeight = FontWeight.W600, lineHeight = 27.5.sp)
}

private val AppTypography = Typography(
    displayLarge = AppType.titleLarge,
    displayMedium = AppType.titleLarge,
    displaySmall = AppType.titleMedium,
    headlineLarge = AppType.titleLarge,
    headlineMedium = AppType.titleMedium,
    headlineSmall = AppType.titleSmall,
    titleLarge = AppType.titleLarge,
    titleMedium = AppType.titleMedium,
    titleSmall = AppType.titleSmall,
    bodyLarge = AppType.body,
    bodyMedium = AppType.listItem,
    bodySmall = AppType.telemetry,
    labelLarge = AppType.compact,
    labelMedium = AppType.compact,
    labelSmall = AppType.micro,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(AppDimens.radiusBadge),
    medium = RoundedCornerShape(AppDimens.radiusMd),
    large = RoundedCornerShape(AppDimens.radiusLg),
)

@Composable
fun GoodToolsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AppPalette.l1Info,
            onPrimary = AppPalette.onStatus,
            primaryContainer = AppPalette.surfaceRaised,
            onPrimaryContainer = AppPalette.onSurface,
            secondary = AppPalette.l2Accent,
            onSecondary = AppPalette.onStatus,
            secondaryContainer = AppPalette.surfaceRaised,
            onSecondaryContainer = AppPalette.onSurface,
            tertiary = AppPalette.dataRef,
            onTertiary = AppPalette.onStatus,
            tertiaryContainer = AppPalette.surfaceRaised,
            onTertiaryContainer = AppPalette.onSurface,
            error = AppPalette.danger,
            onError = AppPalette.onStatus,
            errorContainer = AppPalette.surfaceRaised,
            onErrorContainer = AppPalette.onSurface,
            background = AppPalette.surface,
            onBackground = AppPalette.onSurface,
            surface = AppPalette.surface,
            onSurface = AppPalette.onSurface,
            surfaceVariant = AppPalette.surfaceRaised,
            onSurfaceVariant = AppPalette.onSurfaceVariant,
            outline = AppPalette.hairline,
            outlineVariant = AppPalette.hairline,
            inverseSurface = AppPalette.onSurface,
            inverseOnSurface = AppPalette.surface,
            scrim = AppPalette.surfaceSunken,
        ),
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

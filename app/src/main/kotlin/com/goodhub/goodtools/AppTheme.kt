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
    // 地图专属：路线/蓝点在暗色瓦片上的独立蓝（与 l1Info 分档，瓦片语境下 cyan 偏灰）。
    val mapRouteBlue = Color(0xFF1E88E5)
}

/**
 * 几何标尺（设计系统 L1 令牌层）：4dp 基线网格 + 实测档位，圆角分级，宽屏限宽。
 * 页面/原语组件禁写裸 dp/sp 字面量（K2 机械护栏）；新增档位在此登记后再引用。
 * 非 4 倍数的档位（6/10/14/18/34/…）为历史实测尺寸，保持单一出处不散落。
 */
object AppDimens {
    val grid = 4.dp
    val space0 = 0.dp
    val space1 = 1.dp
    val space2 = 2.dp
    /** Leader Dots 几何（账本行公式↔结果之间的点线，calculator-blocks.md §4）。 */
    val leaderDot = 2.dp
    val leaderGap = 6.dp
    val space4 = 4.dp
    val space6 = 6.dp
    val space8 = 8.dp
    val space10 = 10.dp
    val space12 = 12.dp
    val space14 = 14.dp
    val space16 = 16.dp
    val space18 = 18.dp
    val space20 = 20.dp
    val space24 = 24.dp
    val space28 = 28.dp
    val space32 = 32.dp
    val space34 = 34.dp
    val space36 = 36.dp
    val space40 = 40.dp
    val space44 = 44.dp
    val space48 = 48.dp
    val space52 = 52.dp
    /** 账本行最小触控高度（安静纸面 spec §3.1 密度条款）：56dp 达标 Material 触控目标。 */
    val space56 = 56.dp
    val space60 = 60.dp
    val space72 = 72.dp
    val space84 = 84.dp
    val space88 = 88.dp
    val space96 = 96.dp
    val space120 = 120.dp
    val space140 = 140.dp
    val space168 = 168.dp
    val space180 = 180.dp
    val space190 = 190.dp
    val space200 = 200.dp
    val space220 = 220.dp
    val space260 = 260.dp
    /** 区块缩进（草稿台 2026-11-14）：结果行/错误行对齐输入起点 = 侧条2+序号28+间隙8。 */
    val space38 = 38.dp
    val space300 = 300.dp
    val space380 = 380.dp
    val space420 = 420.dp
    val space560 = 560.dp

    val radiusBadge = 4.dp
    val radiusSm = 8.dp
    val radiusMd = 10.dp
    val radiusLg = 12.dp
    val radiusPill = 24.dp
    val borderWidth = 1.dp
    val borderWidthThin = 0.5.dp
    val contentMaxWidth = 720.dp
    val emptyStateMaxWidth = 560.dp
    val emptyStateMinHeight = 88.dp
    val minTouchTarget = 44.dp
    val statusDotSize = 7.dp

    // 组件语义令牌（原语层专用，避免页面各自解释数值）。
    val iconSize = 16.dp
    val iconSizeLarge = 18.dp
    val iconSizeSmall = 14.dp
    val roundButtonSize = 40.dp
    val sheetHandleWidth = 36.dp
    val sheetHandleHeight = 4.dp
    val sheetHandleRadius = 2.dp
    val sheetCornerRadius = 16.dp
    val sheetElevation = 8.dp
    val sheetHandleRowHeight = 44.dp
    val panelRadius = 20.dp
    val mapCanvasHeight = 260.dp
    val panelPeekCalendar = 200.dp
    val panelPeekGeo = 190.dp
    val panelPeekWeather = 300.dp
    val panelExpandedGeo = 420.dp
    val panelExpandedWeather = 560.dp
    val densityDotSize = 4.dp
    val densityRowHeight = 14.dp
    val calendarCellSize = 32.dp
    val calendarWeekColumnWidth = 52.dp
    val monthBandHeight = 84.dp
    val dayFactsRowHeight = 52.dp
    val weatherCityRowHeight = 72.dp
    val weatherDateColumnWidth = 96.dp
    val weatherBarWidth = 40.dp
    val weatherBarHeight = 4.dp
    val calculatorControlHeight = 36.dp
    val calculatorFieldWidth = 28.dp
    val calculatorBadgeWidth = 24.dp
    val calculatorValueMinWidth = 72.dp
    val calculatorValueMaxWidth = 140.dp
    val calculatorValueReserve = 168.dp
    val calculatorTreeIndent = 34.dp
    val calculatorCursorWidth = 2.dp
    val calculatorUnderlineHeight = 2.dp
    val calculatorGhostBlockHeight = 24.dp
}

/** 双轨排印：阅读轨（系统字）/ 遥测轨（等宽），字号阶梯封闭。 */
object AppType {
    private val reading = FontFamily.Default
    private val mono = FontFamily.Monospace

    val titleLarge = TextStyle(fontFamily = reading, fontSize = 20.sp, fontWeight = FontWeight.W600, lineHeight = 26.sp)
    /** 英雄温度（天气卡大字号，2026-11-14 经典化裁决）：细字重 48sp 主角轨，仅温度数值使用。 */
    val heroTemp = TextStyle(fontFamily = reading, fontSize = 48.sp, fontWeight = FontWeight.W300, lineHeight = 52.sp)
    val titleMedium = TextStyle(fontFamily = reading, fontSize = 17.sp, fontWeight = FontWeight.W600, lineHeight = 23.sp)
    val titleSmall = TextStyle(fontFamily = reading, fontSize = 15.sp, fontWeight = FontWeight.W500, lineHeight = 21.sp)
    val body = TextStyle(fontFamily = reading, fontSize = 15.sp, fontWeight = FontWeight.W400, lineHeight = 22.5.sp)
    val listItem = TextStyle(fontFamily = reading, fontSize = 14.sp, fontWeight = FontWeight.W400, lineHeight = 21.sp)
    val compact = TextStyle(fontFamily = reading, fontSize = 14.sp, fontWeight = FontWeight.W500, lineHeight = 17.5.sp)
    val telemetry = TextStyle(fontFamily = mono, fontSize = 12.sp, fontWeight = FontWeight.W400, lineHeight = 16.2.sp, fontFeatureSettings = "tnum")
    /** 结果主角轨（草稿台 2026-11-14 经典化裁决）：等宽保数值语义，20sp 加粗升主角，仅计算结果使用。 */
    val resultValue = TextStyle(fontFamily = mono, fontSize = 20.sp, fontWeight = FontWeight.W500, lineHeight = 25.sp, fontFeatureSettings = "tnum")
    /** 区块输入轨（草稿台大区块裁决 2026-11-14）：18sp 常规字重，块内表达式主角。 */
    val blockInput = TextStyle(fontFamily = reading, fontSize = 18.sp, fontWeight = FontWeight.W400, lineHeight = 26.sp)
    /** 工作页输入（安静纸面 spec §2）：22sp，全屏编辑器的表达式主角。 */
    val workInput = TextStyle(fontFamily = reading, fontSize = 22.sp, fontWeight = FontWeight.W400, lineHeight = 30.sp)
    /** 结果英雄轨（安静纸面 spec §2）：28sp 等宽，工作页结果行专用。 */
    val resultHero = TextStyle(fontFamily = mono, fontSize = 28.sp, fontWeight = FontWeight.W500, lineHeight = 34.sp, fontFeatureSettings = "tnum")
    val telemetryDense = TextStyle(fontFamily = mono, fontSize = 11.sp, fontWeight = FontWeight.W400, lineHeight = 14.3.sp, fontFeatureSettings = "tnum")
    val micro = TextStyle(fontFamily = mono, fontSize = 10.5.sp, fontWeight = FontWeight.W500, lineHeight = 13.1.sp)
    val dayNumber = TextStyle(fontFamily = reading, fontSize = 22.sp, fontWeight = FontWeight.W600, lineHeight = 27.5.sp)
    /** 年视图 42 格日期数字（唯一超密档位）。 */
    val yearGridDay = TextStyle(fontFamily = reading, fontSize = 7.sp, fontWeight = FontWeight.W400, lineHeight = 8.sp)

    val yearGridFontSize = 7.sp
    val yearGridLineHeight = 8.sp
    /** 状态点符号字号（色相 + 形状双通道那枚字符）。 */
    val statusDotFontSize = 11.sp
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

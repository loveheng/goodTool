// 设计系统 L3 原语组件层（S2-3）：L1 令牌 AppTheme → L2 主题 GoodToolsTheme → L3 原语 → 页面。
// 收录跨页重复手搓的最小可复用件；只吃令牌，禁裸 dp/sp（K2），禁持业务状态（状态归 ViewModel）。
package com.goodhub.goodtools.ui.primitives

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.goodhub.goodtools.AppDimens
import com.goodhub.goodtools.AppPalette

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

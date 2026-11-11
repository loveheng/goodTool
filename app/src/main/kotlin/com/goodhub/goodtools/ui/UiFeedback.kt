// 统一反馈组件（S2-2 地基 · §4.0 统一反馈口径）：失败常驻可关的 ErrorBanner。
// 与面板内 ErrorLine（就地错误）、成功轻提示（3s 自动消）三通道各管一类，禁混用。
package com.goodhub.goodtools.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.goodhub.goodtools.AppDimens
import com.goodhub.goodtools.AppPalette
import com.goodhub.goodtools.AppType

/**
 * 全局失败反馈条：常驻、手动关闭，不自动消退（§4.0 口径②）。
 * 承载：失败信息（+ 可选标题）+ 可选操作（如「重试」「去设置」）+ 关闭键。
 * 与成功轻提示 / 就地 ErrorLine 严格区分通道。
 */
@Composable
fun ErrorBanner(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val tint: Color = AppPalette.danger
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = 0.12f), RoundedCornerShape(AppDimens.radiusMd))
            .padding(AppDimens.space12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(AppDimens.space4),
        ) {
            if (title != null) Text(title, style = AppType.compact, color = tint)
            Text(message, style = AppType.compact, color = tint)
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel, color = tint) }
        }
        if (onDismiss != null) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "关闭", tint = tint)
            }
        }
    }
}

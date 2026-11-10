// 设置页配置卡片：输入态局部自持，写统一交主屏的 runWrite → SettingsPort。
// 对齐旧版 _ApiKeySection / _PlainKeySection / _SwitchRow / _AboutCard 的形态。
package com.goodhub.goodtools

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.UserSettingsSnapshot

/** 写动作注入口：卡片只负责组装命令，后台执行与状态回写由主屏收口。 */
typealias Write = (() -> SettingsWriteResult) -> Unit

@Composable
private fun CredentialState(mask: String?) {
    val configured = !mask.isNullOrEmpty()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
    ) {
        StatusDot(if (configured) Readiness.Ready else Readiness.Missing)
        Text(
            if (configured) "已配置 $mask" else "未配置",
            style = AppType.compact,
            color = if (configured) AppPalette.l1Ok else AppPalette.terminalMuted,
        )
    }
}

@Composable
fun AmapCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var amapKey by remember { mutableStateOf("") }
    var amapSecret by remember { mutableStateOf("") }
    val mask = snapshot.credentialMasked[SettingsKeys.amapWebKey]

    SectionCard(title = "地图厂商 API Key") {
        CredentialState(mask)
        Text("凭证只回显掩码尾号，明文经系统安全存储，不落普通设置。", style = AppType.micro, color = AppPalette.textMuted)
        Spacer(Modifier.height(AppDimens.space8))
        OutlinedTextField(
            value = amapKey,
            onValueChange = { amapKey = it },
            label = { Text("高德 Web 服务 Key（amap_web_key）") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = amapSecret,
            onValueChange = { amapSecret = it },
            label = { Text("静态图签名密钥（可选）") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            Button(onClick = {
                val key = amapKey
                val secret = amapSecret.takeIf { it.isNotBlank() }
                onWrite({ port.setAmapKey(key, secret) })
                amapKey = ""
                amapSecret = ""
            }) { Text("保存") }
        }
    }
}

@Composable
fun QweatherKeyCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var apiKey by remember { mutableStateOf("") }
    val mask = snapshot.credentialMasked[SettingsKeys.qweatherKey]

    SectionCard(title = "天气 API Key") {
        CredentialState(mask)
        if (BuildConfig.QWEATHER_DEFAULT_PROJECT_ID.isNotBlank()) {
            Text(
                "项目 ID：已内置（当前认证仅需 Key + Host）",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }
        Spacer(Modifier.height(AppDimens.space8))
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("和风天气 API Key（qweather_key）") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            val key = apiKey
            onWrite({ port.setQweatherKey(key) })
            apiKey = ""
        }) { Text("保存") }
    }
}

@Composable
fun QweatherHostCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var host by remember { mutableStateOf(snapshot.plainValues[SettingsKeys.qweatherHost] ?: "") }

    SectionCard(title = "天气数据主机（2024 起必填）") {
        Text("当前：${host.ifBlank { "未配置" }}", style = AppType.compact, color = AppPalette.onSurface)
        Text(
            "和风公共域名已全线停用，须填账号专属 Host，如 xxxx.re.qweatherapi.com。",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        Spacer(Modifier.height(AppDimens.space8))
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("账号专属 Host") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            val value = host
            onWrite({ port.setQweatherHost(value) })
        }) { Text("保存") }
    }
}

@Composable
fun IdentityCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var identity by remember { mutableStateOf(snapshot.identityPrompt ?: "") }

    SectionCard(title = "身份画像") {
        Text("拼进 MCP instructions 的用户自述", style = AppType.micro, color = AppPalette.textMuted)
        Spacer(Modifier.height(AppDimens.space8))
        OutlinedTextField(
            value = identity,
            onValueChange = { identity = it },
            label = { Text("自述文本") },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            val text = identity
            onWrite({ port.setIdentityProfile(text) })
        }) { Text("保存身份画像") }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = AppType.listItem, color = AppPalette.onSurface)
            Text(detail, style = AppType.micro, color = AppPalette.textMuted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun PrivacyCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    val maskPii = snapshot.switches[SettingsKeys.privacyMaskPii] ?: true
    val blurLocation = snapshot.switches[SettingsKeys.privacyBlurLocation] ?: false

    SectionCard(title = "隐私与脱敏") {
        SwitchRow(
            label = "日程敏感字段过滤",
            detail = "对日程地点与描述中的电话、邮箱做掩码（默认开；标题不脱敏）",
            checked = maskPii,
            onCheckedChange = { onWrite({ port.setPrivacySwitch(SettingsKeys.privacyMaskPii, it) }) },
        )
        SwitchRow(
            label = "模糊定位",
            detail = "对外暴露的位置降精度（防止精确轨迹泄露）",
            checked = blurLocation,
            onCheckedChange = { onWrite({ port.setPrivacySwitch(SettingsKeys.privacyBlurLocation, it) }) },
        )
    }
}

@Composable
fun AboutCard(onOpenService: () -> Unit) {
    SectionCard(title = "关于") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) { detectTapGestures(onLongPress = { onOpenService() }) }
                .padding(vertical = AppDimens.space8),
        ) {
            Text("goodTools", style = AppType.listItem, color = AppPalette.onSurface)
            Text(
                "长按本卡片进入 MCP 调试服务控制（仅调试用，adb 直连）",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }
    }
}

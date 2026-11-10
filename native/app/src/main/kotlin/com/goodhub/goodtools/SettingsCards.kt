// 设置页四张配置卡片：输入态局部自持，写统一交主屏的 runWrite → SettingsPort。
package com.goodhub.goodtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.UserSettingsSnapshot

/** 写动作注入口：卡片只负责组装命令，后台执行与状态回写由主屏收口。 */
typealias Write = (() -> SettingsWriteResult) -> Unit

@Composable
fun AmapCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var amapKey by remember { mutableStateOf("") }
    var amapSecret by remember { mutableStateOf("") }
    val mask = snapshot.credentialMasked[SettingsKeys.amapWebKey] ?: ""
    val state = if (mask.isEmpty()) "未配置" else mask

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("高德 Web 服务", style = MaterialTheme.typography.titleMedium)
            Text("当前：$state（凭证只回显掩码尾号）")
            OutlinedTextField(
                value = amapKey,
                onValueChange = { amapKey = it },
                label = { Text("Web Key") },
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
            Button(onClick = {
                val key = amapKey
                val secret = amapSecret.takeIf { it.isNotBlank() }
                onWrite({ port.setAmapKey(key, secret) })
                amapKey = ""
                amapSecret = ""
            }) { Text("保存高德凭证") }
        }
    }
}

@Composable
fun QweatherCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var apiKey by remember { mutableStateOf("") }
    var host by remember { mutableStateOf(snapshot.plainValues[SettingsKeys.qweatherHost] ?: "") }
    val mask = snapshot.credentialMasked[SettingsKeys.qweatherKey] ?: ""
    val state = if (mask.isEmpty()) "未配置" else mask

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("和风天气", style = MaterialTheme.typography.titleMedium)
            Text("当前：$state（凭证只回显掩码尾号）")
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text("账号专属 Host") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val key = apiKey
                    onWrite({ port.setQweatherKey(key) })
                    apiKey = ""
                }) { Text("保存 Key") }
                Button(onClick = {
                    val value = host
                    onWrite({ port.setQweatherHost(value) })
                }) { Text("保存 Host") }
            }
        }
    }
}

@Composable
fun IdentityCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var identity by remember { mutableStateOf(snapshot.identityPrompt ?: "") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("身份画像", style = MaterialTheme.typography.titleMedium)
            Text("拼进 MCP instructions 的用户自述")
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
}

@Composable
fun PrivacyCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    val maskPii = snapshot.switches[SettingsKeys.privacyMaskPii] ?: true
    val blurLocation = snapshot.switches[SettingsKeys.privacyBlurLocation] ?: false

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("隐私开关", style = MaterialTheme.typography.titleMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("日程 PII 脱敏", Modifier.weight(1f))
                Switch(
                    checked = maskPii,
                    onCheckedChange = { enabled ->
                        onWrite({ port.setPrivacySwitch(SettingsKeys.privacyMaskPii, enabled) })
                    },
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("模糊定位", Modifier.weight(1f))
                Switch(
                    checked = blurLocation,
                    onCheckedChange = { enabled ->
                        onWrite({ port.setPrivacySwitch(SettingsKeys.privacyBlurLocation, enabled) })
                    },
                )
            }
        }
    }
}

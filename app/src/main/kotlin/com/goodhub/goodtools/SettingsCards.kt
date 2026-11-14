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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.UserSettingsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 写动作注入口：卡片只负责组装命令，后台执行与状态回写由主屏收口。 */
typealias Write = (() -> SettingsWriteResult) -> Unit

/** 带结果回调的写注入口：成功/失败结果回投卡片（如凭证卡「成功后再清空输入」）。 */
typealias WriteWithResult =
    (block: () -> SettingsWriteResult, onDone: (SettingsWriteResult) -> Unit) -> Unit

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
private fun AmapSection(port: SettingsPort, snapshot: UserSettingsSnapshot, onWriteThen: WriteWithResult) {
    var amapKey by remember { mutableStateOf("") }
    var amapSecret by remember { mutableStateOf("") }
    val mask = snapshot.credentialMasked[SettingsKeys.amapWebKey]

    Column {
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
                // 成功后才清空输入：失败时保留明文供修改重试，不静默丢失。
                onWriteThen({ port.setAmapKey(key, secret) }) { result ->
                    if (result.ok) {
                        amapKey = ""
                        amapSecret = ""
                    }
                }
            }) { Text("保存") }
        }
    }
}

@Composable
private fun QweatherKeySection(port: SettingsPort, snapshot: UserSettingsSnapshot, onWriteThen: WriteWithResult) {
    var apiKey by remember { mutableStateOf("") }
    val mask = snapshot.credentialMasked[SettingsKeys.qweatherKey]

    Column {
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
            // 成功后才清空输入：失败保留明文供修改重试。
            onWriteThen({ port.setQweatherKey(key) }) { result ->
                if (result.ok) apiKey = ""
            }
        }) { Text("保存") }
    }
}

@Composable
private fun QweatherHostSection(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var host by remember { mutableStateOf(snapshot.plainValues[SettingsKeys.qweatherHost] ?: "") }

    Column {
        // 「当前」读实际生效值（snapshot），非输入框状态：写入失败时不会假装已生效。
        Text(
            "当前：${snapshot.plainValues[SettingsKeys.qweatherHost]?.takeIf { it.isNotBlank() } ?: "未配置"}",
            style = AppType.compact,
            color = AppPalette.onSurface,
        )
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

/** 服务凭证卡：地图/天气三组同构凭证收敛单卡（分组小标 + hairline 分组），替代三张散卡。 */
@Composable
fun ServiceCredentialsCard(
    port: SettingsPort,
    snapshot: UserSettingsSnapshot,
    onWriteThen: WriteWithResult,
    onWrite: Write,
) {
    SectionCard(title = "服务凭证") {
        Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            Text("地图 · 高德", style = AppType.listItem, color = AppPalette.onSurface)
            AmapSection(port, snapshot, onWriteThen)
            AppDivider(modifier = Modifier.padding(vertical = AppDimens.space4))
            Text("天气 · 和风", style = AppType.listItem, color = AppPalette.onSurface)
            QweatherKeySection(port, snapshot, onWriteThen)
            QweatherHostSection(port, snapshot, onWrite)
        }
    }
}

@Composable
fun IdentityCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWrite: Write) {
    var identity by remember { mutableStateOf(snapshot.identityPrompt ?: "") }

    SectionCard(title = "身份画像") {
        Text("写给 AI 助手的自我介绍：它会据此理解你的身份与处境", style = AppType.micro, color = AppPalette.textMuted)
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
    enabled: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = AppType.listItem, color = AppPalette.onSurface)
            Text(detail, style = AppType.micro, color = AppPalette.textMuted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
fun PrivacyCard(port: SettingsPort, snapshot: UserSettingsSnapshot, onWriteThen: WriteWithResult) {
    val maskPii = snapshot.switches[SettingsKeys.privacyMaskPii] ?: false
    val blurLocation = snapshot.switches[SettingsKeys.privacyBlurLocation] ?: false
    // 在途防重入：写完成前禁用开关，快速连点不会乱序提交。
    var switchBusy by remember { mutableStateOf<String?>(null) }

    SectionCard(title = "隐私与脱敏") {
        SwitchRow(
            label = "日程敏感字段过滤",
            detail = "对日程地点与描述中的电话、邮箱做掩码（默认开；标题不脱敏）",
            checked = maskPii,
            enabled = switchBusy == null,
            onCheckedChange = {
                switchBusy = SettingsKeys.privacyMaskPii
                onWriteThen({ port.setPrivacySwitch(SettingsKeys.privacyMaskPii, it) }) { switchBusy = null }
            },
        )
        SwitchRow(
            label = "模糊定位",
            detail = "对外暴露的位置降精度（防止精确轨迹泄露）",
            checked = blurLocation,
            enabled = switchBusy == null,
            onCheckedChange = {
                switchBusy = SettingsKeys.privacyBlurLocation
                onWriteThen({ port.setPrivacySwitch(SettingsKeys.privacyBlurLocation, it) }) { switchBusy = null }
            },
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
                "MCP 调试服务控制（仅调试用，adb 直连）；长按本卡或点右侧入口",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
            // 显式入口：纯长按手势无双通道违反 §4.8 可发现性纪律，普通用户几乎不可能发现。
            TextButton(onClick = onOpenService) {
                Text("服务调试 →", style = AppType.compact, color = AppPalette.l1Info)
            }
        }
    }
}

/**
 * 日历订阅源（ICS）卡（对齐基线 _FeedRow）：订阅/刷新/退订 + 状态点双通道 +
 * 按 feedId 隔离在途态。写经 SettingsPort → `calendar_*` 用户命令族（CalendarActors
 * 已注册，AI 不可触达）；读走 CalendarFeedProvider，不直连 KV。
 */
@Composable
fun IcsFeedsCard(port: SettingsPort) {
    var feeds by remember { mutableStateOf(port.feedsList()) }
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    // 按 feedId（订阅表单用 "subscribe"）隔离的忙碌态：单源操作不锁全卡。
    var busyId by remember { mutableStateOf<String?>(null) }
    var errorLine by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun run(block: () -> FeedWriteResult, busyKey: String, clearInputs: Boolean = false) {
        busyId = busyKey
        scope.launch {
            val result = withContext(Dispatchers.IO) { block() }
            busyId = null
            if (result.ok) {
                errorLine = null
                if (clearInputs) {
                    url = ""
                    name = ""
                }
            } else {
                errorLine = listOfNotNull(
                    result.errorCode ?: "WRITE_FAILED",
                    result.message,
                    result.suggestion?.let { "（$it）" },
                ).joinToString("：")
            }
            feeds = port.feedsList()
        }
    }

    SectionCard(title = "日历订阅源（ICS）") {
        Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
            if (feeds.isEmpty()) {
                Text("尚未订阅任何 ICS 源", style = AppType.compact, color = AppPalette.textMuted)
            }
            feeds.forEachIndexed { feedIdx, feed ->
                // 多源时 feed 块之间加 hairline（§4.0 分隔体系：行组靠线不靠空隙猜）。
                if (feedIdx > 0) AppDivider(modifier = Modifier.padding(vertical = AppDimens.space4))
                val busy = busyId == feed.id
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
                ) {
                    StatusDot(if (feed.status == "ok") Readiness.Ready else Readiness.Denied)
                    Column(Modifier.weight(1f)) {
                        Text(feed.name, style = AppType.compact, color = AppPalette.onSurface)
                        Text(
                            "${feed.url} · 每 ${feed.refreshMin} 分钟 · 上次同步 ${feed.lastSyncTime ?: "从未"}",
                            style = AppType.micro,
                            color = AppPalette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(AppDimens.space14),
                            strokeWidth = AppDimens.space2,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                    TextButton(enabled = busyId == null, onClick = { run({ port.refreshFeed(feed.id) }, feed.id) }) {
                        Text("刷新", style = AppType.compact, color = AppPalette.l1Info)
                    }
                    TextButton(enabled = busyId == null, onClick = { run({ port.unsubscribeFeed(feed.id) }, feed.id) }) {
                        Text("退订", style = AppType.compact, color = AppPalette.danger)
                    }
                }
            }
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("订阅地址（https://… .ics）") },
                singleLine = true,
                enabled = busyId == null,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称（可选，默认取域名）") },
                singleLine = true,
                enabled = busyId == null,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = busyId == null && url.isNotBlank(),
                onClick = { run({ port.subscribeFeed(url.trim(), name.trim().ifEmpty { null }) }, "subscribe", clearInputs = true) },
            ) {
                Text(if (busyId == "subscribe") "订阅中…" else "订阅")
            }
            errorLine?.let { ErrorLine(code = "ICS", message = it) }
        }
    }
}

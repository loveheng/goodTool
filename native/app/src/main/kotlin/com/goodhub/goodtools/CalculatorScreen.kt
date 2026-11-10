// 计算器子页：草稿计算台（对齐 lib/ui/calculator_page.dart 的纸面模型）。
// 逐行输入即出结果，gutter 行号 + 聚焦竖条 + 内嵌结果槽 + 底部遥测汇总条。
// 本轮补齐 UI 差距（域内待办 #13）：
//   - IME Guard：composing 组合期绝对静默（不裂变判定 / 不触发重算），
//     选词确认后才入 committed 链（对齐 block_canvas.dart §2.2 铁律）；
//   - 粘贴裂变：含 `\n` 的输入/粘贴按行拆为 N 块（目标块取首行，其余依次
//     插入其后），>30 行弹确认，单次撤销整事务回滚（对齐 spec §3）。
// 裂变拆行/应用为纯函数（CalcFission），JVM 单测覆盖（CalcFissionTest）。
package com.goodhub.goodtools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.CalcView
import com.goodhub.goodtools.core.ports.CalculatorPort
import java.math.BigDecimal

/** 逐行求值：上一成功行的 numeric 作为下一行的 ans。 */
private fun evaluateAll(lines: List<String>, port: CalculatorPort): List<CalcView?> {
    var ans: String? = null
    return lines.map { line ->
        val view = port.evalLine(line, ans = ans)
        if (view != null && view.ok && !view.numeric.isNullOrBlank()) {
            ans = view.numeric
        }
        view
    }
}

/** 粘贴裂变纯逻辑：拆行判定、确认阈值与列表应用（JVM 可测，零 Compose 依赖）。 */
object CalcFission {
    /** 超过该行数的裂变须经用户确认（spec §3）。 */
    const val MAX_CONFIRM_LINES = 30

    /** 多行判定：含 `\n` 才走裂变；单行返回 null（正常编辑路径）。 */
    fun split(text: String): List<String>? =
        if (text.contains('\n')) text.split('\n') else null

    fun needsConfirm(lineCount: Int): Boolean = lineCount > MAX_CONFIRM_LINES

    /** 裂变应用结果：新行表 + 焦点应落的目标行（最后一个新块行尾）。 */
    data class Applied(val lines: List<String>, val focusIndex: Int)

    /**
     * 裂变事务：目标块取首行，其余行依次插入其后（ghost 即 index 越界 = 追加）。
     * 纯函数不改入参，返回新行表——调用方负责整体替换与快照记账。
     */
    fun apply(lines: List<String>, index: Int, incoming: List<String>): Applied {
        val isGhost = index >= lines.size
        val next = lines.toMutableList()
        if (isGhost) {
            next.addAll(incoming)
        } else {
            next[index] = incoming.first()
            var cursor = index + 1
            for (line in incoming.drop(1)) {
                next.add(cursor++, line)
            }
        }
        val lastIndex = if (isGhost) next.size - 1 else index + incoming.size - 1
        return Applied(next, lastIndex)
    }
}

@Composable
private fun Readout(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = AppDimens.space8),
    ) {
        Text(label, style = AppType.micro, color = AppPalette.textMuted)
        Text(
            value,
            style = AppType.telemetry,
            color = AppPalette.l1Ok,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun CalculatorScreen(
    port: CalculatorPort,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onMessage: (String) -> Unit = {},
) {
    // 显示态（含 composing 中间值）与提交态分离：IME Guard 的隔离缝。
    val vals = remember { mutableStateListOf(TextFieldValue("")) }
    val committed = remember { mutableStateListOf("") }
    var readerMode by remember { mutableStateOf(false) }
    var focused by remember { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current

    // 裂变事务态：>30 行待确认、单次撤销快照、提示条、焦点落点。
    var pendingFission by remember { mutableStateOf<Pair<Int, List<String>>?>(null) }
    var undoSnapshot by remember { mutableStateOf<List<String>?>(null) }
    var fissionNotice by remember { mutableStateOf<String?>(null) }
    var focusTarget by remember { mutableIntStateOf(-1) }
    val focusRequesters = remember { mutableMapOf<Int, FocusRequester>() }

    val results = evaluateAll(committed, port)

    val validCount = results.count { it?.ok == true }
    val lastAns = results.lastOrNull { it?.ok == true && !it.numeric.isNullOrBlank() }?.numeric ?: "—"
    // 仅累加可解析为十进制的数值行（单位换算等非数值行按语义不参与合计，不是容错兜底）。
    val total = results.mapNotNull { it?.numeric?.toBigDecimalOrNull() }
        .fold(BigDecimal.ZERO) { acc, value -> acc.add(value) }
        .stripTrailingZeros()
        .toPlainString()

    fun copyText(text: String, label: String) {
        clipboard.setText(AnnotatedString(text))
        onMessage("已复制$label")
    }

    fun rebuild(newLines: List<String>) {
        vals.clear()
        vals.addAll(newLines.map { TextFieldValue(it, TextRange(it.length)) })
        committed.clear()
        committed.addAll(newLines)
        if (focused >= newLines.size) focused = newLines.lastIndex.coerceAtLeast(0)
    }

    fun doFission(index: Int, incoming: List<String>) {
        val snapshot = committed.toList()
        val applied = CalcFission.apply(committed.toList(), index, incoming)
        undoSnapshot = snapshot
        fissionNotice = "已裂变为 ${incoming.size} 个计算块"
        focusTarget = applied.focusIndex
        rebuild(applied.lines)
    }

    fun requestFission(index: Int, incoming: List<String>) {
        if (CalcFission.needsConfirm(incoming.size)) {
            pendingFission = index to incoming
            return
        }
        doFission(index, incoming)
    }

    fun onValueChange(i: Int, value: TextFieldValue) {
        // IME Guard：composing 组合期绝对静默——只更新显示态，不裂变/不重算。
        if (value.composition != null) {
            vals[i] = value
            return
        }
        val multi = CalcFission.split(value.text)
        if (multi != null) {
            // 裂变兜底：formatter/单行拦不住的直写路径（部分 IME/程序化写入）
            // 恢复拦截前文本后走裂变事务（禁静默并块，对齐 block_canvas.dart）。
            vals[i] = TextFieldValue(committed[i], TextRange(committed[i].length))
            requestFission(i, multi)
            return
        }
        vals[i] = value
        committed[i] = value.text
    }

    /** 粘贴入口：多行剪贴板走裂变事务；单行写入当前块（不走系统默认粘贴）。 */
    fun pasteWithFission(i: Int) {
        val raw = clipboard.getText()?.text ?: return
        val multi = CalcFission.split(raw)
        if (multi != null) {
            requestFission(i, multi)
            return
        }
        vals[i] = TextFieldValue(raw, TextRange(raw.length))
        committed[i] = raw
    }

    // 焦点落点生效：裂变后收敛到最后一个新块行尾（对齐 Dart focusBlock 口径）。
    LaunchedEffect(focusTarget) {
        val target = focusTarget
        if (target in vals.indices) {
            focusRequesters[target]?.requestFocus()
            focusTarget = -1
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        PageHeader(
            title = "草稿计算台",
            subtitle = "逐块输入算式即出结果 · 点结果复制数值 · 多行粘贴自动裂变",
            showBack = showBack,
            actions = {
                IconButton(onClick = { copyText(committed.joinToString("\n"), "全纸") }) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "全纸复制", tint = AppPalette.onSurfaceVariant)
                }
                IconButton(onClick = {
                    rebuild(listOf(""))
                    undoSnapshot = null
                    fissionNotice = null
                    focused = 0
                }) {
                    Icon(Icons.Filled.Delete, contentDescription = "清空草稿", tint = AppPalette.onSurfaceVariant)
                }
            },
        )
        Text(
            "1200 * 85% · 10 km to mi · ans + 50（引用上一成功块）",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        Text(
            "支持全角符号、百分号后缀与单位换算；多行粘贴按行裂变，>30 行需确认。",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { readerMode = !readerMode }) {
                Text(if (readerMode) "返回编辑" else "只读视图")
            }
            TextButton(onClick = {
                rebuild(committed + "")
                focusTarget = vals.lastIndex
            }) { Text("添加一行") }
            if (readerMode) {
                Text("正在只读浏览", style = AppType.micro, color = AppPalette.l1Info)
            }
        }

        if (readerMode) {
            SelectionContainer {
                Text(
                    committed.joinToString("\n"),
                    style = AppType.body,
                    color = AppPalette.onSurface,
                    modifier = Modifier.padding(vertical = AppDimens.space16),
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space8)) {
                for (i in vals.indices) {
                    val rowFocus = remember(i, vals.size) { FocusRequester() }
                    focusRequesters[i] = rowFocus
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (focused == i) AppPalette.surfaceRaised else Color.Transparent)
                            .padding(vertical = AppDimens.space6),
                    ) {
                        Text(
                            "%02d".format(i + 1),
                            style = AppType.micro,
                            color = AppPalette.textMuted,
                            modifier = Modifier.width(24.dp),
                            textAlign = TextAlign.Center,
                        )
                        Box(
                            Modifier
                                .width(2.dp)
                                .height(28.dp)
                                .background(if (focused == i) AppPalette.l1Info else Color.Transparent),
                        )
                        Spacer(Modifier.width(AppDimens.space8))
                        BasicTextField(
                            value = vals[i],
                            onValueChange = { onValueChange(i, it) },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(rowFocus)
                                .onFocusChanged { if (it.isFocused) focused = i },
                            textStyle = AppType.body.copy(color = AppPalette.onSurface),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            cursorBrush = SolidColor(AppPalette.l1Info),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (vals[i].text.isEmpty()) {
                                        Text(
                                            "// 输入公式或单位换算…",
                                            style = AppType.micro,
                                            color = AppPalette.textMuted,
                                        )
                                    }
                                    inner()
                                }
                            },
                        )
                        Spacer(Modifier.width(AppDimens.space8))
                        // 粘贴裂变显式入口：多行剪贴板拦截走裂变事务（禁静默并块）。
                        TextButton(onClick = { pasteWithFission(i) }) {
                            Text("粘贴", style = AppType.micro, color = AppPalette.textMuted)
                        }
                        Box(
                            contentAlignment = Alignment.CenterEnd,
                            modifier = Modifier.widthIn(min = 72.dp, max = 140.dp),
                        ) {
                            val view = results.getOrNull(i)
                            when {
                                view == null -> Text("·", style = AppType.micro, color = AppPalette.textMuted)
                                view.ok -> Text(
                                    "= ${view.text}",
                                    style = AppType.telemetry,
                                    color = AppPalette.l1Ok,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable {
                                        copyText(view.numeric ?: view.text ?: "", "结果")
                                    },
                                )
                                else -> Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        view.errorCode ?: "ERROR",
                                        style = AppType.micro,
                                        color = AppPalette.danger,
                                        maxLines = 1,
                                    )
                                    Text(
                                        view.message ?: "输入有误",
                                        style = AppType.micro,
                                        color = AppPalette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { focused = i },
                                    )
                                }
                            }
                        }
                        if (vals.size > 1) {
                            IconButton(onClick = {
                                vals.removeAt(i)
                                committed.removeAt(i)
                                if (focused >= vals.size) focused = vals.lastIndex.coerceAtLeast(0)
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除第 ${i + 1} 行", tint = AppPalette.danger)
                            }
                        }
                    }
                    AppDivider()
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "// 新行",
                        style = AppType.micro,
                        color = AppPalette.textMuted,
                        modifier = Modifier.weight(1f).padding(start = 34.dp),
                    )
                    IconButton(onClick = {
                        rebuild(committed + "")
                        focusTarget = vals.lastIndex
                    }) {
                        Icon(Icons.Filled.Add, contentDescription = "添加一行", tint = AppPalette.l1Info)
                    }
                }
            }
        }

        // 裂变提示 + 单次撤销条：整事务回滚（多 TextField 割裂了系统 Undo，应用层自建）。
        val notice = fissionNotice
        if (notice != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(notice, style = AppType.micro, color = AppPalette.l1Info, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val snapshot = undoSnapshot ?: return@TextButton
                    rebuild(snapshot)
                    undoSnapshot = null
                    fissionNotice = null
                }) { Text("撤销", color = AppPalette.l1Info) }
                TextButton(onClick = { fissionNotice = null }) { Text("知道了", color = AppPalette.textMuted) }
            }
            AppDivider()
        }

        AppDivider()
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
            modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space8),
        ) {
            Readout("有效行", validCount.toString(), { copyText(validCount.toString(), "有效行") }, Modifier.weight(1f))
            Readout("最终 ans", lastAns, { copyText(lastAns, "最终 ans") }, Modifier.weight(1f))
            Readout("全表合计", total, { copyText(total, "全表合计") }, Modifier.weight(1f))
        }
    }

    // >30 行裂变确认（spec §3）：确认前不落任何变更。
    val pending = pendingFission
    if (pending != null) {
        val (index, incoming) = pending
        AlertDialog(
            onDismissRequest = { pendingFission = null },
            title = { Text("批量创建计算块") },
            text = { Text("检测到 ${incoming.size} 行文本，是否批量创建为 ${incoming.size} 个计算块？") },
            confirmButton = {
                TextButton(onClick = {
                    pendingFission = null
                    doFission(index, incoming)
                }) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { pendingFission = null }) { Text("取消") }
            },
        )
    }
}

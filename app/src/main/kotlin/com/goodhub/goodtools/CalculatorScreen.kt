// 计算器子页：草稿计算台（对齐 lib/ui/calculator_page.dart 的纸面模型）。
// S2-2 重写：状态承载收敛至 CalculatorViewModel（SavedStateHandle 进程恢复 + 草稿二级真相源），
// 本文件只订阅只读 StateFlow 并调用 UDF 方法；告别裸 remember 状态承载（G1）。
package com.goodhub.goodtools

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions as KbOptions
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.semantics.Role
import com.goodhub.goodtools.core.ports.CalcView
import com.goodhub.goodtools.core.ports.CalculatorPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/** 辅键条片段：显示文案 → 实际插入串（多字符 token 带尾随空格/括号）。 */
private val ACCESSORY_ITEMS = listOf(
    "(" to "(",
    ")" to ")",
    "^" to "^",
    "%" to "%",
    "to" to "to ",
    "sqrt" to "sqrt(",
    "π" to "pi",
    "abs" to "abs(",
    "sin" to "sin(",
    "cos" to "cos(",
)

/** 虚拟键盘辅键条：点击在光标处插入符号/单位宏（对齐 calculator.md Accessory Bar）。 */
@Composable
private fun CalcAccessoryBar(onInsert: (String) -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            for ((label, snippet) in ACCESSORY_ITEMS) {
                TextButton(onClick = { onInsert(snippet) }, modifier = Modifier.height(AppDimens.space36)) {
                    Text(label, style = AppType.micro, color = AppPalette.l1Info)
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(AppDimens.space24)
                .height(AppDimens.space36)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, AppPalette.surface))),
        )
    }
}

/** 结果值文本：单击复制无损 numeric，长按操作菜单（弹性槽位 T4 口径）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultValueText(
    text: String,
    numeric: String?,
    expression: String,
    copyText: (String, String) -> Unit,
    onInsertBelow: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Text(
            "= $text",
            style = AppType.telemetry,
            color = AppPalette.l1Ok,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.combinedClickable(
                onClick = { copyText(numeric ?: text, "结果") },
                onLongClick = { menuExpanded = true },
                onClickLabel = "复制数值",
                onLongClickLabel = "打开操作菜单",
                role = Role.Button,
            ),
        )
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = { Text("复制数值") },
                onClick = { copyText(numeric ?: text, "结果"); menuExpanded = false },
            )
            DropdownMenuItem(
                text = { Text("复制表达式") },
                onClick = { copyText(expression, "表达式"); menuExpanded = false },
            )
            if (onInsertBelow != null && !numeric.isNullOrBlank()) {
                DropdownMenuItem(
                    text = { Text("在下一行插入该值") },
                    onClick = { menuExpanded = false; onInsertBelow() },
                )
            }
        }
    }
}

@Composable
private fun Readout(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clickable(
                onClick = onClick,
                onClickLabel = "复制$label",
                role = Role.Button,
            )
            .padding(vertical = AppDimens.space8),
    ) {
        Text(label, style = AppType.micro, color = AppPalette.textMuted)
        Text(value, style = AppType.telemetry, color = AppPalette.l1Ok, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalculatorScreen(
    port: CalculatorPort,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onMessage: (String) -> Unit = {},
    draft: DraftPort? = null,
) {
    // S2-2：状态承载收敛至 ViewModel（配置变更 / 杀进程经 SavedStateHandle 恢复）。
    val vm: CalculatorViewModel = viewModel(factory = CalculatorViewModel.factory(port, draft))

    // 只读订阅（T2：VM 只曝只读 StateFlow）。
    val lines by vm.lines.collectAsStateWithLifecycle()
    val fieldValues by vm.fieldValues.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val focused by vm.focused.collectAsStateWithLifecycle()
    val readerMode by vm.readerMode.collectAsStateWithLifecycle()
    val pendingDelete by vm.pendingDelete.collectAsStateWithLifecycle()
    val pendingClear by vm.pendingClear.collectAsStateWithLifecycle()
    val pendingFission by vm.pendingFission.collectAsStateWithLifecycle()
    val fissionNotice by vm.fissionNotice.collectAsStateWithLifecycle()
    val focusTarget by vm.focusTarget.collectAsStateWithLifecycle()
    val saveError by vm.saveError.collectAsStateWithLifecycle()

    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focusRequesters = remember { mutableMapOf<Int, FocusRequester>() }

    // ---- 副作用编排（scope 绑定组合，离屏取消）----
    // 草稿恢复：读持久化内容覆盖示例（首启/恢复时 userEdited 仍为 false 才生效）。
    LaunchedEffect(Unit) {
        if (draft == null) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { runCatching { draft.read() }.getOrNull() } ?: return@LaunchedEffect
        vm.restoreFromDraft(saved)
    }
    // 删块两段式确认超时（2500ms）自动撤销待删态。
    LaunchedEffect(pendingDelete) {
        val p = pendingDelete
        if (p != null) {
            delay(2500)
            if (vm.pendingDelete.value == p) vm.clearPendingDelete()
        }
    }
    // 裂变后焦点落点生效（收敛到最后一个新块行尾）。
    LaunchedEffect(focusTarget) {
        if (focusTarget in fieldValues.indices) {
            focusRequesters[focusTarget]?.requestFocus()
            vm.consumeFocusTarget()
        }
    }
    // 草稿保存失败升为可见提示（不静默蒸发）。
    LaunchedEffect(saveError) {
        saveError?.let { onMessage(it); vm.clearSaveError() }
    }

    val validCount = results.count { it?.ok == true }
    val lastAns = results.lastOrNull { it?.ok == true && !it.numeric.isNullOrBlank() }?.numeric ?: "—"
    val total = results.mapNotNull { it?.numeric?.toBigDecimalOrNull() }
        .fold(BigDecimal.ZERO) { acc, value -> acc.add(value) }
        .stripTrailingZeros()
        .toPlainString()

    fun copyText(text: String, label: String) {
        clipboard.setText(AnnotatedString(text))
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onMessage("已复制$label")
    }

    // 纸面文本：`[公式] = [结果]` 逐行拼接（全纸复制 / Reader 共用）。
    fun paperText(): String = lines.mapIndexed { idx, t ->
        if (t.isEmpty()) "" else {
            val v = results.getOrNull(idx)
            val r = when {
                v == null -> ""
                v.ok -> v.numeric ?: v.text.orEmpty()
                else -> v.errorCode.orEmpty()
            }
            if (r.isEmpty()) t else "$t = $r"
        }
    }.joinToString("\n")

    var ghost by remember { mutableStateOf(TextFieldValue("")) }
    val ghostFocus = remember { FocusRequester() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        PageHeader(
            showMenu = !showBack,
            title = "草稿计算台",
            // 短副标题：原「逐块输入即出结果 · 点结果复制数值」被顶部动作钮挤压换行断字。
            subtitle = "逐块输入即出结果",
            showBack = showBack,
            actions = {
                // 文字钮替代图标：「复制」与「只读视图」原先同用 List 字形（同形不同义）。
                TextButton(onClick = { copyText(paperText(), "整张草稿") }) {
                    Text("复制", style = AppType.compact, color = AppPalette.onSurfaceVariant)
                }
                IconButton(onClick = { vm.requestClear() }) {
                    Icon(Icons.Filled.Delete, contentDescription = "清空草稿", tint = AppPalette.onSurfaceVariant)
                }
                IconButton(onClick = { vm.setReaderMode(!readerMode) }) {
                    Icon(
                        if (readerMode) Icons.Filled.Edit else Icons.AutoMirrored.Filled.List,
                        contentDescription = if (readerMode) "返回编辑" else "只读视图",
                        tint = if (readerMode) AppPalette.l1Info else AppPalette.onSurfaceVariant,
                    )
                }
            },
        )
        // 两行帮助合并为一行（原占近 1/4 屏头部）。
        Text("ans + 50 引用上一成功块 · 多行粘贴按行裂变，>30 行需确认", style = AppType.micro, color = AppPalette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (readerMode) Text("正在只读浏览", style = AppType.micro, color = AppPalette.l1Info)

        if (readerMode) {
            SelectionContainer {
                Text(paperText(), style = AppType.body, color = AppPalette.onSurface, modifier = Modifier.padding(vertical = AppDimens.space16))
            }
        } else {
            CalcAccessoryBar(onInsert = { snippet ->
                vm.insertAtCursor(focused.coerceIn(0, fieldValues.lastIndex.coerceAtLeast(0)), snippet)
            })
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val availPx = constraints.maxWidth - with(density) { AppDimens.space168.toPx() }
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space8)) {
                    for (i in fieldValues.indices) {
                        val rowFocus = remember { FocusRequester() }
                        focusRequesters[i] = rowFocus
                        val view = results.getOrNull(i)
                        val requester = remember(i) { BringIntoViewRequester() }
                        val resultText = if (view?.ok == true) view.text.orEmpty() else null
                        var twoLine by remember(i) { mutableStateOf(false) }
                        if (resultText != null) {
                            val gapPx = with(density) { AppDimens.space12.toPx() }
                            val formulaPx = remember(lines[i]) {
                                textMeasurer.measure(AnnotatedString(lines[i]), style = AppType.body).size.width.toFloat()
                            }
                            val resultPx = remember(resultText) {
                                textMeasurer.measure(AnnotatedString(resultText), style = AppType.telemetry).size.width.toFloat()
                            }
                            LaunchedEffect(resultText, formulaPx) {
                                twoLine = if (twoLine) {
                                    formulaPx + gapPx + resultPx < availPx * 0.75f
                                } else {
                                    formulaPx + gapPx + resultPx > availPx * 0.95f
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .background(if (focused == i) AppPalette.surfaceRaised else Color.Transparent)
                                .padding(vertical = AppDimens.space6)
                                .bringIntoViewRequester(requester),
                        ) {
                            Box(
                                Modifier
                                    .width(AppDimens.space2)
                                    .fillMaxHeight()
                                    .background(if (focused == i) AppPalette.l1Info else Color.Transparent),
                            )
                            var acc by remember(i) { mutableStateOf(0f) }
                            Box(
                                modifier = Modifier
                                    .width(AppDimens.space28)
                                    .fillMaxHeight()
                                    .pointerInput(i) {
                                        detectHorizontalDragGestures(
                                            onDragStart = { acc = 0f },
                                            onHorizontalDrag = { _, delta ->
                                                acc += delta
                                                if (acc > 30f && fieldValues[i].text.isNotEmpty()) {
                                                    vm.clearRow(i)
                                                    acc = 0f
                                                }
                                            },
                                        )
                                    },
                            ) {
                                Text(
                                    "%02d".format(i + 1),
                                    style = AppType.micro,
                                    color = if (view != null && !view.ok) AppPalette.danger else AppPalette.textMuted,
                                    modifier = Modifier
                                        .width(AppDimens.space24)
                                        .fillMaxHeight()
                                        .wrapContentHeight(Alignment.CenterVertically)
                                        .clickable { rowFocus.requestFocus() },
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Spacer(Modifier.width(AppDimens.space8))
                            BasicTextField(
                                value = fieldValues[i],
                                onValueChange = { vm.onValueChange(i, it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(rowFocus)
                                    .onFocusChanged {
                                        if (it.isFocused) vm.setFocused(i)
                                        // 失焦回行首：长表达式前缀重新可见（原失焦停在尾部，前缀永久不可见）。
                                        else vm.resetRowScroll(i)
                                    }
                                    .onPreviewKeyEvent { e: KeyEvent ->
                                        val nk = e.nativeKeyEvent
                                        if (nk.action == android.view.KeyEvent.ACTION_DOWN &&
                                            nk.keyCode == android.view.KeyEvent.KEYCODE_DEL &&
                                            fieldValues[i].text.isEmpty() && fieldValues.size > 1
                                        ) {
                                            if (pendingDelete == i) vm.removeBlock(i) else vm.togglePendingDelete(i)
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                textStyle = AppType.body.copy(color = AppPalette.onSurface),
                                singleLine = true,
                                keyboardOptions = KbOptions(imeAction = ImeAction.Next),
                                cursorBrush = SolidColor(AppPalette.l1Info),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (fieldValues[i].text.isEmpty()) {
                                            Text("// 输入公式或单位换算…", style = AppType.micro, color = AppPalette.textMuted)
                                        }
                                        inner()
                                    }
                                },
                            )
                            Spacer(Modifier.width(AppDimens.space8))
                            // 行内操作收敛：TextButton 的最小尺寸/内边距过重，改轻量文字钮。
                            if (fieldValues[i].text.isNotEmpty()) {
                                Text(
                                    "清空", style = AppType.compact, color = AppPalette.textMuted,
                                    modifier = Modifier.clickable { vm.clearRow(i) }.padding(horizontal = AppDimens.space4),
                                )
                            }
                            Text(
                                "粘贴", style = AppType.compact, color = AppPalette.textMuted,
                                modifier = Modifier.clickable { vm.commitRaw(i, clipboard.getText()?.text ?: return@clickable) }.padding(horizontal = AppDimens.space4),
                            )
                            Box(contentAlignment = Alignment.CenterEnd, modifier = Modifier.widthIn(min = AppDimens.space72, max = AppDimens.space140)) {
                                when {
                                    view == null -> Text("·", style = AppType.micro, color = AppPalette.textMuted)
                                    view.ok -> if (twoLine) {
                                        Text("= …", style = AppType.micro, color = AppPalette.textMuted, maxLines =1)
                                    } else {
                                        ResultValueText(
                                            text = resultText ?: "",
                                            numeric = view.numeric,
                                            expression = lines[i],
                                            copyText = { value, label -> copyText(value, label) },
                                            onInsertBelow = {
                                                val n = view.numeric
                                                if (n != null) vm.insertValueBelow(i, n)
                                            },
                                        )
                                    }
                                    else -> Column(horizontalAlignment = Alignment.End) {
                                        Text(view.errorCode ?: "ERROR", style = AppType.micro, color = AppPalette.danger, maxLines = 1)
                                        Text(view.message ?: "输入有误", style = AppType.micro, color = AppPalette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable {
                                            val m = Regex("Line (\\d+)").find(view.errorCode.orEmpty() + " " + view.message.orEmpty())
                                            val root = m?.groupValues?.get(1)?.toIntOrNull()?.minus(1)
                                            vm.setFocused(if (root != null && root in fieldValues.indices) root else i)
                                            vm.clearPendingDelete()
                                            scope.launch { requester.bringIntoView() }
                                        })
                                        val suggestion = view.suggestion
                                        if (suggestion != null) {
                                            Text(suggestion, style = AppType.micro, color = AppPalette.l2Warn, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { vm.setFocused(i) })
                                        }
                                        if (view.candidates.isNotEmpty()) {
                                            Text("候选：${view.candidates.joinToString(" / ")}", style = AppType.micro, color = AppPalette.l2Warn, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { vm.setFocused(i) })
                                        }
                                    }
                                }
                            }
                            if (fieldValues.size > 1) {
                                if (pendingDelete == i) {
                                    TextButton(onClick = { vm.removeBlock(i) }) {
                                        Text("再按一次删除", style = AppType.micro, color = AppPalette.danger)
                                    }
                                } else {
                                    IconButton(onClick = { vm.togglePendingDelete(i) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "删除第 ${i + 1} 行", tint = AppPalette.danger)
                                    }
                                }
                            }
                        }
                        if (view != null && !view.ok) {
                            Box(Modifier.fillMaxWidth().height(AppDimens.space2).background(AppPalette.danger).padding(start = AppDimens.space36))
                        }
                        if (twoLine && view?.ok == true && resultText != null) {
                            ResultValueText(
                                text = resultText, numeric = view.numeric, expression = lines[i],
                                copyText = { value, label -> copyText(value, label) },
                                onInsertBelow = {
                                    val n = view.numeric
                                    if (n != null) vm.insertValueBelow(i, n)
                                },
                                modifier = Modifier.fillMaxWidth().padding(start = AppDimens.space34),
                            )
                        }
                        AppDivider()
                    }
                    // ghost 常驻块：末尾恒有一个未落账的空行，键入即提交为新块。
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("%02d".format(fieldValues.size + 1), style = AppType.micro, color = AppPalette.textMuted, modifier = Modifier.width(AppDimens.space24).padding(start = AppDimens.space2), textAlign = TextAlign.Center)
                        Spacer(Modifier.width(AppDimens.space8))
                        BasicTextField(
                            value = ghost,
                            onValueChange = { g ->
                                if (g.composition != null) { ghost = g; return@BasicTextField }
                                val text = g.text.replace("\n", "")
                                if (text.isNotEmpty()) {
                                    vm.appendLine(text)
                                    ghost = TextFieldValue("")
                                } else {
                                    ghost = g
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(ghostFocus)
                                .onFocusChanged { if (it.isFocused) vm.setFocused(fieldValues.size) },
                            textStyle = AppType.body.copy(color = AppPalette.onSurface),
                            singleLine = true,
                            keyboardOptions = KbOptions(imeAction = ImeAction.Done),
                            cursorBrush = SolidColor(AppPalette.l1Info),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (ghost.text.isEmpty()) Text("// 新行", style = AppType.micro, color = AppPalette.textMuted)
                                    inner()
                                }
                            },
                        )
                    }
                    Spacer(Modifier.fillMaxWidth().height(AppDimens.space24).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { ghostFocus.requestFocus() })
                }
            }
        }

        val notice = fissionNotice
        if (notice != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(notice, style = AppType.micro, color = AppPalette.l1Info, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.undo() }) { Text("撤销", color = AppPalette.l1Info) }
                TextButton(onClick = { vm.dismissFissionNotice() }) { Text("知道了", color = AppPalette.textMuted) }
            }
            AppDivider()
        }

        AppDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8), modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space8)) {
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
            onDismissRequest = { vm.cancelFission() },
            title = { Text("批量创建计算块") },
            text = { Text("检测到 ${incoming.size} 行文本，是否批量创建为 ${incoming.size} 个计算块？") },
            confirmButton = { TextButton(onClick = { vm.confirmFission() }) { Text("创建") } },
            dismissButton = { TextButton(onClick = { vm.cancelFission() }) { Text("取消") } },
        )
    }

    // 纸面清空：二次确认后整张草稿归零（不可撤销需确认）。
    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { vm.cancelPendingClear() },
            title = { Text("清空草稿") },
            text = { Text("整张草稿将归零，此操作不可撤销。") },
            confirmButton = { TextButton(onClick = { vm.applyPendingClear() }) { Text("清空") } },
            dismissButton = { TextButton(onClick = { vm.cancelPendingClear() }) { Text("取消") } },
        )
    }
}

// 计算器子页：草稿计算台（对齐 lib/ui/calculator_page.dart 的纸面模型）。
// S2-2 重写：状态承载收敛至 CalculatorViewModel（SavedStateHandle 进程恢复 + 草稿二级真相源），
// 本文件只订阅只读 StateFlow 并调用 UDF 方法；告别裸 remember 状态承载（G1）。
package com.goodhub.goodtools

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions as KbOptions
import androidx.compose.ui.geometry.Offset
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
import com.goodhub.goodtools.ui.primitives.CollapsibleBlockShell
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

/** 结果值文本：单击复制无损 numeric，长按操作菜单（弹性槽位 T4 口径）。
 *  展示走智能精度（截 6 位去尾零），复制仍给无损值——显示与数据分离，不落账。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultValueText(
    text: String,
    numeric: String?,
    expression: String,
    copyText: (String, String) -> Unit,
    onInsertBelow: (() -> Unit)? = null,
    onDeleteRow: (() -> Unit)? = null,
    /** 工作页结果英雄轨（安静纸面 spec §3.2）：resultHero 28sp；列表/摘要不传。 */
    hero: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Text(
            // 无等号（2026-11-14 用户裁决）：结果行的位置/字重已表达结论层，不再复算式记号。
            prettyNumber(text),
            style = if (hero) AppType.resultHero else AppType.resultValue,
            color = AppPalette.onSurface,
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
            if (onDeleteRow != null) {
                DropdownMenuItem(
                    text = { Text("删除本行", color = AppPalette.danger) },
                    onClick = { menuExpanded = false; onDeleteRow.invoke() },
                )
            }
        }
    }
}

/** 展示层智能精度：小数截 6 位去尾零；「数值+单位」形态只截数值前缀保留单位；
 *  非数值原文返回。复制通道不受影响（无损 numeric）。 */
private fun prettyNumber(raw: String): String {
    val m = Regex("^([-+]?\\d*\\.?\\d+(?:[eE][-+]?\\d+)?)(.*)$").find(raw.trim()) ?: return raw
    val numPart = m.groupValues[1]
    val suffix = m.groupValues[2]
    val d = numPart.toDoubleOrNull() ?: return raw
    if (!d.isFinite()) return raw
    val trimmed = java.math.BigDecimal(numPart)
        .setScale(6, java.math.RoundingMode.DOWN)
        .stripTrailingZeros()
        .toPlainString()
        .removeSuffix(".0")
    return "$trimmed$suffix"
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
        Text(value, style = AppType.telemetry, color = AppPalette.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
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
    val scope = rememberCoroutineScope()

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
    // 裂变/插入后焦点落点：安静纸面改版后列表行为只读账本（无可聚焦输入框），焦点语义由
    // 工作页自身承接（CalcBlockEditor 进入即聚焦本块输入，键 index 变更亦重聚焦）。
    // 屏级 requestFocus 作用于未挂载的 FocusRequester 会抛 IllegalStateException
    //（真机 crash 实录 2026-12-21，dropbox 五连崩）——此处只消费落点，不再代请求焦点。
    LaunchedEffect(focusTarget) {
        if (focusTarget != -1) vm.consumeFocusTarget()
    }
    // 草稿保存失败升为可见提示（不静默蒸发）。
    LaunchedEffect(saveError) {
        saveError?.let { onMessage(it); vm.clearSaveError() }
    }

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

    // 全屏工作页路由（2026-11-14 用户裁决）：非空 = 正在编辑该块——列表页=结论世界（纯账本），
    // 工作页=过程世界（输入+快捷键+结果）。行点击进入，返回/完成回列表。
    var editing by remember { mutableStateOf<Int?>(null) }
    BackHandler(enabled = editing != null) { editing = null }

    // 安静纸面 spec §3.2：工作页全屏（无外层滚动），列表页才是滚动账本。
    val editIdx = editing?.takeIf { it in fieldValues.indices }
    if (!readerMode && editIdx != null) {
        CalcBlockEditor(
            index = editIdx,
            fieldValue = fieldValues[editIdx],
            view = results.getOrNull(editIdx),
            expression = lines.getOrElse(editIdx) { "" },
            prevAns = results.getOrNull(editIdx - 1)
                ?.takeIf { it.ok && !it.numeric.isNullOrBlank() }?.numeric,
            hasPrev = editIdx > 0,
            hasNext = editIdx < fieldValues.lastIndex,
            onValueChange = { vm.onValueChange(editIdx, it) },
            onClear = { vm.clearRow(editIdx) },
            onInsert = { vm.insertAtCursor(editIdx, it) },
            onInsertBelow = {
                val n = results.getOrNull(editIdx)?.numeric
                if (n != null) vm.insertValueBelow(editIdx, n)
            },
            onPrev = { editing = editIdx - 1; vm.setFocused(editIdx - 1) },
            onNext = { editing = editIdx + 1; vm.setFocused(editIdx + 1) },
            onEnterBlock = { vm.onEnter(editIdx) },
            onBackspaceAtPrev = { vm.onBackspaceAtStart(editIdx) },
            onClose = { editing = null },
            copyText = { value, label -> copyText(value, label) },
        )
    } else {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        PageHeader(
            showMenu = !showBack,
            title = "草稿计算台",
            showBack = showBack,
            actions = {
                // 安静纸面 spec §3.1：单行页头——三按钮收敛进溢出菜单。
                var menuOpen by remember { mutableStateOf(false) }
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多操作", tint = AppPalette.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("复制整张草稿") }, onClick = { menuOpen = false; copyText(paperText(), "整张草稿") })
                    DropdownMenuItem(text = { Text("清空草稿") }, onClick = { menuOpen = false; vm.requestClear() })
                    DropdownMenuItem(text = { Text(if (readerMode) "退出只读视图" else "只读视图") }, onClick = { menuOpen = false; vm.setReaderMode(!readerMode) })
                }
            },
        )
        if (readerMode) Text("正在只读浏览", style = AppType.micro, color = AppPalette.l1Info)

        if (readerMode) {
            SelectionContainer {
                Text(paperText(), style = AppType.body, color = AppPalette.onSurface, modifier = Modifier.padding(vertical = AppDimens.space16))
            }
        } else {
            // 列表页（纯账本）：无输入工具，行点击进全屏工作页；左滑删除两段确认。
            // 区块布局（2026-11-14 用户裁决）：每行升级为「区块」——输入行 + 结果/错误独立行，
            // 块体随内容生长（结果出现即多一行，长表达式/多候选不挤右缘）。
            // 旧「右缘定宽结果列 + twoLine 测量迟滞」机器整体拆除。
            // P1b 删除收合：块被满滑删除后容器高度平滑收合（下补不再瞬跳）。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(tween(200))
                    .padding(vertical = AppDimens.space8),
            ) {
                    for (i in fieldValues.indices) {
                        val view = results.getOrNull(i)
                        val requester = remember(i) { BringIntoViewRequester() }
                        val resultText = if (view?.ok == true) view.text.orEmpty() else null
                        // 列表行（纯账本）：只读公式展示 + 行尾结果主角 + 左滑两段删除；
                        // 点击进全屏工作页。行内不再有输入/展开态。
                        CollapsibleBlockShell(
                            expanded = false,
                            onToggle = { editing = i; vm.setFocused(i) },
                            onDelete = { vm.removeBlock(i) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewRequester(requester),
                            header = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        // 账本行密度条款（安静纸面 spec §3.1）：最小 56dp 触控目标
                                        // + 上下对称距——高度达标后滑动起手才不易歪斜误触。
                                        .heightIn(min = AppDimens.space56)
                                        .height(IntrinsicSize.Min)
                                        .padding(top = AppDimens.space12, bottom = AppDimens.space12),
                                ) {
                                    Box(
                                        Modifier
                                            .width(AppDimens.space2)
                                            .fillMaxHeight()
                                            // P2 行语义色条：错误 danger ＞ 注释·分节行 muted ＞
                                            // ans 引用块 info，其余透明（安静纸面不留色）。
                                            .background(
                                                when {
                                                    view != null && !view.ok -> AppPalette.danger
                                                    CalculatorPort.isCommentLine(fieldValues[i].text) -> AppPalette.textMuted
                                                    CalculatorPort.usesAnsRef(fieldValues[i].text) -> AppPalette.l1Info
                                                    else -> Color.Transparent
                                                },
                                            ),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(AppDimens.space28)
                                            .fillMaxHeight(),
                                    ) {
                                        Text(
                                            "%02d".format(i + 1),
                                            style = AppType.micro,
                                            color = if (view != null && !view.ok) AppPalette.danger else AppPalette.textMuted,
                                            modifier = Modifier
                                                .width(AppDimens.space24)
                                                .fillMaxHeight()
                                                .wrapContentHeight(Alignment.CenterVertically),
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                    Spacer(Modifier.width(AppDimens.space8))
                                    // 纯展示 Text（非 TextField）：只读账本不吃点击事件，
                                    // 行点击穿透到壳 → 进工作页。
                                    if (fieldValues[i].text.isEmpty()) {
                                        Text(
                                            "// 空块 · 点击开始计算",
                                            style = AppType.micro,
                                            color = AppPalette.textMuted,
                                            modifier = Modifier.weight(1f),
                                        )
                                    } else {
                                        Text(
                                            fieldValues[i].text,
                                            // P2：注释·分节行全宽纯文本弱化展示（不求值，同 evalLine 口径）。
                                            style = AppType.blockInput.copy(
                                                color = if (CalculatorPort.isCommentLine(fieldValues[i].text)) {
                                                    AppPalette.textMuted
                                                } else {
                                                    AppPalette.onSurfaceVariant
                                                },
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            // 有结果时让公式自然收窄，剩余宽度交 Leader Dots（§4）。
                                            modifier = if (resultText != null) Modifier.weight(1f, fill = false) else Modifier.weight(1f),
                                        )
                                    }
                                    // 行尾结果主角（账本右缘轴）；出错行让位错误码（danger）。
                                    when {
                                        pendingDelete == i -> Text("再按一次删除", style = AppType.micro, color = AppPalette.danger)
                                        view != null && !view.ok -> Text(
                                            view.errorCode ?: "ERROR",
                                            style = AppType.micro,
                                            color = AppPalette.danger,
                                            maxLines = 1,
                                            modifier = Modifier.padding(start = AppDimens.space8),
                                        )
                                        resultText != null -> {
                                            LeaderDots(modifier = Modifier.weight(1f))
                                            Text(
                                                prettyNumber(resultText),
                                                style = AppType.resultValue,
                                                color = AppPalette.onSurface,
                                                maxLines = 1,
                                                modifier = Modifier.padding(start = AppDimens.space8),
                                            )
                                        }
                                    }
                                }
                            },
                        )
                        // 逐行 hairline 退役（安静纸面 spec §3.1）：留白即分隔，纸面不留表格线。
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
                                    // 建块即进工作页：新块序号 = 追加前块数。
                                    editing = fieldValues.size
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
                            textStyle = AppType.blockInput.copy(color = AppPalette.onSurface),
                            singleLine = true,
                            keyboardOptions = KbOptions(imeAction = ImeAction.Done),
                            cursorBrush = SolidColor(AppPalette.l1Info),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (ghost.text.isEmpty()) Text("+ 新建计算块", style = AppType.micro, color = AppPalette.textMuted)
                                    inner()
                                }
                            },
                        )
                    }
                    Spacer(Modifier.fillMaxWidth().height(AppDimens.space24).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { ghostFocus.requestFocus() })
            }
        }

        val notice = fissionNotice
        if (notice != null) {
            // 满滑即删配套（2026-11-15 裁决 b）：撤销横幅 5 秒自动消失（UndoNoticeBar）。
            UndoNoticeBar(
                message = notice,
                onUndo = { vm.undo() },
                onTimeout = { vm.dismissFissionNotice() },
            )
            AppDivider()
        }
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

/** 全屏工作页（块编辑器）：输入 + 快捷键条 + 结果行 + 上下块切换；
 *  顶部携带上一块 ans 上下文（ans 引用链的工作流底线）。列表页保持纯账本。 */
/** Leader Dots（账本行公式↔结果之间的点线，calculator-blocks.md §4）：等距圆点填充剩余宽度。 */
@Composable
private fun LeaderDots(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = AppDimens.leaderDot.toPx() / 2
        val gap = AppDimens.leaderGap.toPx()
        val y = size.height / 2
        var x = 0f
        while (x + 2 * r <= size.width) {
            drawCircle(color = AppPalette.textMuted, radius = r, center = Offset(x + r, y))
            x += 2 * r + gap
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CalcBlockEditor(
    index: Int,
    fieldValue: TextFieldValue,
    view: CalcView?,
    expression: String,
    prevAns: String?,
    hasPrev: Boolean,
    hasNext: Boolean,
    onValueChange: (TextFieldValue) -> Unit,
    onClear: () -> Unit,
    onInsert: (String) -> Unit,
    onInsertBelow: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    /** P2：回车（imeAction 与物理键盘统一入口）= 中段拆块 / 行尾跳块 / 末块新建。 */
    onEnterBlock: () -> Unit,
    /** P2：行头退格（物理键盘）= 并入上一块。 */
    onBackspaceAtPrev: () -> Unit,
    onClose: () -> Unit,
    copyText: (String, String) -> Unit,
) {
    val rowFocus = remember { FocusRequester() }
    LaunchedEffect(index) { rowFocus.requestFocus() }
    val resultText = if (view?.ok == true) view.text.orEmpty() else null

    // 安静纸面 spec §3.2：全屏工作页——输入居上，结果/快捷键/切换贴底。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        // 页头：返回 + 块号 + 上一块 ans 上下文（引用链可见）。
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回列表", tint = AppPalette.onSurfaceVariant)
            }
            Text("块 %02d".format(index + 1), style = AppType.titleMedium, color = AppPalette.onSurface, modifier = Modifier.weight(1f))
            if (index > 0 && prevAns != null) {
                TelemetryText("上一块 ans = ${prettyNumber(prevAns)}")
            }
        }
        // 帮助文案住工作页（列表页不再常驻）。
        Text(
            "ans + 50 引用上一成功块 · 多行粘贴按行裂变，>30 行需确认",
            style = AppType.micro,
            color = AppPalette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = AppDimens.space16),
        )
        Spacer(Modifier.height(AppDimens.space24))
        // 输入行：workInput 22sp 主角。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        ) {
            Box(Modifier.width(AppDimens.space2).fillMaxHeight().background(AppPalette.l1Info))
            Text(
                "%02d".format(index + 1),
                style = AppType.micro,
                color = AppPalette.textMuted,
                modifier = Modifier
                    .width(AppDimens.space28)
                    .fillMaxHeight()
                    .wrapContentHeight(Alignment.CenterVertically),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.width(AppDimens.space8))
            BasicTextField(
                value = fieldValue,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(rowFocus)
                    .onPreviewKeyEvent { e ->
                        // P2 物理键盘路径：Enter 统一走拆块/跳块入口；行头 Backspace 合并上一块。
                        // （软键盘行头退格不派发删除事件，为已知不可达面——不做 zero-width hack。）
                        when {
                            e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) -> {
                                onEnterBlock(); true
                            }
                            e.type == KeyEventType.KeyDown && e.key == Key.Backspace &&
                                fieldValue.selection.start == 0 && fieldValue.text.isNotEmpty() -> {
                                onBackspaceAtPrev(); true
                            }
                            else -> false
                        }
                    },
                textStyle = AppType.workInput.copy(color = AppPalette.onSurface),
                singleLine = true,
                keyboardOptions = KbOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { onEnterBlock() }),
                cursorBrush = SolidColor(AppPalette.l1Info),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (fieldValue.text.isEmpty()) {
                            Text("// 输入公式或单位换算…", style = AppType.micro, color = AppPalette.textMuted)
                        }
                        inner()
                    }
                },
            )
            if (fieldValue.text.isNotEmpty()) {
                Text(
                    "清空", style = AppType.compact, color = AppPalette.textMuted,
                    modifier = Modifier.clickable(onClick = onClear).padding(horizontal = AppDimens.space4),
                )
            }
        }
        // 贴底推压：结果区 + 快捷键条 + 块间切换沉到键盘上方。
        Spacer(modifier = Modifier.weight(1f))
        // 结果行（resultHero 28sp，无等号）或错误详情（全宽）。
        when {
            view == null -> Unit
            view.ok && resultText != null -> ResultValueText(
                text = resultText,
                numeric = view.numeric,
                expression = expression,
                copyText = copyText,
                onInsertBelow = onInsertBelow,
                modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4),
                hero = true,
            )
            else -> Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4)) {
                Text(view.errorCode ?: "ERROR", style = AppType.micro, color = AppPalette.danger, maxLines = 1)
                Text(view.message ?: "输入有误", style = AppType.micro, color = AppPalette.textMuted)
                val suggestion = view.suggestion
                if (suggestion != null) {
                    Text(suggestion, style = AppType.micro, color = AppPalette.l2Warn)
                }
                if (view.candidates.isNotEmpty()) {
                    Text("候选：${view.candidates.joinToString(" / ")}", style = AppType.micro, color = AppPalette.l2Warn)
                }
            }
        }
        Spacer(Modifier.height(AppDimens.space12))
        // 快捷键条只属于工作页，贴键盘。
        CalcAccessoryBar(onInsert = onInsert)
        Spacer(Modifier.height(AppDimens.space12))
        // 块间切换：消返回摩擦（连续调多行的工作流）。
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextButton(enabled = hasPrev, onClick = onPrev) {
                Text("‹ 上一块", color = if (hasPrev) AppPalette.onSurfaceVariant else AppPalette.textMuted)
            }
            TextButton(onClick = onClose) {
                Text("完成", color = AppPalette.l1Info)
            }
            TextButton(enabled = hasNext, onClick = onNext) {
                Text("下一块 ›", color = if (hasNext) AppPalette.onSurfaceVariant else AppPalette.textMuted)
            }
        }
    }
}

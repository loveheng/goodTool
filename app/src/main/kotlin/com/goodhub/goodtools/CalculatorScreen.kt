// 计算器子页：草稿计算台（对齐 lib/ui/calculator_page.dart 的纸面模型）。
// 逐行输入即出结果，gutter 行号 + 聚焦竖条 + 内嵌结果槽 + 底部遥测汇总条。
// 本轮补齐 UI 差距（域内待办 #13）：
//   - IME Guard：composing 组合期绝对静默（不裂变判定 / 不触发重算），
//     选词确认后才入 committed 链（对齐 block_canvas.dart §2.2 铁律）；
//   - 粘贴裂变：含 `\n` 的输入/粘贴按行拆为 N 块（目标块取首行，其余依次
//     插入其后），>30 行弹确认，单次撤销整事务回滚（对齐 spec §3）。
// 裂变拆行/应用为纯函数（CalcFission），JVM 单测覆盖（CalcFissionTest）。
package com.goodhub.goodtools

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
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
                TextButton(
                    onClick = { onInsert(snippet) },
                    modifier = Modifier.height(36.dp),
                ) {
                    Text(label, style = AppType.micro, color = AppPalette.l1Info)
                }
            }
        }
        // 右缘渐隐：横滚内容被截断时给出「还有更多」的视觉提示（可滚动暗示）。
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(16.dp)
                .height(36.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, AppPalette.surface),
                    ),
                ),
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
            ),
        )
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = { Text("复制数值") },
                onClick = {
                    copyText(numeric ?: text, "结果")
                    menuExpanded = false
                },
            )
            DropdownMenuItem(
                text = { Text("复制表达式") },
                onClick = {
                    copyText(expression, "表达式")
                    menuExpanded = false
                },
            )
            if (onInsertBelow != null && !numeric.isNullOrBlank()) {
                DropdownMenuItem(
                    text = { Text("在下一行插入该值") },
                    onClick = {
                        menuExpanded = false
                        onInsertBelow()
                    },
                )
            }
        }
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
    // 示例播种（首启态）：用户一旦编辑即 userEdited=true，示例随编辑被覆盖/保存，
    // 恢复草稿后再清空也不会复活（saved=空串 → 单空行，不再播种）。
    val initialLines = listOf("1200 * 85%", "10 km to mi", "ans + 50", "0.1 + 0.2")
    // 显示态（含 composing 中间值）与提交态分离：IME Guard 的隔离缝。
    val vals = remember { mutableStateListOf<TextFieldValue>().apply { addAll(initialLines.map { TextFieldValue(it, TextRange(it.length)) }) } }
    val committed = remember { mutableStateListOf<String>().apply { addAll(initialLines) } }
    var userEdited by remember { mutableStateOf(false) }
    var readerMode by remember { mutableStateOf(false) }
    var focused by remember { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    // 弹性槽位引擎支撑：文本测量器与密度（结果槽宽度预算按 px 对比）。
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rowScrollScope = rememberCoroutineScope()

    // 裂变事务态：>30 行待确认、单次撤销快照、提示条、焦点落点。
    var pendingFission by remember { mutableStateOf<Pair<Int, List<String>>?>(null) }
    var undoSnapshot by remember { mutableStateOf<List<String>?>(null) }
    var fissionNotice by remember { mutableStateOf<String?>(null) }
    var focusTarget by remember { mutableIntStateOf(-1) }
    val focusRequesters = remember { mutableMapOf<Int, FocusRequester>() }

    // 实时求值 + 防抖：首帧立即求值，后续输入经 60ms 防抖避免高频求值卡顿
    // （对齐 calculator.md「实时求值与防抖」口径）。
    var results by remember { mutableStateOf(evaluateAll(committed, port)) }
    val committedKey = committed.joinToString("\n")
    LaunchedEffect(committedKey) {
        delay(60)
        results = evaluateAll(committed, port)
        // 草稿自动保存（防抖 600ms，全量覆盖式，对齐旧版 _scheduleSave）。
        // DEGRADE: 保存失败不打断输入流（输入流优先），[DEGRADE] 日志留痕。
        if (userEdited && draft != null) {
            delay(600)
            val content = committed.joinToString("\n")
            try {
                withContext(Dispatchers.IO) { draft.save(content) }
            } catch (e: Exception) {
                android.util.Log.w("[DEGRADE]", "草稿保存失败: ${e.message}")
                // 降级不静默：草稿丢了用户重进才发现全没，当场提示留存证据。
                onMessage("草稿自动保存失败：${e.message ?: "写入异常"}（当前内容请手动复制留存）")
            }
        }
    }

    // 草稿恢复在 rebuild 定义之后执行（见下方 applyDraftRestore）。
    val validCount = results.count { it?.ok == true }
    val lastAns = results.lastOrNull { it?.ok == true && !it.numeric.isNullOrBlank() }?.numeric ?: "—"
    // 仅累加可解析为十进制的数值行（单位换算等非数值行按语义不参与合计，不是容错兜底）。
    val total = results.mapNotNull { it?.numeric?.toBigDecimalOrNull() }
        .fold(BigDecimal.ZERO) { acc, value -> acc.add(value) }
        .stripTrailingZeros()
        .toPlainString()

    fun copyText(text: String, label: String) {
        clipboard.setText(AnnotatedString(text))
        // 点按结果 → 触觉震动（对齐 calculator.md 单手手势「点按结果大字 → 触觉反馈」）。
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onMessage("已复制$label")
    }

    /** 辅键条插入：在光标处插入符号片段并保留光标于片段之后（对齐 calculator.md Accessory Bar）。 */
    fun insertAtCursor(i: Int, snippet: String) {
        if (i !in vals.indices) return
        val current = vals[i]
        val sel = current.selection.start.coerceIn(0, current.text.length)
        val newText = current.text.replaceRange(sel, sel, snippet)
        vals[i] = current.copy(text = newText, selection = TextRange(sel + snippet.length), composition = null)
        committed[i] = newText
        userEdited = true
        focused = i
        focusRequesters[i]?.requestFocus()
    }

    fun rebuild(newLines: List<String>) {
        vals.clear()
        vals.addAll(newLines.map { TextFieldValue(it, TextRange(it.length)) })
        committed.clear()
        committed.addAll(newLines)
        if (focused >= newLines.size) focused = newLines.lastIndex.coerceAtLeast(0)
    }

    // 纸面文本：`[公式] = [结果]` 逐行拼接（全纸复制/Reader 共用，对齐旧版 _paperText）。
    fun paperText(): String = committed.mapIndexed { idx, t ->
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

    // 两段式删块：空块第一拍标记待删（按钮转「再按一次删除」），第二拍整块移除。
    var pendingDelete by remember { mutableStateOf<Int?>(null) }
    var pendingClear by remember { mutableStateOf(false) }
    LaunchedEffect(pendingDelete) {
        val p = pendingDelete
        if (p != null) {
            delay(2500)
            if (pendingDelete == p) pendingDelete = null
        }
    }
    fun removeBlock(i: Int) {
        if (vals.size <= 1) return
        // 删块也留撤销快照：非空块误删此前不可恢复（撤销快照原仅裂变事务写入）。
        undoSnapshot = committed.toList()
        fissionNotice = "已删除第 ${i + 1} 块"
        vals.removeAt(i)
        committed.removeAt(i)
        pendingDelete = null
        if (focused >= vals.size) focused = vals.lastIndex.coerceAtLeast(0)
        userEdited = true
    }

    // 括号配对（对齐旧版 BracketPairFormatter）：输入 ( 自动补 )；光标前已是 ) 再敲 ) 只跳过。
    fun applyBracketPairing(oldText: String, value: TextFieldValue): TextFieldValue {
        if (value.text.length != oldText.length + 1) return value
        var pos = 0
        while (pos < oldText.length && oldText[pos] == value.text[pos]) pos++
        val inserted = value.text[pos]
        return when {
            inserted == '(' -> {
                val t = value.text.substring(0, pos + 1) + ")" + value.text.substring(pos + 1)
                value.copy(text = t, selection = TextRange(pos + 1))
            }
            inserted == ')' && pos < oldText.length && oldText[pos] == ')' ->
                value.copy(text = oldText, selection = TextRange(pos + 1))
            else -> value
        }
    }

    // 草稿恢复：读持久化内容覆盖示例（\n 拆块）。从未保存过（null）= 首启，
    // 保持示例不落盘；已保存过空串 = 用户清空过，恢复为单空行——示例不再复活。
    LaunchedEffect(draft) {
        if (draft == null) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { runCatching { draft.read() }.getOrNull() } ?: return@LaunchedEffect
        if (userEdited) return@LaunchedEffect
        val lines = if (saved.isEmpty()) listOf("") else saved.split("\n")
        rebuild(lines)
        results = evaluateAll(committed, port)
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
        vals[i] = applyBracketPairing(committed[i], value)
        committed[i] = vals[i].text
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
        userEdited = true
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
            showMenu = !showBack,
            title = "草稿计算台",
            subtitle = "逐块输入即出结果 · 点结果复制数值",
            showBack = showBack,
            actions = {
                IconButton(onClick = {
                    copyText(paperText(), "整张草稿")
                }) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "全纸复制", tint = AppPalette.onSurfaceVariant)
                }
                IconButton(onClick = { pendingClear = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = "清空草稿", tint = AppPalette.onSurfaceVariant)
                }
                IconButton(onClick = { readerMode = !readerMode }) {
                    Icon(
                        if (readerMode) Icons.Filled.Edit else Icons.AutoMirrored.Filled.List,
                        contentDescription = if (readerMode) "返回编辑" else "只读视图",
                        // 选中态 tint：只读模式高亮，明示当前所处模式（图标语义相近防混淆）。
                        tint = if (readerMode) AppPalette.l1Info else AppPalette.onSurfaceVariant,
                    )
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
        if (readerMode) {
            Text("正在只读浏览", style = AppType.micro, color = AppPalette.l1Info)
        }

        if (readerMode) {
            SelectionContainer {
                Text(
                    paperText(),
                    style = AppType.body,
                    color = AppPalette.onSurface,
                    modifier = Modifier.padding(vertical = AppDimens.space16),
                )
            }
        } else {
            CalcAccessoryBar(onInsert = { snippet ->
                insertAtCursor(focused.coerceIn(0, vals.lastIndex.coerceAtLeast(0)), snippet)
            })
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // C8：沉降判定按整行可用宽（对齐旧版 TextPainter 整行口径），非固定槽位预算。
                val availPx = constraints.maxWidth - with(density) { 168.dp.toPx() }
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space8)) {
                for (i in vals.indices) {
                    val rowFocus = remember(i, vals.size) { FocusRequester() }
                    focusRequesters[i] = rowFocus
                    // 弹性槽位引擎（block_canvas §2.4 / todos T4）：结果文本宽度测量 +
                    // 95%/75% 迟滞沉降两行模式——超预算沉降为独立结果行（ellipsis 兜底
                    // 截断、复制取底层无损值），回落恢复单行，防临界抖动。
                    val view = results.getOrNull(i)
                    val requester = remember(i) { BringIntoViewRequester() }
                    val resultText = if (view?.ok == true) view.text.orEmpty() else null
                    var twoLine by remember(i) { mutableStateOf(false) }
                    if (resultText != null) {
                        val gapPx = with(density) { 12.dp.toPx() }
                        val formulaPx = remember(committed[i]) {
                            textMeasurer
                                .measure(AnnotatedString(committed[i]), style = AppType.body)
                                .size.width.toFloat()
                        }
                        val resultPx = remember(resultText) {
                            textMeasurer
                                .measure(AnnotatedString(resultText), style = AppType.telemetry)
                                .size.width.toFloat()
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
                        // 聚焦竖条：左缘 2dp 强调条铺满整行高度（对齐旧版 focusRail 形态）。
                        Box(
                            Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(if (focused == i) AppPalette.l1Info else Color.Transparent),
                        )
                        // 行首 gutter：行号点击聚焦该行；右滑清空当前行（隔离在 gutter，
                        // 不抢文本编辑手势）。
                        var acc by remember(i) { mutableStateOf(0f) }
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .fillMaxHeight()
                                .pointerInput(i) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { acc = 0f },
                                        onHorizontalDrag = { _, delta ->
                                            acc += delta
                                            if (acc > 30f && vals[i].text.isNotEmpty()) {
                                                vals[i] = TextFieldValue("", TextRange(0))
                                                committed[i] = ""
                                                acc = 0f
                                                userEdited = true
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
                                    .width(24.dp)
                                    .fillMaxHeight()
                                    .wrapContentHeight(Alignment.CenterVertically)
                                    .clickable { rowFocus.requestFocus() },
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(Modifier.width(AppDimens.space8))
                        BasicTextField(
                            value = vals[i],
                            onValueChange = { onValueChange(i, it) },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(rowFocus)
                                .onFocusChanged { if (it.isFocused) focused = i }
                                // C3 两段式删块：空块退格第一拍标记待删、第二拍整块移除
                                // （对齐旧版 _pendingDelete 双拍口径）。
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.Backspace &&
                                        vals[i].text.isEmpty() && vals.size > 1
                                    ) {
                                        if (pendingDelete == i) removeBlock(i) else pendingDelete = i
                                        true
                                    } else {
                                        false
                                    }
                                },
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
                        // 清空本行显式入口：右滑 gutter 手势的可见等价（双通道纪律，§4.8），
                        // 仅行有内容时出现，避免空行噪音。
                        if (vals[i].text.isNotEmpty()) {
                            TextButton(onClick = {
                                vals[i] = TextFieldValue("", TextRange(0))
                                committed[i] = ""
                                userEdited = true
                            }) {
                                Text("清空", style = AppType.micro, color = AppPalette.textMuted)
                            }
                        }
                        // 粘贴裂变显式入口：多行剪贴板拦截走裂变事务（禁静默并块）。
                        TextButton(onClick = { pasteWithFission(i) }) {
                            Text("粘贴", style = AppType.micro, color = AppPalette.textMuted)
                        }
                        Box(
                            contentAlignment = Alignment.CenterEnd,
                            modifier = Modifier.widthIn(min = 72.dp, max = 140.dp),
                        ) {
                            when {
                                view == null -> Text("·", style = AppType.micro, color = AppPalette.textMuted)
                                view.ok -> if (twoLine) {
                                    // 两行模式：行内槽收起为占位（结果移至下方独立行）。
                                    Text(
                                        "= …",
                                        style = AppType.micro,
                                        color = AppPalette.textMuted,
                                        maxLines = 1,
                                    )
                                } else {
                                    ResultValueText(
                                        text = resultText ?: "",
                                        numeric = view.numeric,
                                        expression = committed[i],
                                        copyText = { value, label -> copyText(value, label) },
                                        onInsertBelow = {
                                            val n = view.numeric
                                            if (n != null && vals.isNotEmpty()) {
                                                undoSnapshot = committed.toList()
                                                fissionNotice = null
                                                val at = (i + 1).coerceAtMost(vals.size)
                                                vals.add(at, TextFieldValue(n, TextRange(n.length)))
                                                committed.add(at, n)
                                                userEdited = true
                                                focused = at
                                                focusTarget = at
                                            }
                                        },
                                    )
                                }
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
                                        modifier = Modifier.clickable {
                                            // 点击错误提示 → 平滑滚动并聚焦根因行
                                            // （UPSTREAM_ERROR (Line N) 解析，对齐旧版 _onResultTap）。
                                            val m = Regex("Line (\\d+)").find(view.errorCode.orEmpty() + " " + view.message.orEmpty())
                                            val root = m?.groupValues?.get(1)?.toIntOrNull()?.minus(1)
                                            focused = if (root != null && root in vals.indices) root else i
                                            pendingDelete = null
                                            rowScrollScope.launch { requester.bringIntoView() }
                                        },
                                    )
                                    // 自愈提示：内核附带的 suggestion / candidates 直接呈现，
                                    // 不打断输入（对齐 calculator.md「双重纠错赋能」口径）。
                                    val suggestion = view.suggestion
                                    if (suggestion != null) {
                                        Text(
                                            suggestion,
                                            style = AppType.micro,
                                            color = AppPalette.l2Warn,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.clickable { focused = i },
                                        )
                                    }
                                    if (view.candidates.isNotEmpty()) {
                                        Text(
                                            "候选：${view.candidates.joinToString(" / ")}",
                                            style = AppType.micro,
                                            color = AppPalette.l2Warn,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        if (vals.size > 1) {
                            if (pendingDelete == i) {
                                TextButton(onClick = { removeBlock(i) }) {
                                    Text("再按一次删除", style = AppType.micro, color = AppPalette.danger)
                                }
                            } else {
                                IconButton(onClick = { pendingDelete = i }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "删除第 ${i + 1} 行", tint = AppPalette.danger)
                                }
                            }
                        }
                    }
                    // 行内下划线 danger：错误行在输入框下方铺一条危险色下划线（对齐
                    // calculator-blocks「行内下划线 danger + Gutter 行号标红」错误定位三件套）。
                    if (view != null && !view.ok) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(AppPalette.danger)
                                .padding(start = 36.dp),
                        )
                    }
                    // 两行模式结果行：独立行全宽展示（ellipsis 截断兜底），复制取无损值。
                    if (twoLine && view?.ok == true && resultText != null) {
                        ResultValueText(
                            text = resultText,
                            numeric = view.numeric,
                            expression = committed[i],
                            copyText = { value, label -> copyText(value, label) },
                            onInsertBelow = {
                                val n = view.numeric
                                if (n != null) {
                                    undoSnapshot = committed.toList()
                                    val at = (i + 1).coerceAtMost(vals.size)
                                    vals.add(at, TextFieldValue(n, TextRange(n.length)))
                                    committed.add(at, n)
                                    userEdited = true
                                    focused = at
                                    focusTarget = at
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(start = 34.dp),
                        )
                    }
                    AppDivider()
                }
                // ghost 常驻块（对齐旧版 BlockCanvas）：末尾恒有一个未落账的空行，
                // 键入任一字符即提交为新块并保持焦点；点空白区聚焦 ghost 拉键盘。
                var ghost by remember { mutableStateOf(TextFieldValue("")) }
                val ghostFocus = remember { FocusRequester() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "%02d".format(vals.size + 1),
                        style = AppType.micro,
                        color = AppPalette.textMuted,
                        modifier = Modifier.width(24.dp).padding(start = 2.dp),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.width(AppDimens.space8))
                    BasicTextField(
                        value = ghost,
                        onValueChange = { g ->
                            if (g.composition != null) {
                                ghost = g
                                return@BasicTextField
                            }
                            val text = g.text.replace("\n", "")
                            if (text.isNotEmpty()) {
                                committed.add(text)
                                vals.add(TextFieldValue(text, TextRange(text.length)))
                                ghost = TextFieldValue("")
                                userEdited = true
                                focused = vals.lastIndex
                                focusRequesters[vals.lastIndex]?.requestFocus()
                            } else {
                                ghost = g
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(ghostFocus)
                            .onFocusChanged { if (it.isFocused) focused = vals.size },
                        textStyle = AppType.body.copy(color = AppPalette.onSurface),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        cursorBrush = SolidColor(AppPalette.l1Info),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (ghost.text.isEmpty()) {
                                    Text(
                                        "// 新行",
                                        style = AppType.micro,
                                        color = AppPalette.textMuted,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
                // 空白命中聚焦 ghost（对齐旧版「点击列表空白拉键盘」）。
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                            ghostFocus.requestFocus()
                        },
                )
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

    // 纸面清空：二次确认后整张草稿归零（对齐旧版 _clearPaper——不可撤销需确认）。
    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("清空草稿") },
            text = { Text("整张草稿将归零，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingClear = false
                    rebuild(listOf(""))
                    undoSnapshot = null
                    fissionNotice = null
                    focused = 0
                    userEdited = true
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = false }) { Text("取消") }
            },
        )
    }
}

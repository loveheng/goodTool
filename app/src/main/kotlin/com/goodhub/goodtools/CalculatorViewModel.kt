// 计算器草稿台状态容器（S2-2 地基）：原 CalculatorScreen 内 `remember` 承载的全部工作态
// 收敛到此 ViewModel——进程重建（不保留活动 / 杀进程）经 SavedStateHandle 恢复，草稿为二级
// 真相源（DraftPort 异步落盘，恢复失败必提示，不静默蒸发）。UI 只经只读 StateFlow 订阅
// （T2），所有变更走本类方法（UDF / MVI）。纯内核求值与裂变事务零 Android 依赖，可 JVM 单测。
package com.goodhub.goodtools

import android.util.Log
import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.goodhub.goodtools.core.ports.CalcView
import com.goodhub.goodtools.core.ports.CalculatorPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 示例播种（首启态）：用户一旦编辑即 userEdited=true，示例随编辑被覆盖/保存。 */
private val SEED_LINES = listOf("1200 * 85%", "10 km to mi", "ans + 50", "0.1 + 0.2")

/** 逐行求值：上一成功行的 numeric 作为下一行的 ans。 */
private fun evaluateAll(lines: List<String>, port: CalculatorPort): List<CalcView?> {
    var ans: String? = null
    var upstreamFailure: Int? = null
    return lines.mapIndexed { idx, line ->
        val view = port.evalLine(line, ans = ans)
        if (view == null) {
            null
        } else if (view.ok) {
            if (!view.numeric.isNullOrBlank()) {
                ans = view.numeric
            }
            upstreamFailure = null
            view
        } else {
            // UPSTREAM_ERROR（calculator-blocks.md §2.1）：ans 链断且上游有失败行时，
            // 升级为指向根因行的 UPSTREAM_ERROR——禁止下游爆红却看不出根因行。
            val tagged = if (view.errorCode == "ANS_UNAVAILABLE" && upstreamFailure != null) {
                view.copy(
                    errorCode = "UPSTREAM_ERROR (Line $upstreamFailure)",
                    message = "ans 引用失败：上游第 $upstreamFailure 行计算失败，修复后本行自动恢复",
                )
            } else {
                view
            }
            upstreamFailure = idx + 1
            tagged
        }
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

/**
 * 计算器草稿台 ViewModel（S2-2 参考样板）：
 *  - 工作态（lines / results / readerMode / userEdited / focused）经 SavedStateHandle 持久化，
 *    配置变更与杀进程双路径可恢复；
 *  - 草稿为二级真相源，经 DraftPort 异步落盘，恢复失败升为可见提示（不静默蒸发）；
 *  - 异步 I/O 一律走 viewModelScope + Dispatchers.IO，告别裸 Handler（G1）。
 */
class CalculatorViewModel(
    private val port: CalculatorPort,
    private val draft: DraftPort?,
    savedStateHandle: SavedStateHandle?,
) : ViewModel() {

    private object Keys {
        const val LINES = "calc.lines"
        const val READER = "calc.readerMode"
        const val EDITED = "calc.userEdited"
        const val FOCUS = "calc.focused"
    }

    private val restoredLines: List<String>? = savedStateHandle?.get<List<String>>(Keys.LINES)

    private val _lines = MutableStateFlow(restoredLines ?: SEED_LINES)
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    // 编辑器态（含 selection/composition）由 lines 派生重建；不单独持久化（可从 lines 重建）。
    private val _fieldValues = MutableStateFlow(
        _lines.value.map { TextFieldValue(it, TextRange(it.length)) },
    )
    val fieldValues: StateFlow<List<TextFieldValue>> = _fieldValues.asStateFlow()

    private val _results = MutableStateFlow(evaluateAll(_lines.value, port))
    val results: StateFlow<List<CalcView?>> = _results.asStateFlow()

    private val _readerMode = MutableStateFlow(savedStateHandle?.get<Boolean>(Keys.READER) ?: false)
    val readerMode: StateFlow<Boolean> = _readerMode.asStateFlow()

    private val _userEdited = MutableStateFlow(savedStateHandle?.get<Boolean>(Keys.EDITED) ?: false)
    val userEdited: StateFlow<Boolean> = _userEdited.asStateFlow()

    private val _focused = MutableStateFlow(
        savedStateHandle?.get<Int>(Keys.FOCUS)?.coerceIn(0, _lines.value.lastIndex.coerceAtLeast(0)) ?: 0,
    )
    val focused: StateFlow<Int> = _focused.asStateFlow()

    // ---- 瞬态（不持久化）----
    private val _pendingDelete = MutableStateFlow<Int?>(null)
    val pendingDelete: StateFlow<Int?> = _pendingDelete.asStateFlow()
    private val _pendingClear = MutableStateFlow(false)
    val pendingClear: StateFlow<Boolean> = _pendingClear.asStateFlow()
    private val _pendingFission = MutableStateFlow<Pair<Int, List<String>>?>(null)
    val pendingFission: StateFlow<Pair<Int, List<String>>?> = _pendingFission.asStateFlow()
    private val _undoSnapshot = MutableStateFlow<List<String>?>(null)
    val undoSnapshot: StateFlow<List<String>?> = _undoSnapshot.asStateFlow()
    private val _fissionNotice = MutableStateFlow<String?>(null)
    val fissionNotice: StateFlow<String?> = _fissionNotice.asStateFlow()
    private val _focusTarget = MutableStateFlow(-1)
    val focusTarget: StateFlow<Int> = _focusTarget.asStateFlow()
    private val _saveError = MutableStateFlow<String?>(null)
    val saveError: StateFlow<String?> = _saveError.asStateFlow()

    private var saveJob: Job? = null

    init {
        // 持久化关键状态到 SavedStateHandle（进程重建双路径恢复，轻量写仅在变更时落盘）。
        if (savedStateHandle != null) {
            viewModelScope.launch { _lines.collect { savedStateHandle[Keys.LINES] = it } }
            viewModelScope.launch { _readerMode.collect { savedStateHandle[Keys.READER] = it } }
            viewModelScope.launch { _userEdited.collect { savedStateHandle[Keys.EDITED] = it } }
            viewModelScope.launch { _focused.collect { savedStateHandle[Keys.FOCUS] = it } }
        }
    }

    // ---------------- 内部状态提交 ----------------

    private fun commit(newLines: List<String>, newFields: List<TextFieldValue>) {
        _lines.value = newLines
        _fieldValues.value = newFields
        _results.value = evaluateAll(newLines, port)
        if (_focused.value >= newLines.size) {
            _focused.value = newLines.lastIndex.coerceAtLeast(0)
        }
    }

    private fun patchRow(i: Int, field: TextFieldValue, line: String) {
        val nf = _fieldValues.value.toMutableList().also { it[i] = field }
        val nl = _lines.value.toMutableList().also { it[i] = line }
        commit(nl, nf)
    }

    private fun rebuild(newLines: List<String>) {
        commit(newLines, newLines.map { TextFieldValue(it, TextRange(it.length)) })
    }

    /** 草稿自动保存（防抖 600ms，全量覆盖式，对齐旧版 _scheduleSave）。 */
    private fun scheduleSave() {
        if (draft == null || !_userEdited.value) return
        saveJob?.cancel()
        val content = _lines.value.joinToString("\n")
        saveJob = viewModelScope.launch {
            delay(600)
            if (!_userEdited.value) return@launch
            try {
                withContext(Dispatchers.IO) { draft.save(content) }
            } catch (e: Exception) {
                // DEGRADE: [2026-11-11] 保存失败不打断输入流（输入流优先），但升级为可见提示，不静默蒸发。
                Log.w("[DEGRADE]", "草稿保存失败: ${e.message}")
                _saveError.value = "草稿自动保存失败：${e.message ?: "写入异常"}（当前内容请手动复制留存）"
            }
        }
    }

    // ---------------- 公开编辑方法（UDF 入口） ----------------

    fun setReaderMode(value: Boolean) { _readerMode.value = value }

    fun setFocused(i: Int) {
        _focused.value = i.coerceIn(0, _lines.value.lastIndex.coerceAtLeast(0))
    }

    /** 括号配对（纯函数，对齐旧版 BracketPairFormatter）：输入 ( 自动补 )；连续 ) 只跳过。 */
    private fun applyBracketPairing(oldText: String, value: TextFieldValue): TextFieldValue {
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

    /** 行内变更：IME 组合期静默；多行直写走裂变兜底；否则括号配对后提交。 */
    fun onValueChange(i: Int, value: TextFieldValue) {
        if (i !in _lines.value.indices) return
        if (value.composition != null) {
            // IME Guard：组合期只更新显示态，不裂变/不重算。
            val nf = _fieldValues.value.toMutableList().also { it[i] = value }
            _fieldValues.value = nf
            return
        }
        val multi = CalcFission.split(value.text)
        if (multi != null) {
            // 裂变兜底：恢复拦截前文本后走裂变事务（禁静默并块）。
            patchRow(i, TextFieldValue(_lines.value[i], TextRange(_lines.value[i].length)), _lines.value[i])
            requestFission(i, multi)
            return
        }
        val paired = applyBracketPairing(_lines.value[i], value)
        patchRow(i, paired, paired.text)
        _userEdited.value = true
        scheduleSave()
    }

    /** 失焦回行首：只更新显示态 selection（长表达式前缀重新可见），不重算、不存盘。 */
    fun resetRowScroll(i: Int) {
        if (i !in _fieldValues.value.indices) return
        val cur = _fieldValues.value[i]
        if (cur.selection.start == 0 && cur.selection.end == 0) return
        val nf = _fieldValues.value.toMutableList().also { it[i] = cur.copy(selection = TextRange.Zero) }
        _fieldValues.value = nf
    }

    /** 辅键条插入：在光标处插入符号片段并保留光标于片段之后。 */
    fun insertAtCursor(i: Int, snippet: String) {
        if (i !in _fieldValues.value.indices) return
        val current = _fieldValues.value[i]
        val sel = current.selection.start.coerceIn(0, current.text.length)
        val newText = current.text.replaceRange(sel, sel, snippet)
        patchRow(i, current.copy(text = newText, selection = TextRange(sel + snippet.length), composition = null), newText)
        _userEdited.value = true
        _focused.value = i
        scheduleSave()
    }

    /** 粘贴裂变：多行剪贴板走裂变事务；单行写入当前块。返回是否触发了裂变（供 UI 给出反馈）。 */
    fun commitRaw(i: Int, text: String): Boolean {
        val multi = CalcFission.split(text)
        if (multi != null) {
            requestFission(i, multi)
            return true
        }
        patchRow(i, TextFieldValue(text, TextRange(text.length)), text)
        _userEdited.value = true
        _focused.value = i
        scheduleSave()
        return false
    }

    /** P2 光标回车（P2｜光标中段回车拆块）：中段 = 本块一分为二（后半成新块，焦点落新块
     *  行头，ans 链经 commit 全量重算）；行尾 = 跳下一块；末块行尾 = 新建空块并落焦点。
     *  软键盘（imeAction）与物理键盘共用入口。 */
    fun onEnter(i: Int) {
        if (i !in _fieldValues.value.indices) return
        val cur = _fieldValues.value[i]
        val cursor = cur.selection.start.coerceIn(0, cur.text.length)
        if (cursor < cur.text.length) {
            _undoSnapshot.value = _lines.value.toList()
            val head = cur.text.substring(0, cursor)
            val tail = cur.text.substring(cursor)
            val nl = _lines.value.toMutableList().also {
                it[i] = head
                it.add(i + 1, tail)
            }
            val nf = nl.mapIndexed { idx, t ->
                when (idx) {
                    i -> TextFieldValue(head, TextRange(head.length))
                    i + 1 -> TextFieldValue(tail, TextRange.Zero)
                    else -> TextFieldValue(t, TextRange(t.length))
                }
            }
            commit(nl, nf)
            _focused.value = i + 1
            _focusTarget.value = i + 1
            _userEdited.value = true
            scheduleSave()
        } else if (i + 1 < _lines.value.size) {
            // 行尾回车：跳下一块（等价既有 onNext 语义，不改内容）。
            _focused.value = i + 1
            _focusTarget.value = i + 1
        } else {
            // 末块行尾回车：新建空块（ghost 语义由空文本承载）并落焦点。
            val nl = _lines.value + ""
            val nf = _fieldValues.value + TextFieldValue("", TextRange.Zero)
            commit(nl, nf)
            _focused.value = nl.lastIndex
            _focusTarget.value = nl.lastIndex
            _userEdited.value = true
            scheduleSave()
        }
    }

    /** P2 行头退格合块：非空块光标在行头时并入上一块（焦点回上一块接缝）。仅物理键盘
     *  可达——软键盘在光标行头不派发删除事件，为已知不可达面（不做 zero-width hack）。 */
    fun onBackspaceAtStart(i: Int) {
        if (i <= 0 || i >= _lines.value.size) return
        val cur = _fieldValues.value[i]
        if (cur.selection.start != 0 || cur.text.isEmpty()) return
        _undoSnapshot.value = _lines.value.toList()
        val prev = _lines.value[i - 1]
        val merged = prev + cur.text
        val nl = _lines.value.toMutableList().also {
            it[i - 1] = merged
            it.removeAt(i)
        }
        val nf = nl.mapIndexed { idx, t ->
            if (idx == i - 1) TextFieldValue(t, TextRange(prev.length))
            else TextFieldValue(t, TextRange(t.length))
        }
        commit(nl, nf)
        _focused.value = i - 1
        _focusTarget.value = i - 1
        _userEdited.value = true
        scheduleSave()
    }

    /** 在下一行插入某数值（结果「在下一行插入该值」）。 */
    fun insertValueBelow(i: Int, numeric: String) {
        if (numeric.isBlank() || _fieldValues.value.isEmpty()) return
        _undoSnapshot.value = _lines.value.toList()
        _fissionNotice.value = null
        val at = (i + 1).coerceAtMost(_lines.value.size)
        val nl = _lines.value.toMutableList().also { it.add(at, numeric) }
        val nf = _fieldValues.value.toMutableList().also { it.add(at, TextFieldValue(numeric, TextRange(numeric.length))) }
        commit(nl, nf)
        _focused.value = at
        _focusTarget.value = at
        _userEdited.value = true
        scheduleSave()
    }

    /** 删块也留撤销快照：非空块误删此前不可恢复。 */
    fun removeBlock(i: Int) {
        if (_lines.value.size <= 1) return
        _undoSnapshot.value = _lines.value.toList()
        _fissionNotice.value = "已删除第 ${i + 1} 块"
        val nl = _lines.value.toMutableList().also { it.removeAt(i) }
        val nf = _fieldValues.value.toMutableList().also { it.removeAt(i) }
        commit(nl, nf)
        _pendingDelete.value = null
        _userEdited.value = true
        scheduleSave()
    }

    /** 清空单行内容（行内「清空」按钮 / 沟槽横滑）。 */
    fun clearRow(i: Int) {
        if (i !in _lines.value.indices) return
        patchRow(i, TextFieldValue("", TextRange(0)), "")
        _userEdited.value = true
        scheduleSave()
    }

    /** 末尾 ghost 落账：非空文本提交为新块（焦点落新块末行）。 */
    fun appendLine(text: String) {
        if (text.isBlank()) return
        val nl = _lines.value + text
        val nf = _fieldValues.value + TextFieldValue(text, TextRange(text.length))
        commit(nl, nf)
        _focused.value = nl.lastIndex
        _focusTarget.value = nl.lastIndex
        _userEdited.value = true
        scheduleSave()
    }

    /** 裂变事务落地（写后记账撤销快照 + 焦点落点）。 */
    fun doFission(index: Int, incoming: List<String>) {
        val snapshot = _lines.value.toList()
        val applied = CalcFission.apply(_lines.value.toList(), index, incoming)
        _undoSnapshot.value = snapshot
        _fissionNotice.value = "已裂变为 ${incoming.size} 个计算块"
        _focusTarget.value = applied.focusIndex
        rebuild(applied.lines)
        _userEdited.value = true
        scheduleSave()
    }

    /** 裂变入口：超阈值需确认（挂起 pendingFission，由 UI 弹确认框）。 */
    fun requestFission(index: Int, incoming: List<String>) {
        if (CalcFission.needsConfirm(incoming.size)) {
            _pendingFission.value = index to incoming
            return
        }
        doFission(index, incoming)
    }

    fun confirmFission() {
        val (i, inc) = _pendingFission.value ?: return
        _pendingFission.value = null
        doFission(i, inc)
    }

    fun cancelFission() { _pendingFission.value = null }

    /** 两段式删块：空块第一拍标记待删（按钮转「再按一次删除」），第二拍整块移除。 */
    fun togglePendingDelete(i: Int) {
        _pendingDelete.value = if (_pendingDelete.value == i) null else i
    }

    fun clearPendingDelete() { _pendingDelete.value = null }

    /** 纸面清空：二次确认后整张草稿归零（不可撤销需确认）。 */
    fun requestClear() { _pendingClear.value = true }
    fun applyPendingClear() {
        _pendingClear.value = false
        rebuild(listOf(""))
        _undoSnapshot.value = null
        _fissionNotice.value = null
        _focused.value = 0
        _userEdited.value = true
        scheduleSave()
    }
    fun cancelPendingClear() { _pendingClear.value = false }

    fun dismissFissionNotice() { _fissionNotice.value = null }
    fun undo() {
        val snapshot = _undoSnapshot.value ?: return
        rebuild(snapshot)
        _undoSnapshot.value = null
        _fissionNotice.value = null
    }

    fun consumeFocusTarget() { _focusTarget.value = -1 }
    fun clearSaveError() { _saveError.value = null }

    /** 草稿恢复：读持久化内容覆盖示例。null = 首启保持示例；空串 = 用户清空过，恢复单空行。 */
    fun restoreFromDraft(saved: String?) {
        if (_userEdited.value) return
        val restored = if (saved == null) return else if (saved.isEmpty()) listOf("") else saved.split("\n")
        rebuild(restored)
    }

    companion object {
        fun factory(port: CalculatorPort, draft: DraftPort?) =
            object : AbstractSavedStateViewModelFactory() {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(key: String, modelClass: Class<T>, handle: SavedStateHandle): T =
                    CalculatorViewModel(port, draft, handle) as T
            }
    }
}

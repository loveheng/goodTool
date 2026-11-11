// 设置页承载层（S2-2 页级 VM 样板复用）：把写流程 + 快照/反馈状态从 Composable 抽离，
// 纯状态机 + UDF 入口，可 headless 单测；SavedStateHandle 占位（snapshot 本身由 port 重读，
// notice 为瞬时反馈，进程恢复后 port 已反映持久化配置，故无需落盘键）。
package com.goodhub.goodtools

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.goodhub.goodtools.core.service.UserSettingsSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(
    private val port: SettingsPort,
    @Suppress("UNUSED_PARAMETER") private val handle: SavedStateHandle,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _snapshot = MutableStateFlow(port.snapshot())
    val snapshot: StateFlow<UserSettingsSnapshot> = _snapshot.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _noticeOk = MutableStateFlow(true)
    val noticeOk: StateFlow<Boolean> = _noticeOk.asStateFlow()

    /** 仅写失败时才投给 onMessage 的 toast 文案（页面内横幅已含细节）。 */
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    /** 后台线程执行写命令，结果回写快照与反馈态（UDF：UI 不直接改状态）。 */
    fun runWrite(block: () -> SettingsWriteResult, onDone: ((SettingsWriteResult) -> Unit)? = null) {
        viewModelScope.launch {
            val result = withContext(io) {
                runCatching(block).getOrDefault(
                    SettingsWriteResult(
                        ok = false,
                        snapshot = port.snapshot(),
                        errorCode = "WRITE_EXCEPTION",
                        message = null,
                    ),
                )
            }
            applyResult(result)
            onDone?.invoke(result)
        }
    }

    private fun applyResult(result: SettingsWriteResult) {
        _snapshot.value = result.snapshot
        _noticeOk.value = result.ok
        _notice.value = if (result.ok) {
            "已保存（配置即时生效，无需重启服务）"
        } else {
            buildString {
                append(result.errorCode ?: "WRITE_FAILED")
                result.message?.let { append("：$it") }
                result.suggestion?.let { append("（$it）") }
            }
        }
        if (!result.ok) _toast.value = "配置写入失败，请检查输入后重试（详情见页内提示）"
    }

    fun clearNotice() { _notice.value = null }
    fun clearToast() { _toast.value = null }

    companion object {
        fun factory(port: SettingsPort) = object : AbstractSavedStateViewModelFactory() {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(key: String, modelClass: Class<T>, handle: SavedStateHandle): T =
                SettingsViewModel(port, handle) as T
        }
    }
}

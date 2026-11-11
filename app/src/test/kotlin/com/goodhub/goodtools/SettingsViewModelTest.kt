// SettingsViewModel 纯逻辑单测（S2-2 页级 VM 样板）：写流程 + 快照/反馈态转移、失败 toast 桥接。
// 不依赖 Android（SavedStateHandle 传空）；UDF 入口正确性。
package com.goodhub.goodtools

import androidx.lifecycle.SavedStateHandle
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.InMemorySecretStore
import com.goodhub.goodtools.core.mcp.SecretAwareKv
import com.goodhub.goodtools.core.service.SettingsActors
import com.goodhub.goodtools.core.service.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeEach
    fun setup() { Dispatchers.setMain(dispatcher) }

    @AfterEach
    fun tear() { Dispatchers.resetMain() }

    private class Fixture {
        val plain = InMemoryKv()
        val secrets = InMemorySecretStore()
        val kv = SecretAwareKv(plain, secrets)
        val repository = SettingsRepository(kv)
        val gateway = CommandGateway()
        val port = SettingsPort(gateway, repository)
        init { SettingsActors(repository).register(gateway) }
    }

    private fun vm(f: Fixture = Fixture()): Pair<Fixture, SettingsViewModel> =
        f to SettingsViewModel(f.port, SavedStateHandle(), dispatcher)

    @Test
    fun `snapshot 初始来自 port 且无任何凭证已配置`() {
        val (_, v) = vm()
        assertFalse(v.snapshot.value.credentialConfigured.any { it.value })
        assertNull(v.notice.value)
    }

    @Test
    fun `写成功回写快照并置成功 notice`() {
        val (f, v) = vm()
        v.runWrite(block = { f.port.setAmapKey("abcd1234", "sec-9") })
        assertTrue(v.snapshot.value.credentialConfigured[com.goodhub.goodtools.core.mcp.SettingsKeys.amapWebKey] == true)
        assertTrue(v.noticeOk.value)
        assertTrue(v.notice.value?.contains("已保存") == true)
        assertNull(v.toast.value) // 成功不投 toast
    }

    @Test
    fun `未登记命令写失败置 noticeOk=false 且投 toast`() {
        val (f, v) = vm()
        // 不经过 Actor 注册的路径：直接对未登记网关派发会被 fail-closed 拒绝。
        v.runWrite(block = { SettingsPort(CommandGateway(), SettingsRepository(SecretAwareKv(InMemoryKv(), InMemorySecretStore()))).setAmapKey("x") })
        assertFalse(v.noticeOk.value)
        assertFalse(v.snapshot.value.credentialConfigured[com.goodhub.goodtools.core.mcp.SettingsKeys.amapWebKey] == true)
        assertEquals("USER_COMMAND_NOT_REGISTERED", v.notice.value?.substringBefore("："))
        assertTrue(v.toast.value?.isNotBlank() == true)
    }

    @Test
    fun `toast 与 notice 可被显式清除`() {
        val (f, v) = vm()
        v.runWrite(block = { SettingsPort(CommandGateway(), SettingsRepository(SecretAwareKv(InMemoryKv(), InMemorySecretStore()))).setAmapKey("x") })
        assertTrue(v.toast.value != null)
        v.clearToast()
        assertNull(v.toast.value)
        v.clearNotice()
        assertNull(v.notice.value)
    }

    @Test
    fun `onDone 回调在结果就绪后被调用`() {
        val (f, v) = vm()
        var called: SettingsWriteResult? = null
        v.runWrite({ f.port.setAmapKey("abcd1234") }) { called = it }
        assertTrue(called?.ok == true)
    }
}

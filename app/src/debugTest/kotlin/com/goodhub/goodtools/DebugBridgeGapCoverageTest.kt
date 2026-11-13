// 宿主侧单元验证：确认 goodTools 消费的 app-debug-bridge AAR 已落地两轮 SDK 缺口。
// 直接对 SDK 公共 API 类做断言，精准覆盖"被改的那行代码"，不依赖 HTTP 体读取（HTTP 层回归由
// SDK 仓 C2AndImprovementsTest 等覆盖）。
// 0.4.5 · A 清单四项：
//  ① 动作契约单源 + 版本化 + 结构化参数（替代硬编码 ACTIONS / unknown_action.available）；
//  ② PlanStep.toMap 不再漏 inputBindings（修复旧 bug）；
//  ③ 失败步结构化 trace 含 actual（事实实测值）+ candidates（候选锚点，不做判定）；
//  ④ 非幂等检查点 lastNonIdempotentPassedIndex 推进语义（retry 安全拦截的前置不变量）。
// 0.4.6 · C2 与改进项三项（SDK Q7 裁决范围）：
//  ⑤ C2 手势句柄为默认方法——宿主 src/debug 旧投影零改动可编译，默认 false 诚实降级；
//  ⑥ 契约版本与 AAR 版本解耦，是 /debug/actions?contractVersion 协商的唯一判据；
//  ⑦ 步内重试仅幂等步生效且 attempts 可观测，非幂等步恒 1 次 dispatch。
// 不在本文件范围（SDK 方硬裁决）：P0 三连 + 外部 Runner 属宿主/CI 自建；C1 独立 Compose
// artifact、主线程 IdleHandler 属挂起项（需真机结论/业务 UI 清单 + 重过方案准入）；编译期
// 零引用护栏归属宿主 app 仓；宿主语义手势生效需真机验证后自行实现 performScroll/performSwipe。
package com.goodhub.goodtools

import com.appdebugbridge.actions.ActionContract
import com.appdebugbridge.actions.ActionResult
import com.appdebugbridge.capabilities.StepOutputBinding
import com.appdebugbridge.orchestration.PlanExecutor
import com.appdebugbridge.orchestration.PlanStep
import com.appdebugbridge.orchestration.RunStatus
import com.appdebugbridge.orchestration.StepTrace
import com.appdebugbridge.ui.DebugNodeAction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

class DebugBridgeGapCoverageTest {

    // ① 动作契约：唯一事实源 + 版本化 + 结构化参数，不再依赖硬编码清单。
    @Test
    fun gap1_action_contract_is_single_source_versioned_and_structured() {
        assertTrue(ActionContract.VERSION.isNotBlank(), "动作契约未版本化")
        val ids = ActionContract.BUILTIN.map { it.id }
        assertTrue(ids.isNotEmpty(), "内置动作清单为空")
        assertTrue("tap_node" in ids, "缺少内置动作 tap_node")
        val tap = ActionContract.BUILTIN.first { it.id == "tap_node" }
        assertTrue(tap.argsSpec != null && tap.argsSpec!!.isNotEmpty(), "tap_node 缺少结构化 argsSpec 参数结构")
        assertTrue(tap.argsSpec!!.containsKey("key"), "tap_node 定位参数应含 key（统一锚点）")
    }

    // ② plan 回显不丢 inputBindings（修复此前 PlanStep.toMap 漏键）。
    @Test
    fun gap2_plan_step_toMap_keeps_inputBindings() {
        val step = PlanStep(
            stepId = "s1", actionId = "noop", idempotent = true,
            inputBindings = listOf(StepOutputBinding(targetArgKey = "v", fromStepId = "s0", fromOutputKey = "out")),
        )
        val map = step.toMap()
        assertTrue(map.containsKey("inputBindings"), "PlanStep.toMap 丢失 inputBindings（旧 bug 复现）")
        @Suppress("UNCHECKED_CAST")
        val bindings = map["inputBindings"] as List<Map<String, Any?>>
        assertEquals(1, bindings.size)
        assertEquals("v", bindings[0]["targetArgKey"])
        assertEquals("s0", bindings[0]["fromStepId"])
    }

    // ③ 失败步结构化 trace：actual（事实实测值）+ candidates（候选锚点），SDK 不做判定。
    @Test
    fun gap3_failure_trace_carries_actual_and_candidates() {
        val trace = StepTrace(
            stepId = "s0", actionId = "app_fail", success = false, durationMs = 1,
            nodeAfter = null, revisionAfter = 0L,
            actual = mapOf("matchedCount" to 0, "actualText" to "hello"),
            candidates = listOf(mapOf("key" to "k1", "text" to "hello")),
        )
        val map = trace.toMap()
        assertTrue(map.containsKey("actual") && map["actual"] != null, "失败步未带 actual 结构化实际值（③ 退化）")
        assertTrue(map.containsKey("candidates") && map["candidates"] != null, "动作失败未透出 candidates 候选锚点（③ 退化）")
    }

    // ④ 幂等检查点：非幂等步成功后推进 lastNonIdempotentPassedIndex；全幂等保持 -1。
    // 这是 retry 安全拦截（startIndex 须严格晚于该索引）的前置不变量；retry_unsafe 的 HTTP 拦截
    // 由 SDK 仓回归覆盖，此处验证其依赖的检查点语义正确。
    @Test
    fun gap4_idempotency_checkpoint_blocks_unsafe_retry() {
        // 同步执行器：submit 返回即终态，无需轮询。
        val executor: Executor = Executor { it.run() }
        val dispatch: (PlanStep) -> ActionResult = { ActionResult(ok = true) }
        val pe = PlanExecutor(executor, dispatch, { "home" }, { 1L }, hasCurrentNodeProvider = false)

        val rec = pe.submit(
            listOf(
                PlanStep(stepId = "s0", actionId = "x", idempotent = false),
                PlanStep(stepId = "s1", actionId = "x", idempotent = true),
            ),
        )!!
        assertEquals(RunStatus.COMPLETED, rec.status)
        assertEquals(0, rec.lastNonIdempotentPassedIndex, "非幂等步成功后检查点应推进到其索引 0")

        val recAllIdem = pe.submit(
            listOf(
                PlanStep(stepId = "a", actionId = "x", idempotent = true),
                PlanStep(stepId = "b", actionId = "x", idempotent = true),
            ),
        )!!
        assertEquals(-1, recAllIdem.lastNonIdempotentPassedIndex, "全幂等 run 检查点应保持 -1")

        // retry 继承源 run 的检查点与前缀约束，不丢安全不变量。
        val retried = pe.submitRetry(rec, startIndex = 1)!!
        assertEquals(rec.lastNonIdempotentPassedIndex, retried.lastNonIdempotentPassedIndex, "retry 须继承非幂等检查点")
    }

    // ⑤ C2 手势通道：默认方法让宿主 src/debug 的旧 DebugNodeAction 投影零改动可编译；
    // 默认 false 是诚实降级（SDK 回 semantic_scroll_unsupported），不伪装动作已执行。
    // 宿主若要让纯语义手势真正生效，须自行实现两方法并带真机验证结论（本轮挂起，不扩面）。
    @Test
    fun gap5_c2_gesture_handle_is_expand_contract_and_honest() {
        val legacyHandle = object : DebugNodeAction {
            override fun performClick(): Boolean = true
            override fun performLongClick(): Boolean = true
            override fun performTextInput(value: String): Boolean = true
            override fun performImeAction(action: String): Boolean = true
        }
        assertEquals(false, legacyHandle.performScroll(0.0, -300.0), "未实现的手势应诚实返回 false")
        assertEquals(false, legacyHandle.performSwipe(100.0, 0.0), "未实现的手势应诚实返回 false")
    }

    // ⑥ 契约协商判据：VERSION 稳定且与 AAR patch 版本解耦（0.4.6 不改契约则仍为 1）。
    @Test
    fun gap6_contract_version_is_stable_and_decoupled_from_aar() {
        assertTrue(ActionContract.VERSION.isNotBlank(), "契约版本不能为空")
        assertTrue(
            !ActionContract.VERSION.startsWith("0.4"),
            "contractVersion 应与 AAR 版本解耦，不能用 0.4.x 当协商判据",
        )
    }

    // ⑦ 步内重试：仅幂等步生效，实际 dispatch 次数进 trace.attempts；非幂等步恒 1 次。
    // 提交期对非幂等步 maxAttempts>1 的显式拒绝属 HTTP 层，由 SDK 仓回归覆盖。
    @Test
    fun gap7_step_retry_only_idempotent_and_observable() {
        assertEquals(1, PlanStep("s", "x").toMap()["maxAttempts"], "maxAttempts 缺省须为 1（旧请求零感知）")
        assertEquals(3, PlanStep("s", "x", maxAttempts = 3).toMap()["maxAttempts"], "plan 回显不得丢 maxAttempts")
        assertEquals(
            1,
            StepTrace(
                stepId = "s", actionId = "x", success = true, durationMs = 1,
                nodeAfter = null, revisionAfter = 0L,
            ).toMap()["attempts"],
            "trace 回显不得丢 attempts",
        )

        val executor: Executor = Executor { it.run() }
        var calls = 0
        val dispatch: (PlanStep) -> ActionResult = {
            calls++
            if (calls < 3) ActionResult(false, "transient") else ActionResult(true)
        }
        val pe = PlanExecutor(executor, dispatch, { "home" }, { 1L }, hasCurrentNodeProvider = false)
        val rec = pe.submit(listOf(PlanStep("s", "x", idempotent = true, maxAttempts = 3)))!!
        assertEquals(RunStatus.COMPLETED, rec.status, "幂等步前两次瞬态失败应被重试吸收")
        assertEquals(3, calls, "幂等步应实际 dispatch 3 次")
        assertEquals(3, rec.traces[0].attempts, "trace.attempts 须等于实际 dispatch 次数")

        var riskyCalls = 0
        val pe2 = PlanExecutor(
            executor,
            { riskyCalls++; ActionResult(false, "boom") },
            { "home" },
            { 1L },
            hasCurrentNodeProvider = false,
        )
        val rec2 = pe2.submit(listOf(PlanStep("pay", "pay", idempotent = false, maxAttempts = 5)))!!
        assertEquals(RunStatus.FAILED, rec2.status)
        assertEquals(1, riskyCalls, "非幂等步即便声明 maxAttempts=5 也恒 1 次 dispatch")
        assertEquals(1, rec2.traces[0].attempts)
    }
}

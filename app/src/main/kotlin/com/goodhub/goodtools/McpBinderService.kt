// 阶段 2 生产通道：Binder 直连 :core（策略 A 的承重目标）。
// 相对生产壳 android/.../McpBinderService.kt 的差分：删掉 headless FlutterEngine /
// DartExecutor / MethodChannel 与 5s ready 竞态，改直接调 McpServer.handleJsonRpc；
// F1（tools/call 的 _async + onEvent 终帧切片）与 B1（per-call ≤5s 超时）逐字保留。
package com.goodhub.goodtools

import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.goodhub.goodtools.core.ports.BinderConnectionState
import com.zzh.goodhub.mcp.IMcpCallback
import com.zzh.goodhub.mcp.plugin.GoodHubPluginService
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val SERVER_ID = "goodtools"
private const val SERVER_TITLE = "GoodTools"

class McpBinderService : GoodHubPluginService(SERVER_ID, SERVER_TITLE) {

    /** 宿主回调副本：F1 分流判定 + 终帧可观测性（volatile 防跨线程可见性）。 */
    @Volatile
    private var hostCallback: IMcpCallback? = null

    private val executor = Executors.newCachedThreadPool()

    override fun onCreate() {
        super.onCreate()
        // 首调前触发懒装配（纯 JVM，无需等任何 Dart entrypoint 就绪信号）。
        GoodToolsApp.runtime(this).binderServer
    }

    /** 连接状态上报（ui-rewrite #23）：绑定→已连接、解绑→已断连，经端口透出调试页。 */
    override fun onBind(intent: Intent?): IBinder {
        GoodToolsApp.runtime(this).binderStatus.report(BinderConnectionState.CONNECTED)
        return super.onBind(intent)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        GoodToolsApp.runtime(this).binderStatus.report(BinderConnectionState.DISCONNECTED)
        return super.onUnbind(intent)
    }

    override fun handleJsonRpc(jsonRpcRequest: String): String {
        val reqId = extractId(jsonRpcRequest)
        val server = GoodToolsApp.runtime(this).binderServer

        // F1：宿主回调在线且为 tools/call → 立回 _async 占位帧，真实结果经 onEvent 推同 id 终帧，
        // 避免并行调用排队撞宿主 5s Binder 预算。
        if (hostCallback != null && extractMethod(jsonRpcRequest) == "tools/call") {
            executor.execute {
                val frame = try {
                    server.handleJsonRpc(jsonRpcRequest)
                } catch (e: Exception) {
                    Log.w(TAG, "[F1] dispatch 失败: id=$reqId", e)
                    errorJson(reqId, -32603, "MCP Binder 调用失败: ${e.message}")
                }
                emitTerminalFrame(frame)
            }
            Log.i(TAG, "[F1] async dispatch posted: id=$reqId")
            return asyncResultJson(reqId)
        }

        // 非 tools/call（initialize / tools/list）与回调缺失时走同步路径，
        // B1 超时兜底防内核异常时 Binder 线程永久阻塞。
        return try {
            executor.submit(Callable { server.handleJsonRpc(jsonRpcRequest) })
                .get(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            errorJson(reqId, -32000, "MCP Binder call timeout")
        } catch (e: Exception) {
            errorJson(reqId, -32603, "MCP Binder 调用失败: ${e.message}")
        }
    }

    override fun onHostCallback(cb: IMcpCallback?) {
        hostCallback = cb
    }

    /** 终帧经 SDK 通道推宿主；推失败打 [DEGRADE]，不让悬挂调用静默消失。 */
    private fun emitTerminalFrame(frame: String) {
        if (hostCallback == null) {
            Log.w(TAG, "[DEGRADE] 终帧无处可推（回调已注销）: ${frame.take(200)}")
            return
        }
        if (!tryEmitEvent(frame)) {
            Log.w(TAG, "[DEGRADE] onEvent 推帧失败（宿主回调断连？）")
        }
    }

    override fun onDestroy() {
        // 销毁兜底：服务被回收时可能未经 onUnbind（同态上报幂等跳过）。
        GoodToolsApp.runtime(this).binderStatus.report(BinderConnectionState.DISCONNECTED)
        executor.shutdownNow()
        hostCallback = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "GoodToolsBinder"
        private const val CALL_TIMEOUT_SEC = 5L

        /** JSON-RPC error 帧（回显请求 id，见 B3）。 */
        private fun errorJson(id: Any?, code: Int, message: String): String =
            JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", if (id == null) JSONObject.NULL else id)
                put(
                    "error",
                    JSONObject().apply {
                        put("code", code)
                        put("message", message)
                    },
                )
            }.toString()

        // 解析失败回 null 是 JSON-RPC 规范行为（parse error 的 id 必须为 null），
        // 非静默降级：errorJson 仍会据 id 回显标准错误帧。
        private fun extractId(request: String): Any? = try {
            JSONObject(request).opt("id")
        } catch (_: Exception) {
            null
        }

        private fun extractMethod(request: String): String? = try {
            JSONObject(request).optString("method", "").ifBlank { null }
        } catch (_: Exception) {
            null
        }

        /** _async 占位帧（契约 thirdconnect.md §1.2.2）。 */
        private fun asyncResultJson(id: Any?): String = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", if (id == null) JSONObject.NULL else id)
            put("result", JSONObject().apply { put("_async", true) })
        }.toString()
    }
}

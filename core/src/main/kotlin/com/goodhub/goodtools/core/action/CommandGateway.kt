// 唯一写入口空框架（模式提取自 shiguang lib/action/command_handler.dart，
// 模式照抄拾贝 item_action_handler）。移植自 lib/action/command_gateway.dart。
//
// 红线语义（新 app 照此执行）：一切 AI 写操作必经 [CommandGateway]，禁绕过直写存储。
// 三层门：
// 1. 白名单：只有 [Command] 子类登记过的命令才能进来（未登记 = 错误文本）；
// 2. propose 校验：`propose_*` 前缀命令携带提案载荷，[validatePropose] 机械校验，
//    校验失败原样拒绝（AI 不得改写用户意图）；
// 3. 越权门：[forbiddenKeys] 列出的键 AI 无权写入，命中即拒（提示引导用户自设）。
//
// **JVM 同步化**（模块 #6 同一裁决）：Dart 侧 Actor 返回 Future；:core 同步签名。
package com.goodhub.goodtools.core.action

/** 写命令基类：name 为工具面同名命令；payload 为参数。 */
open class Command(
    val name: String,
    val payload: Map<String, Any?>,
)

/** 命令执行器：拿到命令返回 MCP content 形状（Map 列表）。 */
fun interface CommandActor {
    fun invoke(cmd: Command): List<Map<String, Any?>>
}

/** **用户侧**命令执行器：返回**类型化结果**，不走 MCP 的 `{content,isError}` 文本信封。
 *
 * 与 AI 侧 [CommandActor] 的分工：AI 侧要序列化成文本给 LLM，用户侧（App 设置页）
 * 直接吃类型化对象——若让 UI 去 jsonDecode 文本信封，必触 R2。
 */
fun interface UserCommandActor {
    fun invoke(cmd: Command): UserCommandResult
}

/** 用户侧命令结果（类型化；无 JSON 信封、无文本信封）。 */
data class UserCommandResult(
    val ok: Boolean,
    /** 写后最新状态快照（对齐读工具同形状，standards §5.2）。 */
    val data: Any? = null,
    val errorCode: String? = null,
    val message: String? = null,
    val suggestion: String? = null,
) {
    companion object {
        /** 成功结果（`data` 为类型化快照）。 */
        fun success(data: Any?) = UserCommandResult(ok = true, data = data)

        /** 失败结果（带机器码与自愈指引）。 */
        fun failure(errorCode: String, message: String, suggestion: String? = null) =
            UserCommandResult(ok = false, errorCode = errorCode, message = message, suggestion = suggestion)
    }
}

class CommandGateway {
    private val actors = HashMap<String, CommandActor>()

    /** AI 无权写入的键（越权门）：新 app 按自己的权限边界登记。 */
    var forbiddenKeys: Set<String> = emptySet()

    /** 登记命令 → 执行器（App 侧装配时调用；AI 不可经工具面注册）。 */
    fun register(name: String, actor: CommandActor) {
        actors[name] = actor
    }

    /** 用户侧命令注册表（与 AI 侧 `actors` **物理分离**）。
     *
     * 产品信任模型：敏感设置（地图/天气 Key、脱敏开关、身份画像）**仅用户本人
     * 在 App 内自设**，Agent 经工具写入会被拒。故用户命令不进 AI 侧注册表——
     * AI 只能触达 CategoryTool 枚举内的 action，用户命令**不可经 MCP 工具面到达**。
     */
    private val userActors = HashMap<String, UserCommandActor>()

    /** 登记**用户本人**触发的命令（UI 设置页等）；AI 不可经工具面注册或触达。 */
    fun registerUser(name: String, actor: UserCommandActor) {
        userActors[name] = actor
    }

    /** 用户侧唯一写入口。
     *
     * 与 AI 侧**同一写入口语义**（同一 [CommandGateway] 实例、同一命令族规范），
     * 但有两处刻意的差异：
     * 1. **不经过 AI 专属的 [forbiddenKeys] 越权门**——该门拦的是 AI，不是用户本人；
     * 2. 返回**类型化对象**而非文本信封——UI 不得 jsonDecode（R2）。
     *
     * 未登记即拒（fail-closed），不静默忽略。
     */
    fun dispatchUser(cmd: Command): UserCommandResult {
        val actor = userActors[cmd.name]
            ?: return UserCommandResult.failure(
                "USER_COMMAND_NOT_REGISTERED",
                "命令 ${cmd.name} 未登记（用户侧）",
                suggestion = "请确认该命令已在 CommandGateway.registerUser 中登记",
            )
        return actor.invoke(cmd)
    }

    /** AI 是否可执行该命令（白名单 + 越权门）。 */
    fun admits(name: String, args: Map<String, Any?>): Boolean {
        if (!actors.containsKey(name)) return false
        return args.keys.none { it in forbiddenKeys }
    }

    /** 唯一写入口：未登记 / 越权一律拒；通过则分发。 */
    fun dispatch(cmd: Command): List<Map<String, Any?>> {
        val actor = actors[cmd.name]
            ?: return listOf(linkedMapOf("type" to "text", "text" to "错误：命令 ${cmd.name} 未开放给 AI"))
        if (!admits(cmd.name, cmd.payload)) {
            return listOf(
                linkedMapOf(
                    "type" to "text",
                    "text" to "错误：${cmd.name} 命中越权键，请建议用户在 app 内自行修改",
                ),
            )
        }
        return actor.invoke(cmd)
    }

    /** propose 机械校验钩子：新 app 覆写以实现「提案先验，不合格整单拒」。 */
    fun validatePropose(cmd: Command): String? = null
}

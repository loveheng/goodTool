// 参数边界唯一宽容解析实现（G5 收敛）：原 5 份平行实现收编于此——
// CategoryToolFace.parseDouble/parseInt/parseBool（已删）、GeoTool.num（已删）、
// GeoFavoriteActors.asDouble（已删）、WeatherCityActors.asDouble（已删）、
// SystemPimTool.flag 内联 parseBool（改引本文件）。
//
// 语义契约（standards §3.3 G5 / §4.2 fail-closed）：
// - 缺参 / 不可解析一律返回 null，由调用方转带 code 的结构化错误
//   （MISSING_ARGUMENT / INVALID_ARGUMENT），**禁止默认值兜底**；
// - String 输入统一 trim 后解析。2027-01-01 统一口径：合并前 tools 层
//   （CategoryToolFace/GeoTool.num）不 trim、service 层（asDouble）trim——
//   统一为 trim（宽松超集，行为差异 = 带空白数字串从拒绝变接受），钉 ParamReaderTest。
package com.goodhub.goodtools.core.action

/** 数值宽容解析：Number 直取；String trim 后 toDoubleOrNull；其余 null。 */
fun parseDouble(v: Any?): Double? = when (v) {
    is Number -> v.toDouble()
    is String -> v.trim().toDoubleOrNull()
    else -> null
}

/** 整数宽容解析：Long 超出 Int 范围拒（不静默截断）；Double 截断语义（保留原口径）；其余 null。 */
fun parseInt(v: Any?): Int? = when (v) {
    is Int -> v
    is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else null
    is Double -> v.toInt()
    is String -> v.trim().toIntOrNull()
    else -> null
}

/** 布尔宽容解析：Boolean 直取；String trim + lowercase 匹配 true/false；其余 null。 */
fun parseBool(v: Any?): Boolean? = when (v) {
    is Boolean -> v
    is String -> v.trim().lowercase().let { s ->
        if (s == "true") true else if (s == "false") false else null
    }
    else -> null
}

/** Map 入参提取 trim 后非空字符串：缺键 / 全空白 / 类型错 → null（调用方转 fail，禁兜底）。 */
fun optStr(p: Map<String, Any?>, key: String): String? =
    (p[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }

/**
 * 参数边界异常（pending-confirm C3 方案 A 拍板）：裸机器码 + suggestion；
 * 由 Actor 方法体经 [paramGuarded] 统一捕获转结构化失败信封。
 */
class ParamException(
    /** 裸机器码（MISSING_ARGUMENT / INVALID_ARGUMENT / NOT_FOUND 等，禁手写 category.action 前缀）。 */
    val code: String,
    message: String,
    /** 自愈指引（可选）。 */
    val suggestion: String? = null,
) : Exception(message)

/**
 * update 型字段合并助手（C3 方案 A）：缺省不动、显式提供则宽容解析校验，校验失败抛
 * [ParamException]。「值非 null 才动」语义对齐存量 `p["x"]?.let { ... }` 合并形态
 * （显式 null = 不动，保留旧值）；「键存在即动」（显式 null = 清除/报错）的字段
 * 仍由 Actor 显式判断 `"note" in p`——两形态语义不同，不强行统一。
 */
class ParamUpdate(private val p: Map<String, Any?>) {

    /** 必填 trim 非空字符串；缺/空/类型错抛 MISSING_ARGUMENT。 */
    fun reqStr(key: String, msg: String = "缺少必填参数 $key（非空字符串）"): String =
        optStr(p, key) ?: throw ParamException("MISSING_ARGUMENT", msg)

    /** 数值字段合并（值非 null 才动）；提供则 [parseDouble]，不可解析抛 INVALID_ARGUMENT。 */
    fun mergedDbl(key: String, from: Double, invalidMsg: String): Double =
        if (p[key] == null) from else parseDouble(p[key]) ?: throw ParamException("INVALID_ARGUMENT", invalidMsg)

    /** 字符串字段合并（值非 null 才动）：提供则须 trim 非空，非法抛 [blankMsg]；超长抛 [maxLenMsg]。 */
    fun mergedStr(
        key: String,
        from: String,
        blankMsg: String,
        maxLen: Int? = null,
        maxLenMsg: String? = null,
    ): String {
        val raw = p[key] ?: return from
        val s = (raw as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ParamException("INVALID_ARGUMENT", blankMsg)
        if (maxLen != null && s.length > maxLen) {
            throw ParamException("INVALID_ARGUMENT", maxLenMsg ?: "key 超长（> $maxLen 字符）")
        }
        return s
    }

    /** 自定义解析字段合并（值非 null 才动）；解析返回 null 即抛 INVALID_ARGUMENT。 */
    fun <T> mergedBy(
        key: String,
        from: T,
        invalidMsg: String,
        suggestion: String? = null,
        parse: (Any?) -> T?,
    ): T = if (p[key] == null) from else parse(p[key]) ?: throw ParamException("INVALID_ARGUMENT", invalidMsg, suggestion)
}

/** Actor 参数边界统一守卫（C3 方案 A）：[ParamException] → 结构化失败信封；
 *  其他异常照常上抛（fail-closed 不吞，standards §4.2）。 */
inline fun paramGuarded(block: () -> UserCommandResult): UserCommandResult = try {
    block()
} catch (e: ParamException) {
    UserCommandResult.failure(e.code, e.message ?: "", e.suggestion)
}

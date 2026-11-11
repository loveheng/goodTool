// JSON 编解码小工具（模块 #7）：Dart `jsonDecode`/`jsonEncode` 的 Kotlin 对应物。
//
// - [parseToPlain]：JSON 文本 → 纯 Kotlin 结构（LinkedHashMap 保序 / ArrayList /
//   String / Long|Double / Boolean / null）——对齐 Dart 解析出的 `Map<String,Object?>`
//   语义（num = int|double）。
// - [encode]：纯 Kotlin 结构 → JSON 文本；**保留 null 值键、禁 HTML 转义**，
//   对齐 Dart `jsonEncode` 行为。
package com.goodhub.goodtools.core.mcp

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonArray
import com.google.gson.JsonPrimitive

private val gson = GsonBuilder().serializeNulls().disableHtmlEscaping().create()

/** JSON 文本 → 纯 Kotlin 结构（LinkedHashMap 保序）。解析失败抛 [Exception]。 */
fun parseToPlain(raw: String): Any? = toPlain(JsonParser.parseString(raw))

private fun toPlain(e: JsonElement?): Any? = when {
    e == null || e.isJsonNull -> null
    e.isJsonObject -> {
        val out = LinkedHashMap<String, Any?>()
        for ((k, v) in e.asJsonObject.entrySet()) out[k] = toPlain(v)
        out
    }
    e.isJsonArray -> e.asJsonArray.map { toPlain(it) }
    else -> {
        val p = e.asJsonPrimitive
        when {
            p.isBoolean -> p.asBoolean
            p.isNumber -> normalizeNumber(p.asString)
            else -> p.asString
        }
    }
}

/** 整数字面量 → Long（Dart int），带小数/指数 → Double（Dart double）。 */
private fun normalizeNumber(s: String): Any =
    if (s.contains('.') || s.contains('e') || s.contains('E')) {
        s.toDouble()
    } else {
        s.toLong()
    }

/** 纯 Kotlin 结构 → JSON 文本（serializeNulls：null 值键保留；禁 HTML 转义）。 */
fun encode(obj: Any?): String = gson.toJson(obj)

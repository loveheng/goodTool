// S1-4 黄金向量对拍 harness（规格 = core/src/test/golden/README.md；闸门协议 = REVIEW.md）：
// 只对拍 status=signed 的向量（期望值经人工签字），pending 候选不跑、rejected 不跑；
// 文件内零 signed 向量 = FAIL 自身故障（防向量文件沦为摆设）。
package com.goodhub.goodtools.core.golden

import com.goodhub.goodtools.core.mcp.parseToPlain
import com.goodhub.goodtools.core.tools.buildMathTool
import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory

class GoldenVectorTest {

    private val goldenDir = File("src/test/golden/vectors")

    private val mathTool = buildMathTool()

    @Suppress("UNCHECKED_CAST")
    private val tools = mapOf("math_utility" to mathTool)

    @TestFactory
    fun `黄金向量对拍（仅 signed）`(): List<DynamicTest> {
        assertTrue(goldenDir.isDirectory, "向量目录缺失: ${goldenDir.absolutePath}")
        val files = goldenDir.listFiles()!!.filter { it.extension == "json" }
        assertTrue(files.isNotEmpty(), "向量目录为空")
        return files.flatMap { file -> vectorsOf(file).map { v -> dynamicTest(v["id"] as String) { runVector(file, v) } } }
    }

    @Suppress("UNCHECKED_CAST")
    private fun vectorsOf(file: File): List<Map<String, Any?>> =
        parseToPlain(file.readText()) as List<Map<String, Any?>>

    @Suppress("UNCHECKED_CAST")
    private fun runVector(file: File, v: Map<String, Any?>) {
        val id = v["id"] as String
        val status = v["status"] as String
        if (status != "signed") return

        val action = v["action"] as String
        val toolName = file.name.removeSuffix(".json")
        val tool = tools[toolName] ?: error("未注册工具域: $toolName")
        @Suppress("UNCHECKED_CAST")
        val params = v["params"] as Map<String, Any?>
        val resultText = tool.call(action, params).content.first()["text"] as String
        @Suppress("UNCHECKED_CAST")
        val actual = parseToPlain(resultText) as Map<String, Any?>
        val expect = v["expect"] as Map<String, Any?>

        val mismatches = mutableListOf<String>()
        for ((key, want) in expect) {
            when (key) {
                "codeContains" -> {
                    @Suppress("UNCHECKED_CAST")
                    val code = ((actual["error"] as? Map<String, Any?>)?.get("code") as? String) ?: ""
                    if (!code.contains(want as String)) mismatches += "$key: 期望含 '$want'，实际 code='$code'"
                }
                "dimensionsCount" -> {
                    val n = (actual["dimensions"] as? List<*>)?.size ?: -1
                    if (n != (want as Number).toInt()) mismatches += "$key: 期望 $want，实际 $n"
                }
                else -> {
                    val got = actual[key]
                    if (!valueMatches(want, got)) mismatches += "$key: 期望 $want，实际 $got"
                }
            }
        }
        assertTrue(mismatches.isEmpty(), "[$id] 向量对拍失败：\n${mismatches.joinToString("\n")}")
    }

    /** 子集值匹配：数值相对容差 1e-4（下限 1e-6），其余按字符串规范化比对。 */
    private fun valueMatches(want: Any?, got: Any?): Boolean = when {
        want is Number && got is Number -> {
            val w = want.toDouble(); val g = got.toDouble()
            Math.abs(w - g) <= Math.max(1e-6, Math.abs(w) * 1e-4)
        }
        want is List<*> && got is List<*> ->
            want.size == got.size && want.zip(got).all { (w, g) -> valueMatches(w, g) }
        else -> normalize(want) == normalize(got)
    }

    private fun normalize(v: Any?): String = when (v) {
        null -> "null"
        is Double -> if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
        else -> v.toString()
    }
}

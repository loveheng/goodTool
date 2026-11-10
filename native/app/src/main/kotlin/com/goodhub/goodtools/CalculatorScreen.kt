// 计算器子页：轻量草稿纸（多行算式 + 逐行实时结果 + ans 引用）。
// 数据全部来自 :core 的 CalculatorPort 类型化 CalcView，不经 MCP 文本信封。
package com.goodhub.goodtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.ports.CalcView
import com.goodhub.goodtools.core.ports.CalculatorPort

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

@Composable
fun CalculatorScreen(port: CalculatorPort, onBack: () -> Unit) {
    val lines = remember { mutableStateListOf("") }
    val results = evaluateAll(lines, port)

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("计算器", style = MaterialTheme.typography.headlineSmall)
        }
        Text("草稿纸模型：每行一条算式；ans 引用上一成功行；全角符号、百分比后缀与单位换算均可直接输入。")
        Button(onClick = { lines.add("") }) { Text("添加一行") }

        for (i in lines.indices) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = lines[i],
                            onValueChange = { lines[i] = it },
                            label = { Text("第 ${i + 1} 行") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        if (lines.size > 1) {
                            TextButton(onClick = { lines.removeAt(i) }) { Text("删") }
                        }
                    }

                    val view = results.getOrNull(i)
                    when {
                        view == null -> Text("（空行）")
                        view.ok -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("= ${view.text}", style = MaterialTheme.typography.titleMedium)
                            val formula = view.formula
                            if (formula != null) Text("过程：$formula")
                            val warning = view.warning
                            if (warning != null) Text("提示：$warning")
                        }
                        else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val code = view.errorCode ?: "ERROR"
                            val message = view.message ?: "未知错误"
                            Text("$code：$message")
                            val suggestion = view.suggestion
                            if (suggestion != null) Text("建议：$suggestion")
                            if (view.candidates.isNotEmpty()) {
                                Text("候选：${view.candidates.joinToString(" / ")}")
                            }
                        }
                    }
                }
            }
        }
    }
}

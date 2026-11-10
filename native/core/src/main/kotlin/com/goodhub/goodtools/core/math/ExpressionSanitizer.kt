package com.goodhub.goodtools.core.math

/** 表达式输入防御性清洗（calculator.md「Sanitizer Pipeline」）。
 *
 *  铁律：**无损 / 保守**——仅当确定无歧义时才改写，否则原样交后续语法报错
 *  （`UNEXPECTED_TOKEN`），不静默吞错。
 *
 *  位移回填：清洗必然改写字符串，而 `MathError.offset` 必须指向**原始输入**
 *  （UI 下划线标红 / Agent 自愈定位都用它）。故与清洗结果同产 cleaned→original
 *  的位置映射（见 [SanitizeResult]）。
 */
object ExpressionSanitizer {

    /** 全角 / 变宽符号 → 半角（确定性 1:1 映射，无歧义）。 */
    private val fullWidth: Map<Char, Char> = mapOf(
        '（' to '(', '）' to ')',
        '＋' to '+', '－' to '-', '＊' to '*', '／' to '/',
        '×' to '*', '÷' to '/',
        '，' to ',', '：' to ':', '％' to '%',
        '０' to '0', '１' to '1', '２' to '2', '３' to '3', '４' to '4',
        '５' to '5', '６' to '6', '７' to '7', '８' to '8', '９' to '9',
    )

    /** 货币 / 噪声前置符（不可能构成合法 token，直接剔除）。 */
    private val currency: Set<Char> = setOf('¥', '￥', '$', '＄')

    /** 形如 `1,000,000` 的千分位连续段；**不**匹配 `1,2,3` / `1,5`。 */
    private val thousands = Regex("\\d{1,3}(?:,\\d{3})+")

    fun sanitize(raw: String): SanitizeResult {
        val sb = StringBuilder()
        val originMap = ArrayList<Int>()
        val notes = ArrayList<String>()

        for (i in raw.indices) {
            var ch = raw[i]
            val fw = fullWidth[ch]
            if (fw != null) {
                ch = fw
                notes.add("全角→半角")
            }
            if (ch in currency) {
                notes.add("剔除货币符")
                continue // 删除：不写 buf、不记 originMap
            }
            sb.append(ch)
            originMap.add(i)
        }

        var text = sb.toString()

        // 千分位逗号：在已清洗文本上规整，同步回填 originMap（逗号被删，索引左移）。
        if (thousands.containsMatchIn(text)) {
            val nb = StringBuilder()
            val newMap = ArrayList<Int>()
            var idx = 0
            for (m in thousands.findAll(text)) {
                while (idx < m.range.first) {
                    nb.append(text[idx]); newMap.add(originMap[idx]); idx++
                }
                for (j in m.range.first..m.range.last) {
                    if (text[j] == ',') continue // 丢掉分隔逗号
                    nb.append(text[j]); newMap.add(originMap[j])
                }
                idx = m.range.last + 1
            }
            while (idx < text.length) {
                nb.append(text[idx]); newMap.add(originMap[idx]); idx++
            }
            text = nb.toString()
            originMap.clear()
            originMap.addAll(newMap)
            notes.add("千分位逗号规整")
        }

        return SanitizeResult(text, originMap.toList(), notes.distinct())
    }
}

/** 清洗结果。[originMap] 长度 == [text] 长度，`originMap[i]` = 清洗后第 i 个
 *  字符在**原始串**中的下标；越界时按端点钳位。
 */
class SanitizeResult(
    val text: String,
    private val originMap: List<Int>,
    val notes: List<String>,
) {
    /** 本次发生的清洗动作（去重，供回显「规范化表达式」与调试）。 */
    val changed: Boolean get() = notes.isNotEmpty()

    /** cleaned 偏移 → original 偏移（端点钳位，绝不错位）。 */
    fun originalOffset(cleanedOffset: Int): Int {
        if (originMap.isEmpty()) return cleanedOffset
        if (cleanedOffset < 0) return originMap.first()
        if (cleanedOffset >= originMap.size) return originMap.last() + 1
        return originMap[cleanedOffset]
    }
}

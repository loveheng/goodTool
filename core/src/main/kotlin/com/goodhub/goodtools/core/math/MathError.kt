package com.goodhub.goodtools.core.math

/** 表达式 / 换算的结构化错误（`docs/product/calculator.md`「结构化错误模型」）。
 *
 *  铁律：**永不返回 null / 空响应**——失败一律带机器可读 [code] + 人类可读
 *  [message]，可纠正分支附 [suggestion] 与 [candidates]，供 Agent 下一轮直接
 *  修正、UI 输入框下划线标红。[offset] 为出错字符在**原始输入串**中的 0 起偏移
 *  （Sanitizer 位移已回填）。
 */
data class MathError(
    val code: String,
    val offset: Int,
    val message: String,
    val suggestion: String? = null,
    val candidates: List<String>? = null,
)

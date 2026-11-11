// 事件脱敏（E 拍板 · P2-④）：calendar_query 出参前统一执行。
// 移植自 lib/mcp/pii_mask.dart。
//
// 规则：**不可逆 mask**（非 tokenize，防重标识）；对同一原文输出稳定掩码
// （同串同掩码，保确定性——CalendarEvent 的 isCached 重放必须与首次一致）。
// 默认只开 `PII_MASK_PHONE_EMAIL`；`PII_MASK_LOCATION`（物理住址）需用户显式开启
// （误伤风险高：location 字段常含正常地名）。
//
// 住内核：service 层转 CalendarEvent 与 tools 层都会用到。
package com.goodhub.goodtools.core.ics

/** 默认脱敏等级（电话 / 邮箱 / 固话）。 */
val PII_MASK_DEFAULT_LEVELS: Set<String> = setOf("PII_MASK_PHONE_EMAIL")

/** 稳定占位掩码（同串同掩码）。 */
const val PII_MASK_PLACEHOLDER: String = "[已隐藏]"

private val phoneRe = Regex("(?<!\\d)(?:\\+?86-?)?1[3-9]\\d{9}(?!\\d)")
private val landlineRe = Regex("(?<!\\d)0\\d{2,3}-?\\d{7,8}(?!\\d)")
private val emailRe = Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")

/** 对文本脱敏；null 安全（返回 null）。 */
fun maskPii(text: String?, levels: Set<String> = PII_MASK_DEFAULT_LEVELS): String? {
    if (text == null || text.isEmpty()) return text
    if (!levels.contains("PII_MASK_PHONE_EMAIL")) return text
    return text
        .replace(phoneRe, PII_MASK_PLACEHOLDER)
        .replace(landlineRe, PII_MASK_PLACEHOLDER)
        .replace(emailRe, PII_MASK_PLACEHOLDER)
}

/**
 * 脱敏开关（`privacy_mask_pii`）的值 → 是否启用脱敏。
 *
 * **保护性缺省**：未设置（null）= 开——对齐 E 拍板「默认对 Agent 视角 mask」，
 * 开关只允许用户**显式放松**（写 `'0'`），不放宽默认。
 */
fun piiMaskEnabledBy(switchValue: String?): Boolean = switchValue != "0"

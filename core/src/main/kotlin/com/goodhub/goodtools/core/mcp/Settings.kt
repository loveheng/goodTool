// MCP 内核 KV 持久化端口（依赖反转接缝，移植自 lib/mcp/settings_kv.dart）+
// 内部键单一真相源（settings_keys.dart）+ 内存实现（ports.dart InMemoryKv）。
//
// 总控的 token/开关/通道配置只需要「单键读 + 批量写」的 KV 能力，不依赖具体存储。
// 模板侧：宿主实现本接口（移动端可由 sqlite app_settings 表承载，
// 服务端可由文件/内存承载）。
//
// **JVM 同步化**（模块 #6 同一裁决）：Dart 侧返回 Future；:core 同步签名。
package com.goodhub.goodtools.core.mcp

/** MCP 内核 KV 持久化端口。 */
interface SettingsKv {
    /** 单键读；不存在返回 null。 */
    fun settingsGet(key: String): String?

    /** 批量 upsert。 */
    fun settingsSet(values: Map<String, String>)
}

/** 内存 KV：总控 token/开关持久化端口的最小实现（ports.dart InMemoryKv）。 */
class InMemoryKv : SettingsKv {
    private val store = LinkedHashMap<String, String>()

    override fun settingsGet(key: String): String? = store[key]

    override fun settingsSet(values: Map<String, String>) {
        store.putAll(values)
    }
}

/**
 * app_settings 内部键的**单一真相源**（移植自 lib/mcp/settings_keys.dart）。
 *
 * 此前键名字面量散落三处（装配件 kAmapWebKey、service kQweatherKey、
 * 总控 _keyIdentityPrompt）。用户设置页要**枚举并回显**这些键，键名一旦漂移
 * 就会出现「界面说已配置、实际未生效」或反之——故收口到本表。
 *
 * 住**内核 mcp 层**：本表被 repository（读聚合）与 service（Actor 写）共同
 * 依赖，放内核可避免 repository↔service 的域级环。
 */
object SettingsKeys {
    /** 高德 Web 服务 Key（`geo_*` 联网动作 + 静态图）。 */
    const val amapWebKey = "amap_web_key"

    /** 高德静态图数字签名密钥（可选，防 `INVALID_USER_SCODE`）。 */
    const val amapSecret = "amap_secret"

    /** 和风天气 API Key。 */
    const val qweatherKey = "qweather_key"

    /** 和风天气 API Host（**账号专属**；公共域名自 2024 年起全线停用，故本项必填）。 */
    const val qweatherHost = "qweather_host"

    /** 用户身份画像（拼进 MCP 系统提示词）。 */
    const val identityPrompt = "identity_prompt"

    /** 用户预设城市（天气用；用户自设，Agent 无权写入）。 */
    const val weatherLocation = "weather_location"

    /** 日程敏感字段过滤开关（`'1'` 开 / `'0'` 关）。 */
    const val privacyMaskPii = "privacy_mask_pii"

    /** 模糊定位开关（`'1'` 开 / `'0'` 关）。 */
    const val privacyBlurLocation = "privacy_blur_location"

    /** 计算器草稿台内容（UI 会话态，非设置项——仅 `user_save_draft` 命令写）。 */
    const val calculatorDraft = "calculator_draft"

    /** 地图页上次定位点（UI 会话态，非设置项——仅 `user_geo_save_last_location` 命令写）。 */
    const val geoLastLocation = "geo_last_location"

    /** 首页快捷方式钉住的域（用户设置，在能力页选择——仅 `user_set_home_pinned_domain` 命令写）。 */
    const val homePinnedDomain = "home_pinned_domain"

    /** 全部**用户可在设置页改写**的键。 */
    val userWritable: List<String> = listOf(
        amapWebKey,
        amapSecret,
        qweatherKey,
        qweatherHost,
        identityPrompt,
        weatherLocation,
        privacyMaskPii,
        privacyBlurLocation,
    )

    /** 凭证类键（写入后只回显「已配置 + 掩码尾号」，禁回显明文）。 */
    val credentialKeys: List<String> = listOf(
        amapWebKey,
        amapSecret,
        qweatherKey,
    )

    /** 脱敏开关类键（值域 `'1'` / `'0'`）。 */
    val privacySwitchKeys: List<String> = listOf(
        privacyMaskPii,
        privacyBlurLocation,
    )

    /** 非凭证类**可明文回显**的键（如天气数据主机）。 */
    val plainReadableKeys: List<String> = listOf(
        qweatherHost,
        weatherLocation,
    )
}

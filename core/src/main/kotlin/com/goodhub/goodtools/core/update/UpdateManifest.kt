// 更新清单模型（模块：R2 自更新通道移植，源 = lib/update/update_manifest.dart）。
//
// 清单 = 应用内自更新 + 配置热更共用一份 shiguang-update.json（托管格式见
// docs/guide/self-update.md，字段语义与 Dart 版逐字段对齐）。
package com.goodhub.goodtools.core.update

import com.goodhub.goodtools.core.mcp.parseToPlain

/** 更新链路错误：人话消息直出（与 Dart UpdateException 同口径）。 */
class UpdateException(message: String) : Exception(message)

/** 远程下发的功能配置（随清单的 config 段）。 */
data class RemoteConfig(
    val announcement: String? = null,
    val announcementId: String? = null,
    /** 非空时覆盖 MCP initialize 返回的 instructions（配置热更入口）。 */
    val mcpInstructions: String? = null,
    val flags: Map<String, Any?> = emptyMap(),
) {
    companion object {
        val EMPTY = RemoteConfig()

        fun fromPlain(json: Map<*, *>): RemoteConfig {
            @Suppress("UNCHECKED_CAST")
            val flags = (json["flags"] as? Map<String, Any?>) ?: emptyMap<String, Any?>()
            return RemoteConfig(
                announcement = json["announcement"] as? String,
                announcementId = json["announcementId"] as? String,
                mcpInstructions = json["mcpInstructions"] as? String,
                flags = flags,
            )
        }
    }
}

/**
 * 更新清单：versionCode/versionName/apkUrl 必填且类型严格
 * （Dart 侧 FormatException 语义 → [UpdateException]，消息对齐）。
 */
data class UpdateManifest(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String? = null,
    val applicationId: String? = null,
    val changelog: String? = null,
    val config: RemoteConfig = RemoteConfig.EMPTY,
) {
    fun isNewerThan(currentVersionCode: Long): Boolean = versionCode > currentVersionCode

    companion object {
        fun fromPlain(json: Map<*, *>): UpdateManifest {
            val versionCode = json["versionCode"].let {
                if (it is Long) it else throw UpdateException("versionCode 必须是整数")
            }
            val versionName = json["versionName"].let {
                if (it is String) it else throw UpdateException("versionName / apkUrl 缺失或类型错误")
            }
            val apkUrl = json["apkUrl"].let {
                if (it is String) it else throw UpdateException("versionName / apkUrl 缺失或类型错误")
            }
            val config = (json["config"] as? Map<*, *>)?.let { RemoteConfig.fromPlain(it) }
                ?: RemoteConfig.EMPTY
            return UpdateManifest(
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrl,
                sha256 = json["sha256"] as? String,
                applicationId = json["applicationId"] as? String,
                changelog = json["changelog"] as? String,
                config = config,
            )
        }

        /** JSON 文本 → 清单；结构非法抛 [UpdateException]（消息对齐 Dart FormatException 分支）。 */
        fun parse(raw: String): UpdateManifest {
            val plain = try {
                parseToPlain(raw)
            } catch (e: Exception) {
                throw UpdateException("清单格式错误：${e.message}")
            }
            return fromPlain(
                (plain as? Map<*, *>)
                    ?: throw UpdateException("清单格式错误：顶层必须是 JSON 对象"),
            )
        }
    }
}

package com.goodhub.goodtools.core.geo

import java.security.MessageDigest

/**
 * 高德数字签名：对请求参数按 key ASCII 升序拼接 + secret，MD5 → 32 位小写十六进制。
 *
 * 算法（高德开放平台规范）：
 * 1. 取全部请求参数（含 `key`，**不含** `sig`），按参数名 ASCII 升序排序；
 * 2. 依次拼接为 `key1value1key2value2...`（无分隔符）；
 * 3. 末尾追加上 `secret`；
 * 4. 整体 MD5 → 32 位小写 hex，即 `sig`。
 *
 * 移植自 `lib/geo/amap_sign.dart`（Dart `crypto` 包 `md5` → Kotlin `MessageDigest`）。
 */
fun amapSign(params: Map<String, String>, secret: String): String {
    val keys = params.keys.sorted()
    val sb = StringBuilder()
    for (k in keys) {
        sb.append(k)
        sb.append(params.getValue(k))
    }
    sb.append(secret)
    return md5Hex(sb.toString())
}

private fun md5Hex(s: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}

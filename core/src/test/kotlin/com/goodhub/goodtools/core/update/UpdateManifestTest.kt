// 更新清单模型测试（移植自 Dart 版语义：必填/类型严格/版本比较/config 段）。
package com.goodhub.goodtools.core.update

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UpdateManifestTest {

    @Test
    fun `parse 完整清单含 config 段`() {
        val raw = """
        {
          "versionCode": 43, "versionName": "0.1.4", "apkUrl": "https://r2.example/app-43.apk",
          "sha256": "abc123", "applicationId": "com.goodhub.goodtools",
          "changelog": "fix: x",
          "config": {"announcement": "公告", "announcementId": "a1",
                     "mcpInstructions": "instr", "flags": {"k": "v", "n": 7}}
        }
        """.trimIndent()
        val m = UpdateManifest.parse(raw)
        assertEquals(43L, m.versionCode)
        assertEquals("0.1.4", m.versionName)
        assertEquals("https://r2.example/app-43.apk", m.apkUrl)
        assertEquals("abc123", m.sha256)
        assertEquals("com.goodhub.goodtools", m.applicationId)
        assertEquals("fix: x", m.changelog)
        assertEquals("公告", m.config.announcement)
        assertEquals("a1", m.config.announcementId)
        assertEquals("instr", m.config.mcpInstructions)
        assertEquals("v", m.config.flags["k"])
        assertEquals(7L, m.config.flags["n"])
    }

    @Test
    fun `parse 最小清单 config 缺省为空`() {
        val m = UpdateManifest.parse("""{"versionCode":1,"versionName":"0.0.1","apkUrl":"https://e/a.apk"}""")
        assertEquals(1L, m.versionCode)
        assertNull(m.sha256)
        assertNull(m.applicationId)
        assertEquals(RemoteConfig.EMPTY, m.config)
        assertFalse(m.config.flags.isNotEmpty())
    }

    @Test
    fun `parse versionCode 非整数拒绝`() {
        val e = assertThrows<UpdateException> {
            UpdateManifest.parse("""{"versionCode":"43","versionName":"x","apkUrl":"u"}""")
        }
        assertEquals("versionCode 必须是整数", e.message)
    }

    @Test
    fun `parse versionName 或 apkUrl 缺失拒绝`() {
        assertEquals(
            "versionName / apkUrl 缺失或类型错误",
            assertThrows<UpdateException> {
                UpdateManifest.parse("""{"versionCode":1,"apkUrl":"u"}""")
            }.message,
        )
        assertEquals(
            "versionName / apkUrl 缺失或类型错误",
            assertThrows<UpdateException> {
                UpdateManifest.parse("""{"versionCode":1,"versionName":"x"}""")
            }.message,
        )
    }

    @Test
    fun `parse 非法 JSON 人话报错`() {
        val e = assertThrows<UpdateException> { UpdateManifest.parse("{not json") }
        assertTrue(e.message!!.startsWith("清单格式错误"))
    }

    @Test
    fun `parse 顶层非对象拒绝`() {
        val e = assertThrows<UpdateException> { UpdateManifest.parse("[1,2]") }
        assertTrue(e.message!!.startsWith("清单格式错误"))
    }

    @Test
    fun `isNewerThan 严格大于`() {
        val m = UpdateManifest(43L, "0.1.4", "u")
        assertTrue(m.isNewerThan(42L))
        assertFalse(m.isNewerThan(43L))
        assertFalse(m.isNewerThan(44L))
    }
}

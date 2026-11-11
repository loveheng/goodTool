// RemoteConfigStore 测试：热更缓存读回/损坏回退/缺失目录回空配置。
package com.goodhub.goodtools.core.update

import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class RemoteConfigStoreTest {

    @TempDir
    lateinit var tmp: java.io.File

    @Test
    fun `初始为空配置`() {
        val store = RemoteConfigStore()
        assertEquals(RemoteConfig.EMPTY, store.current)
        assertNull(store.current.mcpInstructions)
    }

    @Test
    fun `save 后 load 回读 roundtrip`() {
        val dir = Files.createTempDirectory(tmp.toPath(), "cfg").toFile()
        val config = RemoteConfig(
            announcement = "v0.1.5 发布",
            announcementId = "a42",
            mcpInstructions = "新的 instructions",
            flags = mapOf("flag_a" to true, "flag_b" to "x"),
        )
        val store = RemoteConfigStore()
        store.save(config, dir)
        assertEquals(config, store.current)
        // 新实例从磁盘读回
        val reloaded = RemoteConfigStore().also { it.load(dir) }
        assertEquals(config, reloaded.current)
    }

    @Test
    fun `load 缓存缺失回空配置`() {
        val dir = Files.createTempDirectory(tmp.toPath(), "empty").toFile()
        val store = RemoteConfigStore().also { it.load(dir) }
        assertEquals(RemoteConfig.EMPTY, store.current)
    }

    @Test
    fun `load 缓存损坏回空配置不抛`() {
        val dir = Files.createTempDirectory(tmp.toPath(), "broken").toFile()
        java.io.File(dir, RemoteConfigStore.CACHE_FILE_NAME).writeText("{not json")
        val store = RemoteConfigStore().also { it.load(dir) }
        assertEquals(RemoteConfig.EMPTY, store.current)
    }

    @Test
    fun `save 空字段不写 null 键 flags 空不写`() {
        val dir = Files.createTempDirectory(tmp.toPath(), "sparse").toFile()
        val store = RemoteConfigStore()
        store.save(RemoteConfig(announcement = "only"), dir)
        val raw = java.io.File(dir, RemoteConfigStore.CACHE_FILE_NAME).readText()
        assertTrue(raw.contains("\"announcement\""))
        assertTrue(!raw.contains("announcementId"))
        assertTrue(!raw.contains("flags"))
    }
}

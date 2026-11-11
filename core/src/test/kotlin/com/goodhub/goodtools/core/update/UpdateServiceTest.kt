// UpdateService 测试：源管理/清单校验/包身份防串包/流式下载 sha256。
// HTTP 用 JDK 内置 com.sun.net.httpserver 起本地回环服务（仅 JVM 测试，不进生产）。
package com.goodhub.goodtools.core.update

import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class UpdateServiceTest {

    private val kv = InMemoryKv()

    private lateinit var server: HttpServer
    private var port = 0

    @TempDir
    lateinit var tmp: File

    @BeforeEach
    fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newSingleThreadExecutor()
        server.start()
        port = server.address.port
    }

    @AfterEach
    fun down() {
        server.stop(0)
    }

    private fun url(path: String) = "http://127.0.0.1:$port$path"

    // ---- 源管理 ----

    @Test
    fun `sourceUrl 用户值优先 否则默认源 均无则 null`() {
        val svc = UpdateService(kv, defaultSourceUrl = "https://default.example")
        assertNull(UpdateService(kv).sourceUrl())
        assertEquals("https://default.example", svc.sourceUrl())
        svc.setSourceUrl("https://user.example")
        assertEquals("https://user.example", svc.sourceUrl())
    }

    @Test
    fun `setSourceUrl 空白清除回默认 非 http 拒绝`() {
        val svc = UpdateService(kv, defaultSourceUrl = "https://default.example")
        svc.setSourceUrl("https://user.example")
        svc.setSourceUrl("   ")
        assertEquals("https://default.example", svc.sourceUrl())
        assertEquals("更新源必须是合法的 http(s) URL", assertThrows<UpdateException> {
            svc.setSourceUrl("ftp://x.example")
        }.message)
        assertEquals("更新源必须是合法的 http(s) URL", assertThrows<UpdateException> {
            svc.setSourceUrl("not a url")
        }.message)
    }

    @Test
    fun `manifestUri 补尾斜杠拼清单文件名`() {
        val svc = UpdateService(kv)
        assertEquals("https://e.example/updates/shiguang-update.json", svc.manifestUri("https://e.example/updates"))
        assertEquals("https://e.example/updates/shiguang-update.json", svc.manifestUri("https://e.example/updates/"))
    }

    // ---- check ----

    @Test
    fun `check 源未配置人话报错`() {
        val e = assertThrows<UpdateException> { UpdateService(kv).check("pkg") }
        assertEquals("尚未配置更新源", e.message)
    }

    @Test
    fun `check HTTP 非 200 报错`() {
        server.createContext("/updates") { ex -> ex.sendResponseHeaders(404, -1); ex.close() }
        val svc = UpdateService(kv)
        svc.setSourceUrl(url("/updates"))
        val e = assertThrows<UpdateException> { svc.check("pkg") }
        assertEquals("清单拉取失败：HTTP 404", e.message)
    }

    @Test
    fun `check 成功返回清单`() {
        server.createContext("/updates") { ex ->
            val body = """{"versionCode":44,"versionName":"0.1.5","apkUrl":"${url("/app-44.apk")}"}"""
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        val svc = UpdateService(kv)
        svc.setSourceUrl(url("/updates"))
        val m = svc.check("com.goodhub.goodtools")
        assertEquals(44L, m.versionCode)
        assertTrue(m.isNewerThan(43L))
    }

    @Test
    fun `check applicationId 不符拒绝串包`() {
        server.createContext("/updates") { ex ->
            val body = """{"versionCode":44,"versionName":"0.1.5","apkUrl":"u","applicationId":"com.other.app"}"""
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        val svc = UpdateService(kv)
        svc.setSourceUrl(url("/updates"))
        val e = assertThrows<UpdateException> { svc.check("com.goodhub.goodtools") }
        assertTrue(e.message!!.startsWith("更新包身份不符"))
    }

    @Test
    fun `check 清单未声明 applicationId 不做身份校验`() {
        server.createContext("/updates") { ex ->
            val body = """{"versionCode":44,"versionName":"0.1.5","apkUrl":"u"}"""
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        val svc = UpdateService(kv)
        svc.setSourceUrl(url("/updates"))
        assertEquals(44L, svc.check("com.goodhub.goodtools").versionCode)
    }

    // ---- downloadApk ----

    @Test
    fun `downloadApk 成功落盘且 sha256 匹配`() {
        val payload = ByteArray(150_000) { (it % 251).toByte() }
        val expected = sha256Hex(payload)
        server.createContext("/app.apk") { ex ->
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        val svc = UpdateService(kv)
        var lastReceived = -1
        val file = svc.downloadApk(
            url("/app.apk"),
            expected,
            onProgress = { r: Int, t: Int? ->
                lastReceived = r
                assertEquals(payload.size, t)
            },
            destDir = tmp,
        )
        assertTrue(file.exists())
        assertFalse(file.name.endsWith(".part"))
        assertEquals(payload.size.toLong(), file.length())
        assertEquals(payload.size, lastReceived)
        assertTrue(file.absolutePath.startsWith(tmp.absolutePath))
    }

    @Test
    fun `downloadApk sha256 不匹配删除残留并报错`() {
        server.createContext("/app.apk") { ex ->
            val payload = ByteArray(1024) { 7 }
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        val svc = UpdateService(kv)
        val e = assertThrows<UpdateException> {
            svc.downloadApk(url("/app.apk"), "deadbeef", destDir = tmp)
        }
        assertEquals("SHA-256 校验失败，安装包可能被篡改或下载不完整", e.message)
        assertEquals(0, tmp.listFiles()!!.size)
    }

    @Test
    fun `downloadApk HTTP 非 200 报错`() {
        server.createContext("/app.apk") { ex -> ex.sendResponseHeaders(403, -1); ex.close() }
        val e = assertThrows<UpdateException> {
            UpdateService(kv).downloadApk(url("/app.apk"), destDir = tmp)
        }
        assertEquals("APK 下载失败：HTTP 403", e.message)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return d.joinToString("") { "%02x".format(it) }
    }
}

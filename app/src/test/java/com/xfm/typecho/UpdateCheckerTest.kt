package com.xfm.typecho

import com.xfm.typecho.data.update.UpdateCheckResult
import com.xfm.typecho.data.update.UpdateChecker
import com.xfm.typecho.data.update.UpdateException
import com.xfm.typecho.data.update.UpdateInfo
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class UpdateCheckerTest {

    private val payload = "fake-apk-bytes-for-sha256-check".toByteArray()
    private val sha256 = sha256Hex(payload)

    private fun manifest(
        code: Int = 5,
        url: String = "https://github.com/xfm0797/typecho-android/releases/download/v1.1.0/app.apk",
        size: Long = payload.size.toLong(),
        sha: String = sha256
    ): String = """
        {
          "versionCode": $code,
          "versionName": "1.1.0",
          "apkUrl": "$url",
          "apkSize": $size,
          "sha256": "$sha",
          "releaseNotes": "第一行\n\"新增\" 自动更新",
          "publishedAt": "2027-01-01T12:00:00Z"
        }
    """.trimIndent()

    @Test
    fun `parse reads all fields and unescapes strings`() {
        val info = UpdateInfo.parse(manifest())
        assertEquals(5, info.versionCode)
        assertEquals("1.1.0", info.versionName)
        assertEquals(payload.size.toLong(), info.apkSize)
        assertEquals(sha256, info.sha256)
        assertEquals("第一行\n\"新增\" 自动更新", info.releaseNotes)
        assertEquals("2027-01-01T12:00:00Z", info.publishedAt)
    }

    @Test
    fun `parse rejects invalid manifest`() {
        assertThrows(UpdateException::class.java) { UpdateInfo.parse("not json") }
        assertThrows(UpdateException::class.java) { UpdateInfo.parse("{}") }
        assertThrows(UpdateException::class.java) {
            UpdateInfo.parse(manifest(sha = "too-short"))
        }
        assertThrows(UpdateException::class.java) {
            UpdateInfo.parse(manifest(url = "ftp://example.com/app.apk"))
        }
        assertThrows(UpdateException::class.java) {
            UpdateInfo.parse(manifest(url = "https://example.com/app.apk\r\nX-Evil: 1"))
        }
    }

    @Test
    fun `check detects new version and trusted url`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(manifest(code = 6)))
            val checker = UpdateChecker(
                manifestUrl = server.url("/latest.json").toString(),
                allowedDownloadPrefix = "https://github.com/xfm0797/typecho-android/releases/download/"
            )
            val result = checker.check(5)
            assertTrue(result is UpdateCheckResult.Available)
            assertEquals(6, (result as UpdateCheckResult.Available).info.versionCode)
            assertTrue(checker.isTrustedDownloadUrl(
                "https://github.com/xfm0797/typecho-android/releases/download/v1.1.0/app.apk"
            ))
            assertFalse(checker.isTrustedDownloadUrl("https://evil.example/download/app.apk"))
            assertFalse(checker.isTrustedDownloadUrl(
                "https://github.com/xfm0797/typecho-android/releases/download/../other/app.apk?x=1"
            ))
        }
    }

    @Test
    fun `check returns up to date when version code is not newer`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(manifest(code = 5)))
            val checker = UpdateChecker(manifestUrl = server.url("/latest.json").toString())
            assertEquals(UpdateCheckResult.UpToDate, checker.check(5))
        }
    }

    @Test
    fun `check rejects untrusted apk url`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                manifest(url = "https://evil.example/app.apk")
            ))
            val checker = UpdateChecker(manifestUrl = server.url("/latest.json").toString())
            assertThrows(UpdateException::class.java) { runBlocking { checker.check(1) } }
        }
    }

    @Test
    fun `check throws on http error`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            val checker = UpdateChecker(manifestUrl = server.url("/latest.json").toString())
            assertThrows(UpdateException::class.java) { runBlocking { checker.check(1) } }
        }
    }

    @Test
    fun `downloadApk verifies sha256 and reports progress`() {
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))
                val prefix = server.url("/download/").toString()
                val info = UpdateInfo.parse(
                    manifest(url = prefix + "app.apk", size = payload.size.toLong(), sha = sha256)
                )
                val checker = UpdateChecker(allowedDownloadPrefix = prefix)
                val dir = kotlin.io.path.createTempDirectory("typecho-update-ok").toFile()
                val target = File(dir, "app.apk")
                val progress = mutableListOf<Int>()
                val result = checker.downloadApk(info, target) { progress.add(it) }
                assertEquals(payload.toList(), result.readBytes().toList())
                assertEquals(100, progress.last())
                assertFalse(File(dir, "app.apk.part").exists())
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun `downloadApk rejects wrong sha256 and removes temp file`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))
            val prefix = server.url("/download/").toString()
            val info = UpdateInfo.parse(
                manifest(url = prefix + "app.apk", sha = "0".repeat(64))
            )
            val checker = UpdateChecker(allowedDownloadPrefix = prefix)
            val dir = kotlin.io.path.createTempDirectory("typecho-update-bad").toFile()
            val target = File(dir, "app.apk")
            assertThrows(UpdateException::class.java) {
                runBlocking { checker.downloadApk(info, target) }
            }
            assertFalse(target.exists())
            assertFalse(File(dir, "app.apk.part").exists())
            dir.deleteRecursively()
        }
    }

    @Test
    fun `downloadApk rejects size mismatch`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))
            val prefix = server.url("/download/").toString()
            val info = UpdateInfo.parse(
                manifest(url = prefix + "app.apk", size = payload.size + 1L)
            )
            val checker = UpdateChecker(allowedDownloadPrefix = prefix)
            val dir = kotlin.io.path.createTempDirectory("typecho-update-size").toFile()
            val target = File(dir, "app.apk")
            assertThrows(UpdateException::class.java) {
                runBlocking { checker.downloadApk(info, target) }
            }
            assertFalse(File(dir, "app.apk.part").exists())
            dir.deleteRecursively()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

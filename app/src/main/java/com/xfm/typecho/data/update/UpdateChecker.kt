package com.xfm.typecho.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface UpdateCheckResult {
    data object UpToDate : UpdateCheckResult
    data class Available(val info: UpdateInfo) : UpdateCheckResult
}

/**
 * 从 GitHub Release 的 latest.json 检查新版本，并下载校验 APK。
 *
 * 清单与安装包均使用 HTTPS；下载地址受 allowedDownloadPrefix 白名单约束，
 * 下载过程按 SHA-256 校验完整性，避免中间人替换安装包。
 */
class UpdateChecker(
    private val client: OkHttpClient = defaultClient(),
    private val manifestUrl: String = DEFAULT_MANIFEST_URL,
    private val allowedDownloadPrefix: String = DEFAULT_DOWNLOAD_PREFIX
) {
    companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/xfm0797/typecho-android/releases/latest/download/latest.json"
        const val DEFAULT_DOWNLOAD_PREFIX =
            "https://github.com/xfm0797/typecho-android/releases/download/"
        const val USER_AGENT = "TypechoClient/1.1.0"
        const val MAX_APK_SIZE = 200L * 1024 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun check(currentVersionCode: Int): UpdateCheckResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(manifestUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw UpdateException("检查更新失败（HTTP ${response.code}）")
            }
            val body = response.body?.string().orEmpty()
            val info = UpdateInfo.parse(body)
            if (!isTrustedDownloadUrl(info.apkUrl)) {
                throw UpdateException("更新清单中的下载地址不受信任")
            }
            if (info.versionCode <= currentVersionCode) {
                UpdateCheckResult.UpToDate
            } else {
                UpdateCheckResult.Available(info)
            }
        }
    }

    fun isTrustedDownloadUrl(url: String): Boolean {
        if (!url.startsWith(allowedDownloadPrefix)) return false
        return url.none { it.isWhitespace() || it == '\\' || it == '?' || it == '#' }
    }

    /** 下载到 target，返回校验通过的 File；任何失败都会清理临时文件。 */
    suspend fun downloadApk(
        info: UpdateInfo,
        target: File,
        onProgress: (percent: Int) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        if (!isTrustedDownloadUrl(info.apkUrl)) {
            throw UpdateException("下载地址不受信任")
        }
        val parent = target.parentFile ?: throw UpdateException("下载目录无效")
        if (!parent.exists() && !parent.mkdirs()) throw UpdateException("无法创建下载目录")
        val tmp = File(parent, "${target.name}.part")
        var downloaded = 0L
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val request = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw UpdateException("下载安装包失败（HTTP ${response.code}）")
                }
                val body = response.body ?: throw UpdateException("下载响应为空")
                val headerLength = response.header("Content-Length")?.toLongOrNull()
                if (headerLength != null && headerLength != info.apkSize) {
                    throw UpdateException("安装包大小与更新清单不一致")
                }
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            if (downloaded > MAX_APK_SIZE) {
                                throw UpdateException("安装包超过安全大小限制")
                            }
                            if (downloaded > info.apkSize) {
                                throw UpdateException("下载内容超出更新清单声明的大小")
                            }
                            onProgress(((downloaded * 100) / info.apkSize).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            if (downloaded != info.apkSize) {
                throw UpdateException("安装包下载不完整（$downloaded/${info.apkSize} 字节）")
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(info.sha256, ignoreCase = true)) {
                throw UpdateException("安装包 SHA-256 校验失败，已丢弃下载文件")
            }
            if (target.exists() && !target.delete()) throw UpdateException("无法替换旧安装包")
            if (!tmp.renameTo(target)) throw UpdateException("无法保存下载的安装包")
            onProgress(100)
            target
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }
}

package com.littlekenzy.lumencam.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.littlekenzy.lumencam.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : DownloadState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class ReadyToInstall(val apkFile: File) : DownloadState
    data class Error(val message: String) : DownloadState
}

sealed interface InstallLaunchResult {
    data object Launched : InstallLaunchResult
    data object NeedsUnknownSourcesPermission : InstallLaunchResult
    data class Failed(val message: String) : InstallLaunchResult
}

/**
 * Downloads release APKs directly inside the app into `cacheDir/updates/` with real-time
 * byte progress and triggers Android's native Package Installer via [FileProvider].
 */
@Singleton
class ApkDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Streams [url] directly into an APK file in app cache, following GitHub CDN redirects.
     * Reuses a complete cached file of matching size if already downloaded.
     */
    suspend fun download(
        url: String,
        tagName: String,
        expectedSizeBytes: Long?,
        expectedDigest: String?,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        require(url.startsWith("https://github.com/Tiontec/lucida-android-phone/releases/download/")) { "请从澄影官方仓库下载" }
        requireNotNull(expectedDigest) { "此发行版未提供安装包校验码，请前往发行页核对。" }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeTag = tagName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "LucidaAndroid-$safeTag.apk")
        val part = File(dir, "LucidaAndroid-$safeTag.part.apk")

        fun verify(file: File) {
            check(expectedSizeBytes == null || file.length() == expectedSizeBytes) { "安装包大小不符，请重新下载" }
            val sha = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    sha.update(buffer,0,n)
                }
            }
            check(sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expectedDigest) {
                "安装包校验失败，请重新下载"
            }
            verifyPublisher(file, tagName)
        }
        // Never trust a cached package just because its byte count matches.
        if (target.exists() && expectedSizeBytes != null && expectedSizeBytes > 0L && target.length() == expectedSizeBytes) {
            if (runCatching { verify(target) }.isSuccess) {
                onProgress(expectedSizeBytes, expectedSizeBytes)
                return@withContext target
            }
            target.delete()
        }

        // Prune stale APKs from older releases.
        dir.listFiles()?.forEach { f ->
            if (f != target && f != part) runCatching { f.delete() }
        }

        var conn: HttpURLConnection? = null
        try {
            conn = openFollowingRedirects(url)
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("下载服务器返回 HTTP $code")
            }
            val contentLen = conn.contentLengthLong.takeIf { it > 0L } ?: (expectedSizeBytes ?: -1L)
            onProgress(0L, contentLen)

            conn.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(16 * 1024)
                    var totalRead = 0L
                    var lastEmitMs = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        totalRead += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 60L || (contentLen > 0L && totalRead >= contentLen)) {
                            lastEmitMs = now
                            onProgress(totalRead, contentLen)
                        }
                    }
                    out.flush()
                    if (totalRead < 100_000L) {
                        throw IllegalStateException("APK 文件无效或不完整")
                    }
                }
            }

            verify(part)
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            val finalSize = target.length()
            onProgress(finalSize, finalSize)
            target
        } catch (t: Throwable) {
            runCatching { part.delete() }
            throw t
        } finally {
            conn?.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPublisher(file: File, tag: String) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            else android.content.pm.PackageManager.GET_SIGNATURES
        val apk = checkNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags)) { "无法读取安装包或签名" }
        val installed = pm.getPackageInfo(context.packageName, flags)
        fun certs(info: android.content.pm.PackageInfo) =
            (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
                ?.toSet().orEmpty()
        val trusted = certs(installed)
        check(apk.packageName == context.packageName && trusted.isNotEmpty() && trusted == certs(apk)) {
            "安装包名称或签名不匹配，已阻止安装"
        }
        check(apk.versionCode > installed.versionCode && apk.versionName == VersionComparator.normalize(tag)) {
            "安装包版本与发行信息不符或版本过旧"
        }
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var current = initialUrl
        repeat(6) {
            require(URL(current).protocol == "https") { "无法安全下载此更新" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "LucidaAndroid/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/octet-stream, */*")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("重定向地址为空")
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("下载 APK 时重定向次数过多")
    }

    companion object {
        /** Opens Android's native APK installer directly for [apkFile], or Unknown Sources settings if needed. */
        fun installApk(context: Context, apkFile: File): InstallLaunchResult {
            if (!apkFile.exists() || apkFile.length() == 0L) {
                return InstallLaunchResult.Failed("未找到 APK 文件")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                return runCatching {
                    val settingsIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(settingsIntent)
                    InstallLaunchResult.NeedsUnknownSourcesPermission
                }.getOrElse {
                    InstallLaunchResult.Failed("请在设置中开启安装应用的权限")
                }
            }
            return runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile,
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
                InstallLaunchResult.Launched
            }.getOrElse { t ->
                InstallLaunchResult.Failed(t.message ?: "无法打开安卓安装程序")
            }
        }
    }
}

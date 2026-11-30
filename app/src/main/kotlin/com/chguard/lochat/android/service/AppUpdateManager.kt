package com.chguard.lochat.android.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.chguard.lochat.android.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String,
    val publishedAt: String,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String) : AppUpdateState
    data class Available(val release: AppReleaseInfo) : AppUpdateState
    data class Downloading(
        val release: AppReleaseInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateState
    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val apkFilePath: String,
    ) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

/**
 * Checks GitHub Releases (`BuildConfig.GITHUB_REPO`) for newer APKs, streams the download into cache,
 * and triggers Android's package installer via FileProvider.
 */
class AppUpdateManager(
    private val appContext: Context,
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    // Dedicated clean client so LoChat platform/origin headers are never sent to GitHub.
    private val githubHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    @Volatile
    private var lastCheckAtMs: Long = 0L

    suspend fun checkForUpdates(force: Boolean = false) {
        val current = _state.value
        if (current is AppUpdateState.Downloading || current is AppUpdateState.Checking) return
        val now = System.currentTimeMillis()
        if (!force && lastCheckAtMs > 0L && (now - lastCheckAtMs) < AUTO_CHECK_INTERVAL_MS) {
            return
        }

        mutex.withLock {
            val recheck = _state.value
            if (recheck is AppUpdateState.Downloading || recheck is AppUpdateState.Checking) return
            if (force) {
                _state.value = AppUpdateState.Checking
            }
            lastCheckAtMs = System.currentTimeMillis()

            val result = fetchLatestReleaseFromGitHub()
            result.fold(
                onSuccess = { release ->
                    if (release == null) {
                        _state.value = if (force) {
                            AppUpdateState.UpToDate(BuildConfig.VERSION_NAME)
                        } else {
                            AppUpdateState.Idle
                        }
                    } else if (isRemoteVersionNewer(BuildConfig.VERSION_NAME, release.tagName)) {
                        _state.value = AppUpdateState.Available(release)
                    } else {
                        _state.value = if (force) {
                            AppUpdateState.UpToDate(BuildConfig.VERSION_NAME)
                        } else {
                            AppUpdateState.Idle
                        }
                    }
                },
                onFailure = { err ->
                    _state.value = if (force) {
                        AppUpdateState.Error(err.message ?: "Không kiểm tra được bản cập nhật.")
                    } else {
                        AppUpdateState.Idle
                    }
                },
            )
        }
    }

    suspend fun downloadUpdate(release: AppReleaseInfo) {
        if (_state.value is AppUpdateState.Downloading) return
        mutex.withLock {
            if (_state.value is AppUpdateState.Downloading) return
            _state.value = AppUpdateState.Downloading(
                release = release,
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes.coerceAtLeast(0L),
            )

            val downloadResult = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(appContext.cacheDir, UPDATE_CACHE_DIR).apply { mkdirs() }
                    dir.listFiles()?.forEach { old ->
                        if (old.isFile) runCatching { old.delete() }
                    }
                    val safeName = release.apkFileName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                        .ifBlank { "lochat-update.apk" }
                    val tmpFile = File(dir, "$safeName.tmp")
                    val finalFile = File(dir, safeName)

                    val req = Request.Builder()
                        .url(release.apkDownloadUrl)
                        .header("User-Agent", "LoChat-Android/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()

                    githubHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("Tải bản cập nhật thất bại (HTTP ${resp.code}).")
                        }
                        val body = resp.body ?: error("Dữ liệu file APK trống.")
                        val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes.coerceAtLeast(0L)
                        var downloaded = 0L
                        var lastEmitMs = 0L

                        body.byteStream().use { input ->
                            FileOutputStream(tmpFile).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    downloaded += read
                                    val nowEmit = System.currentTimeMillis()
                                    if (nowEmit - lastEmitMs >= 120L) {
                                        lastEmitMs = nowEmit
                                        val pct = if (total > 0L) {
                                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                        _state.value = AppUpdateState.Downloading(
                                            release = release,
                                            progress = pct,
                                            downloadedBytes = downloaded,
                                            totalBytes = total,
                                        )
                                    }
                                }
                                output.flush()
                            }
                        }
                        if (tmpFile.length() < 100_000L) {
                            tmpFile.delete()
                            error("File APK tải về không hợp lệ.")
                        }
                        if (!tmpFile.renameTo(finalFile)) {
                            tmpFile.copyTo(finalFile, overwrite = true)
                            tmpFile.delete()
                        }
                        finalFile.absolutePath
                    }
                }
            }

            downloadResult.fold(
                onSuccess = { path ->
                    _state.value = AppUpdateState.ReadyToInstall(release, path)
                },
                onFailure = { err ->
                    _state.value = AppUpdateState.Error(err.message ?: "Không tải được bản cập nhật.")
                },
            )
        }
    }

    /**
     * Launches Android's system package installer for the downloaded APK.
     * Returns `false` if the user must grant "Install unknown apps" first (Settings screen opened).
     */
    fun triggerInstall(context: Context, apkFilePath: String): Boolean {
        val file = File(apkFilePath)
        if (!file.isFile) {
            _state.value = AppUpdateState.Error("Không tìm thấy file cài đặt vừa tải.")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    fun dismiss() {
        if (_state.value !is AppUpdateState.Downloading) {
            _state.value = AppUpdateState.Idle
        }
    }

    private suspend fun fetchLatestReleaseFromGitHub(): Result<AppReleaseInfo?> = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LoChat-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            githubHttpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@use null
                if (!resp.isSuccessful) {
                    error("Máy chủ cập nhật phản hồi HTTP ${resp.code}.")
                }
                val body = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body).jsonObject
                if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) return@use null
                val tag = obj["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (tag.isBlank()) return@use null
                val cleanVer = normalizeVersionString(tag)
                val notes = obj["body"]?.jsonPrimitive?.content?.trim().orEmpty()
                val htmlUrl = obj["html_url"]?.jsonPrimitive?.content.orEmpty()
                val publishedAt = obj["published_at"]?.jsonPrimitive?.content.orEmpty()
                val assets = obj["assets"]?.jsonArray.orEmpty().map { it.jsonObject }
                val apkAsset = assets.firstOrNull { a ->
                    val name = a["name"]?.jsonPrimitive?.content.orEmpty()
                    name.endsWith(".apk", ignoreCase = true) && !name.contains("unsigned", ignoreCase = true)
                } ?: assets.firstOrNull { a ->
                    a["name"]?.jsonPrimitive?.content.orEmpty().endsWith(".apk", ignoreCase = true)
                } ?: return@use null

                val dlUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.content.orEmpty()
                if (dlUrl.isBlank()) return@use null

                AppReleaseInfo(
                    tagName = tag,
                    versionName = cleanVer,
                    releaseNotes = notes,
                    apkDownloadUrl = dlUrl,
                    apkFileName = apkAsset["name"]?.jsonPrimitive?.content ?: "LoChat-Android-$tag.apk",
                    apkSizeBytes = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                    htmlUrl = htmlUrl,
                    publishedAt = publishedAt,
                )
            }
        }
    }

    companion object {
        private const val AUTO_CHECK_INTERVAL_MS = 4L * 60L * 60_000L
        private const val UPDATE_CACHE_DIR = "lochat_updates"

        internal fun normalizeVersionString(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V")

        internal fun isRemoteVersionNewer(currentVersion: String, remoteTagOrVersion: String): Boolean {
            val curNorm = normalizeVersionString(currentVersion)
            val remNorm = normalizeVersionString(remoteTagOrVersion)
            if (curNorm.isBlank() || remNorm.isBlank()) return false

            val (curCore, curPre) = splitCoreAndPreRelease(curNorm)
            val (remCore, remPre) = splitCoreAndPreRelease(remNorm)

            val maxLen = maxOf(curCore.size, remCore.size)
            for (i in 0 until maxLen) {
                val c = curCore.getOrElse(i) { 0 }
                val r = remCore.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            if (curPre.isNotEmpty() && remPre.isEmpty()) return true
            if (curPre.isEmpty() && remPre.isNotEmpty()) return false
            if (curPre.isNotEmpty() && remPre.isNotEmpty()) {
                return remPre.compareTo(curPre, ignoreCase = true) > 0
            }
            return false
        }

        private fun splitCoreAndPreRelease(version: String): Pair<List<Int>, String> {
            val withoutMeta = version.substringBefore('+')
            val dashIdx = withoutMeta.indexOf('-')
            val coreStr = if (dashIdx >= 0) withoutMeta.substring(0, dashIdx) else withoutMeta
            val preStr = if (dashIdx >= 0) withoutMeta.substring(dashIdx + 1) else ""
            val nums = coreStr.split('.').map { seg ->
                seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
            return nums to preStr
        }
    }
}

package com.luminatv.app.core.updater

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.luminatv.app.BuildConfig
import com.luminatv.app.core.network.executeCancellable
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class AppUpdateManagerImpl private constructor(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val versionCodeOverride: Int?,
    private val versionNameOverride: String?,
    private val ioDispatcher: CoroutineDispatcher
) : AppUpdateManager {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient,
        json: Json
    ) : this(
        context = context,
        okHttpClient = okHttpClient,
        json = json,
        versionCodeOverride = null,
        versionNameOverride = null,
        ioDispatcher = Dispatchers.IO
    )

    internal constructor(
        context: Context,
        okHttpClient: OkHttpClient,
        json: Json,
        currentVersionCode: Int,
        currentVersionName: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : this(
        context = context,
        okHttpClient = okHttpClient,
        json = json,
        versionCodeOverride = currentVersionCode,
        versionNameOverride = currentVersionName,
        ioDispatcher = ioDispatcher
    )

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    override val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    override val currentVersionCode: Int
        get() = versionCodeOverride ?: BuildConfig.VERSION_CODE

    override val currentVersionName: String
        get() = versionNameOverride ?: BuildConfig.VERSION_NAME

    override suspend fun checkForUpdate(manifestUrl: String): UpdateStatus {
        val trimmedUrl = manifestUrl.trim()
        if (trimmedUrl.isEmpty()) {
            return UpdateStatus.Error("Update manifest URL is empty").also { _status.value = it }
        }

        _status.value = UpdateStatus.Checking
        return try {
            val rawJson = withContext(ioDispatcher) {
                val request = Request.Builder()
                    .url(trimmedUrl)
                    .header("Accept", "application/vnd.github+json, application/json")
                    .get()
                    .build()
                okHttpClient.executeCancellable(request).use { response ->
                    if (!response.isSuccessful) {
                        error("Update check failed (HTTP ${response.code})")
                    }
                    response.body?.string()?.takeIf { it.isNotBlank() }
                        ?: error("Update manifest response was empty")
                }
            }

            val remoteInfo = parseUpdateInfo(rawJson)
            val nextStatus = if (isNewerVersion(remoteInfo, currentVersionCode, currentVersionName)) {
                UpdateStatus.Available(remoteInfo)
            } else {
                UpdateStatus.UpToDate
            }
            _status.value = nextStatus
            nextStatus
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            UpdateStatus.Error(
                message = throwable.message ?: "Failed to check for updates",
                cause = throwable
            ).also { _status.value = it }
        }
    }

    override suspend fun downloadUpdate(info: UpdateInfo): UpdateStatus {
        if (info.apkUrl.isBlank()) {
            return UpdateStatus.Error("Update APK URL is missing").also { _status.value = it }
        }

        _status.value = UpdateStatus.Downloading(progressPercent = 0, info = info)
        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        val targetFile = File(updatesDir, UPDATE_APK_NAME)
        val tempFile = File(updatesDir, "$UPDATE_APK_NAME.part")

        return try {
            withContext(ioDispatcher) {
                val request = Request.Builder()
                    .url(info.apkUrl)
                    .get()
                    .build()
                okHttpClient.executeCancellable(request).use { response ->
                    if (!response.isSuccessful) {
                        error("APK download failed (HTTP ${response.code})")
                    }
                    val body = response.body ?: error("APK download response body was empty")
                    val totalBytes = body.contentLength().takeIf { it > 0L }
                        ?: info.fileSizeBytes?.takeIf { it > 0L }
                        ?: -1L

                    var downloadedBytes = 0L
                    var lastReportedPercent = 0
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read
                                if (totalBytes > 0L) {
                                    val percent = ((downloadedBytes * 100L) / totalBytes)
                                        .toInt()
                                        .coerceIn(0, 100)
                                    if (percent != lastReportedPercent) {
                                        lastReportedPercent = percent
                                        _status.value = UpdateStatus.Downloading(
                                            progressPercent = percent,
                                            info = info
                                        )
                                    }
                                }
                            }
                            output.flush()
                        }
                    }

                    if (targetFile.exists()) {
                        targetFile.delete()
                    }
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }
                }
            }

            UpdateStatus.ReadyToInstall(apkFile = targetFile, info = info)
                .also { _status.value = it }
        } catch (cancelled: CancellationException) {
            tempFile.delete()
            throw cancelled
        } catch (throwable: Throwable) {
            tempFile.delete()
            UpdateStatus.Error(
                message = throwable.message ?: "Failed to download update",
                cause = throwable
            ).also { _status.value = it }
        }
    }

    override fun installUpdate(apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            _status.value = UpdateStatus.Error("Downloaded APK file is missing")
            return false
        }

        return try {
            val authority = "${context.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(context, authority, apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
            true
        } catch (e: ActivityNotFoundException) {
            _status.value = UpdateStatus.Error("No package installer available", e)
            false
        } catch (e: SecurityException) {
            _status.value = UpdateStatus.Error("Permission denied launching package installer", e)
            false
        } catch (e: IllegalArgumentException) {
            _status.value = UpdateStatus.Error("Failed to expose APK via FileProvider", e)
            false
        }
    }

    override fun resetStatus() {
        _status.value = UpdateStatus.Idle
    }

    internal fun parseUpdateInfo(rawJson: String): UpdateInfo {
        val root = json.parseToJsonElement(rawJson).jsonObject
        return when {
            "versionCode" in root && "apkUrl" in root -> {
                val manifest = json.decodeFromString<CustomVersionManifest>(rawJson)
                require(manifest.apkUrl.isNotBlank()) { "Manifest apkUrl is blank" }
                UpdateInfo(
                    versionCode = manifest.versionCode,
                    versionName = manifest.versionName,
                    apkUrl = manifest.apkUrl,
                    changelog = manifest.changelog,
                    fileSizeBytes = manifest.fileSizeBytes
                )
            }

            "tag_name" in root && "assets" in root -> {
                val release = json.decodeFromString<GitHubReleaseResponse>(rawJson)
                val apkAsset = release.assets.firstOrNull { asset ->
                    asset.name.endsWith(".apk", ignoreCase = true) &&
                        asset.browserDownloadUrl.isNotBlank()
                } ?: error("No .apk asset found in GitHub release ${release.tagName}")

                val (parsedCode, cleanVersionName) = parseGitHubTag(
                    tagName = release.tagName,
                    fallbackName = release.name
                )
                UpdateInfo(
                    versionCode = parsedCode,
                    versionName = cleanVersionName,
                    apkUrl = apkAsset.browserDownloadUrl,
                    changelog = release.body.orEmpty().trim(),
                    fileSizeBytes = apkAsset.size,
                    releaseTag = release.tagName
                )
            }

            else -> throw IllegalArgumentException("Unsupported update manifest JSON format")
        }
    }

    internal fun isNewerVersion(
        remote: UpdateInfo,
        currentCode: Int,
        currentName: String
    ): Boolean {
        if (remote.versionCode > 0) {
            return remote.versionCode > currentCode
        }
        return compareSemanticVersions(remote.versionName, currentName) > 0
    }

    private fun parseGitHubTag(tagName: String, fallbackName: String?): Pair<Int, String> {
        val raw = tagName.ifBlank { fallbackName.orEmpty() }.trim()
        val stripped = raw.removePrefix("v").removePrefix("V")
        val plusIndex = stripped.indexOf('+')
        if (plusIndex != -1) {
            val versionPart = stripped.substring(0, plusIndex).trim()
            val codePart = stripped.substring(plusIndex + 1).trim().toIntOrNull() ?: 0
            return codePart to versionPart.ifBlank { stripped }
        }
        return 0 to stripped.ifBlank { raw }
    }

    internal fun compareSemanticVersions(remote: String, current: String): Int {
        val remoteParts = extractNumericSegments(remote)
        val currentParts = extractNumericSegments(current)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return 0
    }

    private fun extractNumericSegments(version: String): List<Int> {
        val core = version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        if (core.isBlank()) return emptyList()
        return core.split('.').map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    @Serializable
    private data class CustomVersionManifest(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val changelog: String = "",
        val fileSizeBytes: Long? = null
    )

    @Serializable
    private data class GitHubReleaseResponse(
        @SerialName("tag_name") val tagName: String,
        val name: String? = null,
        val body: String? = null,
        val assets: List<GitHubReleaseAsset> = emptyList()
    )

    @Serializable
    private data class GitHubReleaseAsset(
        val name: String,
        @SerialName("browser_download_url") val browserDownloadUrl: String,
        val size: Long? = null
    )

    private companion object {
        const val UPDATES_DIR_NAME = "updates"
        const val UPDATE_APK_NAME = "luminatv-update.apk"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}

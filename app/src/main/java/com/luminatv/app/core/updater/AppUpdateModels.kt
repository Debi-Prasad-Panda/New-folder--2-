package com.luminatv.app.core.updater

import java.io.File

/**
 * Metadata describing an available LuminaTV application update.
 */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelog: String = "",
    val fileSizeBytes: Long? = null,
    val releaseTag: String? = null
)

/**
 * Lifecycle states for in-app update checks, downloads, and installation.
 */
sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class Available(val info: UpdateInfo) : UpdateStatus
    data class Downloading(
        val progressPercent: Int,
        val info: UpdateInfo? = null
    ) : UpdateStatus

    data class ReadyToInstall(
        val apkFile: File,
        val info: UpdateInfo? = null
    ) : UpdateStatus

    data object UpToDate : UpdateStatus
    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : UpdateStatus
}

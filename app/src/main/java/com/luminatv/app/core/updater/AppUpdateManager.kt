package com.luminatv.app.core.updater

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/**
 * Manages checking for application updates, downloading APKs with progress,
 * and launching the Android package installer.
 */
interface AppUpdateManager {
    val status: StateFlow<UpdateStatus>
    val currentVersionCode: Int
    val currentVersionName: String

    suspend fun checkForUpdate(manifestUrl: String = DEFAULT_UPDATE_MANIFEST_URL): UpdateStatus
    suspend fun downloadUpdate(info: UpdateInfo): UpdateStatus
    fun installUpdate(apkFile: File): Boolean
    fun resetStatus()

    companion object {
        const val DEFAULT_UPDATE_MANIFEST_URL =
            "https://api.github.com/repos/Debi-Prasad-Panda/New-folder--2-/releases/latest"
    }
}

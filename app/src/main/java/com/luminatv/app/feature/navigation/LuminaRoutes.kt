package com.luminatv.app.feature.navigation

import kotlinx.serialization.Serializable

sealed interface LuminaRoute {
    @Serializable
    data class Setup(
        val isAddProfileMode: Boolean = false,
        val editingProfileId: String? = null
    ) : LuminaRoute

    @Serializable
    data object MainShell : LuminaRoute
}

enum class TopLevelTab(
    val testTag: String,
    val label: String
) {
    HOME(testTag = "nav_home", label = "Home"),
    CHANNELS(testTag = "nav_channels", label = "Channels"),
    VOD(testTag = "nav_vod", label = "Movies"),
    GUIDE(testTag = "nav_guide", label = "TV Guide"),
    LIBRARY(testTag = "nav_library", label = "Library"),
    SETTINGS(testTag = "nav_settings", label = "Settings")
}

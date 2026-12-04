package com.luminatv.app.feature.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.ThemeMode

@Composable
fun ChannelsPlaceholderScreen(
    initialFilter: ChannelFilterState? = null,
    onConsumeInitialFilter: () -> Unit = {},
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    LaunchedEffect(initialFilter) {
        if (initialFilter != null) {
            onConsumeInitialFilter()
        }
    }
    PlaceholderScaffold(
        title = "Channels Explorer",
        subtitle = buildString {
            append("Multi-facet filtering, List/Grid/Compact EPG modes, and manual language overrides arrive in Milestone M4B.")
            if (initialFilter != null && initialFilter.selectedCategories.isNotEmpty()) {
                append("\nQueued filter: ${initialFilter.selectedCategories.joinToString()}")
            }
        },
        testTag = "channels_placeholder_screen",
        modifier = modifier
    )
}

@Composable
fun GuidePlaceholderScreen(
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    PlaceholderScaffold(
        title = "TV Guide",
        subtitle = "Synchronized 2D IST (UTC+05:30) timeline & NOW needle are implemented in Milestone M5.",
        testTag = "guide_placeholder_screen",
        modifier = modifier
    )
}

@Composable
fun LibraryPlaceholderScreen(
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit = { _, _ -> },
    onApplySmartView: (ChannelFilterState) -> Unit = {},
    modifier: Modifier = Modifier
) {
    PlaceholderScaffold(
        title = "Library",
        subtitle = "Drag-to-reorder Favorites, Watch History, Smart Views, and Custom Channel Lists arrive in Milestone M4B.",
        testTag = "library_placeholder_screen",
        modifier = modifier
    )
}

@Composable
fun SettingsPlaceholderScreen(
    onNavigateToAddProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    PlaceholderScaffold(
        title = "Settings & Diagnostics",
        subtitle = "Theme switching, preferred languages, buffer/Data-Saver controls, parental PIN, and Bulk Health Checker arrive in Milestone M4B.",
        testTag = "settings_placeholder_screen",
        modifier = modifier
    ) {
        Button(
            onClick = onNavigateToAddProfile,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            modifier = Modifier.testTag("settings_add_profile_btn")
        ) {
            Text("Add Profile")
        }
    }
}

@Composable
private fun PlaceholderScaffold(
    title: String,
    subtitle: String,
    testTag: String,
    modifier: Modifier = Modifier,
    extraContent: @Composable () -> Unit = {}
) {
    val colors = ObsidianTheme.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .padding(24.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                extraContent()
            }
        }
    }
}

@Preview(name = "Placeholders Dark", showBackground = true, widthDp = 412)
@Composable
private fun PlaceholderScreensDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        SettingsPlaceholderScreen(onNavigateToAddProfile = {})
    }
}

@Preview(name = "Placeholders Light", showBackground = true, widthDp = 412)
@Composable
private fun PlaceholderScreensLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        GuidePlaceholderScreen()
    }
}

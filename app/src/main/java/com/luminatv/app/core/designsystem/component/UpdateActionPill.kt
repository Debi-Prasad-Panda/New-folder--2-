package com.luminatv.app.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ThemeMode

@Immutable
sealed interface UpdatePillState {
    data object Hidden : UpdatePillState

    data class Available(
        val versionName: String,
        val changelog: String = "",
        val sizeLabel: String? = null
    ) : UpdatePillState

    data class Downloading(
        val progressPercent: Int,
        val versionName: String = ""
    ) : UpdatePillState

    data class ReadyToInstall(
        val versionName: String = ""
    ) : UpdatePillState
}

/**
 * BitChord-inspired animated top-right frosted glass Update pill.
 * - Available: pulsing accent dot + download icon + "Update"
 * - Downloading: morphs into circular + linear progress indicator with percentage
 * - ReadyToInstall: morphs into glowing "Install" action pill
 */
@Composable
fun UpdateActionPill(
    state: UpdatePillState,
    onStartUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDetailsDialog by remember { mutableStateOf(false) }

    val availableState = state as? UpdatePillState.Available
    if (showDetailsDialog && availableState != null) {
        UpdateDetailsDialog(
            versionName = availableState.versionName,
            changelog = availableState.changelog,
            sizeLabel = availableState.sizeLabel,
            onConfirmUpdate = {
                showDetailsDialog = false
                onStartUpdate()
            },
            onDismiss = { showDetailsDialog = false }
        )
    }

    AnimatedVisibility(
        visible = state !is UpdatePillState.Hidden,
        enter = fadeIn(tween(220)) + scaleIn(
            initialScale = 0.85f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        ),
        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.85f),
        modifier = modifier
    ) {
        val colors = ObsidianTheme.colors
        val targetBorderColor = when (state) {
            is UpdatePillState.ReadyToInstall -> colors.success.copy(alpha = 0.65f)
            is UpdatePillState.Downloading -> colors.accent.copy(alpha = 0.55f)
            else -> colors.accent.copy(alpha = 0.42f)
        }
        val animatedBorderColor by animateColorAsState(
            targetValue = targetBorderColor,
            animationSpec = tween(250),
            label = "updatePillBorder"
        )

        val isClickable = state is UpdatePillState.Available || state is UpdatePillState.ReadyToInstall

        Surface(
            onClick = {
                when (state) {
                    is UpdatePillState.Available -> showDetailsDialog = true
                    is UpdatePillState.ReadyToInstall -> onInstallUpdate()
                    is UpdatePillState.Downloading, UpdatePillState.Hidden -> Unit
                }
            },
            enabled = isClickable,
            shape = CircleShape,
            color = colors.glassSurfaceElevated,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, animatedBorderColor),
            modifier = Modifier
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
                .testTag("update_action_pill")
        ) {
            Box(
                modifier = Modifier.background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            colors.accentGlow.copy(alpha = 0.22f),
                            Color.Transparent
                        )
                    )
                )
            ) {
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(150))
                    },
                    label = "updatePillContent"
                ) { current ->
                    when (current) {
                        is UpdatePillState.Available -> AvailablePillContent()
                        is UpdatePillState.Downloading -> DownloadingPillContent(
                            progressPercent = current.progressPercent
                        )
                        is UpdatePillState.ReadyToInstall -> ReadyToInstallPillContent()
                        UpdatePillState.Hidden -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun AvailablePillContent() {
    val colors = ObsidianTheme.colors
    val infiniteTransition = rememberInfiniteTransition(label = "updatePulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(10.dp)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = pulseAlpha))
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(colors.accent)
            )
        }
        Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = "Update available",
            tint = colors.accent,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = "Update",
            style = MaterialTheme.typography.labelLarge,
            color = colors.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun DownloadingPillContent(progressPercent: Int) {
    val colors = ObsidianTheme.colors
    val clamped = progressPercent.coerceIn(0, 100)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped / 100f,
        animationSpec = tween(200),
        label = "downloadProgress"
    )

    Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            CircularProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.size(15.dp),
                color = colors.accent,
                trackColor = colors.accent.copy(alpha = 0.2f),
                strokeWidth = 2.dp,
                strokeCap = StrokeCap.Round
            )
            Text(
                text = "$clamped%",
                style = ObsidianTextStyles.badgeCount,
                color = colors.textPrimary,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .width(56.dp)
                .height(2.dp)
                .clip(CircleShape),
            color = colors.accent,
            trackColor = colors.accent.copy(alpha = 0.18f),
            strokeCap = StrokeCap.Round
        )
    }
}

@Composable
private fun ReadyToInstallPillContent() {
    val colors = ObsidianTheme.colors
    Row(
        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = "Install update",
            tint = colors.success,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = "Install",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
fun UpdateDetailsDialog(
    versionName: String,
    changelog: String,
    onConfirmUpdate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sizeLabel: String? = null
) {
    val colors = ObsidianTheme.colors
    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            modifier = modifier
                .fillMaxWidth()
                .testTag("update_details_dialog"),
            shape = RoundedCornerShape(24.dp),
            containerColor = colors.glassSurfaceElevated,
            borderColor = colors.accent.copy(alpha = 0.35f),
            shadowElevation = 18.dp,
            contentPadding = PaddingValues(20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Update Available",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = buildString {
                                    append("v")
                                    append(versionName.removePrefix("v"))
                                    if (!sizeLabel.isNullOrBlank()) {
                                        append(" • ")
                                        append(sizeLabel)
                                    }
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp, max = 220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceVariant.copy(alpha = 0.65f))
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = changelog.ifBlank {
                            "Includes performance improvements, glassmorphic UI refinements, and playback stability fixes."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("update_dialog_later_btn")
                    ) {
                        Text(
                            text = "Later",
                            color = colors.textSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onConfirmUpdate,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = if (colors.isDark) Color(0xFF041C2B) else Color.White
                        ),
                        modifier = Modifier.testTag("update_dialog_confirm_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Update",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Update Pill States Dark", showBackground = true, backgroundColor = 0xFF07090F)
@Composable
private fun UpdateActionPillDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UpdateActionPill(
                state = UpdatePillState.Available("2.4.0", "- Frosted glass UI\n- Faster zapping"),
                onStartUpdate = {},
                onInstallUpdate = {}
            )
            UpdateActionPill(
                state = UpdatePillState.Downloading(64, "2.4.0"),
                onStartUpdate = {},
                onInstallUpdate = {}
            )
            UpdateActionPill(
                state = UpdatePillState.ReadyToInstall("2.4.0"),
                onStartUpdate = {},
                onInstallUpdate = {}
            )
        }
    }
}

@Preview(name = "Update Details Dialog Light", showBackground = true, widthDp = 380, heightDp = 420)
@Composable
private fun UpdateDetailsDialogLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        UpdateDetailsDialog(
            versionName = "2.4.0",
            changelog = "• BitChord-inspired frosted glass UI\n• Top-right animated update pill\n• Improved HLS buffer stability",
            sizeLabel = "18.4 MB",
            onConfirmUpdate = {},
            onDismiss = {}
        )
    }
}

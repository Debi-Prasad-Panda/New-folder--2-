package com.luminatv.app.feature.guide

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Immutable
data class GuideProgramDetail(
    val channel: ChannelSummary,
    val program: EpgProgram,
    val isLive: Boolean,
    val formattedTimeRange: String,
    val isReminderSet: Boolean = false
)

@Immutable
data class GuideUiState(
    val isLoading: Boolean = true,
    val channels: List<ChannelSummary> = emptyList(),
    val programsByChannelId: Map<String, List<EpgProgram>> = emptyMap(),
    val selectedLanguage: LanguageCode? = null,
    val selectedCategory: String? = null,
    val availableLanguages: List<LanguageFacetCount> = emptyList(),
    val availableCategories: List<CategoryFacetCount> = emptyList(),
    val windowStartEpochMs: Long = 0L,
    val windowEndEpochMs: Long = 0L,
    val nowEpochMs: Long = System.currentTimeMillis(),
    val selectedProgramDetail: GuideProgramDetail? = null,
    val remindedProgramKeys: Set<String> = emptySet(),
    val jumpToNowSignal: Int = 0,
    val timezoneLabel: String = GuideTimeFormatter.formatTimezoneBadge(ZoneId.systemDefault())
)

internal object GuideTimeFormatter {
    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("hh:mm a", Locale.getDefault())

    fun formatLocalTime(
        epochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(zoneId)
        return timeFormatter.format(zoned)
    }

    fun formatTimeRange(
        startEpochMs: Long,
        endEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String = "${formatLocalTime(startEpochMs, zoneId)} – ${formatLocalTime(endEpochMs, zoneId)}"

    fun formatTimezoneBadge(zoneId: ZoneId = ZoneId.systemDefault()): String {
        val now = Instant.now().atZone(zoneId)
        val offsetId = now.offset.id.let { if (it == "Z") "+00:00" else it }
        val shortName = if (zoneId.id == "Asia/Kolkata") {
            "IST"
        } else {
            zoneId.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        }
        return "$shortName • UTC$offsetId"
    }

    fun programReminderKey(program: EpgProgram): String =
        "${program.epgChannelId}_${program.startTimeEpochMs}"
}

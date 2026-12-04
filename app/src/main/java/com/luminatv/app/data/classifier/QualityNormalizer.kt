package com.luminatv.app.data.classifier

import com.luminatv.app.core.model.QualityTier
import javax.inject.Inject
import javax.inject.Singleton

data class NormalizedQuality(
    val tier: QualityTier,
    val isHevc: Boolean,
    val is60Fps: Boolean
)

@Singleton
class QualityNormalizer @Inject constructor() {

    fun normalize(
        qualityHint: String?,
        channelName: String = ""
    ): NormalizedQuality {
        val combined = "${qualityHint.orEmpty()} $channelName".trim()
        if (combined.isEmpty()) {
            return NormalizedQuality(
                tier = QualityTier.UNKNOWN,
                isHevc = false,
                is60Fps = false
            )
        }

        val tier = when {
            UHD_REGEX.containsMatchIn(combined) -> QualityTier.UHD_4K
            FHD_REGEX.containsMatchIn(combined) -> QualityTier.FHD_1080P
            HD_REGEX.containsMatchIn(combined) -> QualityTier.HD_720P
            SD_REGEX.containsMatchIn(combined) -> QualityTier.SD
            else -> QualityTier.UNKNOWN
        }

        return NormalizedQuality(
            tier = tier,
            isHevc = HEVC_REGEX.containsMatchIn(combined),
            is60Fps = FPS60_REGEX.containsMatchIn(combined)
        )
    }

    private companion object {
        const val FPS_SUFFIX = "(?:(?:24|25|30|50|60|120)(?:\\s*FPS)?)"
        const val TIER_BOUNDARY = "(?:(?![a-z0-9])|(?=$FPS_SUFFIX(?![a-z0-9])))"

        val UHD_REGEX = Regex(
            "(?<![a-z0-9])(?:(?:4K|UHD|ULTRA[\\s-]*HD|2160P)$TIER_BOUNDARY|2160(?![a-z0-9]))",
            RegexOption.IGNORE_CASE
        )
        val FHD_REGEX = Regex(
            "(?<![a-z0-9])(?:(?:1080[PI]|FHD|FULL[\\s-]*HD)$TIER_BOUNDARY|1080(?![a-z0-9]))",
            RegexOption.IGNORE_CASE
        )
        val HD_REGEX = Regex(
            "(?<![a-z0-9])(?:(?:720P|HD)$TIER_BOUNDARY|720(?![a-z0-9]))",
            RegexOption.IGNORE_CASE
        )
        val SD_REGEX = Regex(
            "(?<![a-z0-9])(?:(?:SD|480[PI]|576[PI]|360P)$TIER_BOUNDARY|(?:480|576|360)(?![a-z0-9]))",
            RegexOption.IGNORE_CASE
        )
        val HEVC_REGEX = Regex("\\b(HEVC|H\\.?265|X265)\\b", RegexOption.IGNORE_CASE)
        val FPS60_REGEX = Regex(
            "(?<![a-z0-9])(?:60\\s*FPS|(?:4K|UHD|ULTRA[\\s-]*HD|FHD|FULL[\\s-]*HD|HD|SD|2160P|1080[PI]|720P|576[PI]|480[PI]|360P)60(?:\\s*FPS)?)(?![a-z0-9])",
            RegexOption.IGNORE_CASE
        )
    }
}

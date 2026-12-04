package com.luminatv.app.data.sync

import com.luminatv.app.core.model.RawChannel
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

object ChannelStableKeyGenerator {

    fun generate(
        profileId: String,
        raw: RawChannel,
        seenKeys: MutableSet<String>? = null
    ): String {
        val cleanProfileId = profileId.trim()
        val extId = raw.externalId?.trim()
        val baseKey = if (!extId.isNullOrEmpty()) {
            "$cleanProfileId:ext:$extId"
        } else {
            val normalizedName = raw.name.trim().lowercase(Locale.ROOT)
            val normalizedUrl = raw.streamUrl.substringBefore('?').trim()
            val hash = sha256HexPrefix("$normalizedName|$normalizedUrl", length = 24)
            "$cleanProfileId:hash:$hash"
        }

        if (seenKeys == null) {
            return baseKey
        }

        var candidate = baseKey
        var suffix = 2
        while (!seenKeys.add(candidate)) {
            candidate = "$baseKey#$suffix"
            suffix++
        }
        return candidate
    }

    private fun sha256HexPrefix(input: String, length: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                val value = b.toInt() and 0xFF
                append(HEX_CHARS[value ushr 4])
                append(HEX_CHARS[value and 0x0F])
            }
        }
        return if (hex.length <= length) hex else hex.substring(0, length)
    }

    private const val HEX_CHARS = "0123456789abcdef"
}

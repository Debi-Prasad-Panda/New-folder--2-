package com.luminatv.app.data.repository

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.StreamHealthStatus

@Immutable
data class CustomChannelList(
    val id: Long,
    val name: String,
    val sortOrder: Int,
    val channelCount: Int,
    val createdAtEpochMs: Long
)

@Immutable
data class ChannelHealthTarget(
    val stableKey: String,
    val profileId: String,
    val streamUrl: String,
    val httpHeaders: Map<String, String> = emptyMap()
)

data class StreamHealthUpdate(
    val status: StreamHealthStatus,
    val httpStatusCode: Int? = null,
    val latencyMs: Long? = null,
    val errorMessage: String? = null
)

package com.luminatv.app.data.adapter

import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.PlaylistFetchResult
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.RawEpgProgram
import com.luminatv.app.core.model.SeriesEpisode
import com.luminatv.app.core.model.SeriesItem
import com.luminatv.app.core.model.VodItem

interface IptvSourceAdapter {
    suspend fun testConnection(profile: IptvProfile, secret: ProfileSecret): Result<ConnectionPreview>
    suspend fun fetchPlaylist(profile: IptvProfile, secret: ProfileSecret): Result<PlaylistFetchResult>
    suspend fun fetchEpg(profile: IptvProfile, secret: ProfileSecret): Result<List<RawEpgProgram>>

    suspend fun fetchVodStreams(profile: IptvProfile, secret: ProfileSecret): Result<List<VodItem>> =
        Result.success(emptyList())

    suspend fun fetchSeries(profile: IptvProfile, secret: ProfileSecret): Result<List<SeriesItem>> =
        Result.success(emptyList())

    suspend fun fetchSeriesEpisodes(
        profile: IptvProfile,
        secret: ProfileSecret,
        seriesId: String
    ): Result<List<SeriesEpisode>> = Result.success(emptyList())
}

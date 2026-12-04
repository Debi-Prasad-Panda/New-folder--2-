package com.luminatv.app.data.adapter

import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.PlaylistFetchResult
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.RawEpgProgram

interface IptvSourceAdapter {
    suspend fun testConnection(profile: IptvProfile, secret: ProfileSecret): Result<ConnectionPreview>
    suspend fun fetchPlaylist(profile: IptvProfile, secret: ProfileSecret): Result<PlaylistFetchResult>
    suspend fun fetchEpg(profile: IptvProfile, secret: ProfileSecret): Result<List<RawEpgProgram>>
}

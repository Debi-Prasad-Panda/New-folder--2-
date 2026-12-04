package com.luminatv.app.core.security

import com.luminatv.app.core.model.ProfileSecret

interface CredentialVault {
    suspend fun saveSecret(profileId: String, secret: ProfileSecret)
    suspend fun getSecret(profileId: String): ProfileSecret?
    suspend fun deleteSecret(profileId: String)
}

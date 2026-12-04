package com.luminatv.app.core.security

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.crypto.tink.Aead
import com.luminatv.app.core.model.ProfileSecret
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.Base64
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class CredentialVaultImpl(
    private val dataStore: DataStore<Preferences>,
    private val aead: Aead,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val json: Json = DEFAULT_JSON
) : CredentialVault {

    override suspend fun saveSecret(profileId: String, secret: ProfileSecret) {
        require(profileId.isNotBlank()) { "Profile identifier must not be blank" }
        withContext(ioDispatcher) {
            val plaintext = json.encodeToString(secret).toByteArray(Charsets.UTF_8)
            val aad = associatedDataFor(profileId)
            val ciphertext = try {
                aead.encrypt(plaintext, aad)
            } catch (e: KeystoreUnavailableException) {
                throw SecurityStorageException(
                    message = "Secure keystore is unavailable while saving credentials",
                    reason = SecurityStorageException.Reason.KEYSTORE_UNAVAILABLE,
                    cause = e
                )
            } catch (e: GeneralSecurityException) {
                throw SecurityStorageException(
                    message = "Failed to encrypt profile credentials",
                    reason = SecurityStorageException.Reason.ENCRYPTION_FAILED,
                    cause = e
                )
            } finally {
                plaintext.fill(0)
            }

            val encoded = Base64.getEncoder().encodeToString(ciphertext)
            try {
                dataStore.edit { prefs ->
                    prefs[keyFor(profileId)] = encoded
                }
            } catch (e: IOException) {
                throw SecurityStorageException(
                    message = "Failed to persist encrypted credentials",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }
        }
    }

    override suspend fun getSecret(profileId: String): ProfileSecret? {
        if (profileId.isBlank()) return null
        return withContext(ioDispatcher) {
            val encoded = try {
                dataStore.data.first()[keyFor(profileId)]
            } catch (e: IOException) {
                throw SecurityStorageException(
                    message = "Failed to read encrypted credentials from storage",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            } ?: return@withContext null

            if (encoded.isBlank()) {
                throw SecurityStorageException(
                    message = "Stored credential payload is empty",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA
                )
            }

            val cipherBytes = try {
                Base64.getDecoder().decode(encoded)
            } catch (e: IllegalArgumentException) {
                throw SecurityStorageException(
                    message = "Stored credential payload is not valid Base64",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }

            val aad = associatedDataFor(profileId)
            val plaintext = try {
                aead.decrypt(cipherBytes, aad)
            } catch (e: KeystoreUnavailableException) {
                throw SecurityStorageException(
                    message = "Secure keystore is unavailable while reading credentials",
                    reason = SecurityStorageException.Reason.KEYSTORE_UNAVAILABLE,
                    cause = e
                )
            } catch (e: GeneralSecurityException) {
                throw SecurityStorageException(
                    message = "Failed to decrypt profile credentials",
                    reason = SecurityStorageException.Reason.DECRYPTION_FAILED,
                    cause = e
                )
            }

            try {
                json.decodeFromString<ProfileSecret>(plaintext.toString(Charsets.UTF_8))
            } catch (e: SerializationException) {
                throw SecurityStorageException(
                    message = "Decrypted credential payload is malformed",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            } catch (e: IllegalArgumentException) {
                throw SecurityStorageException(
                    message = "Decrypted credential payload is invalid",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            } finally {
                plaintext.fill(0)
            }
        }
    }

    override suspend fun deleteSecret(profileId: String) {
        if (profileId.isBlank()) return
        withContext(ioDispatcher) {
            try {
                dataStore.edit { prefs ->
                    prefs.remove(keyFor(profileId))
                }
            } catch (e: IOException) {
                throw SecurityStorageException(
                    message = "Failed to delete stored credentials",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }
        }
    }

    private fun keyFor(profileId: String) = stringPreferencesKey("secret_$profileId")

    private fun associatedDataFor(profileId: String): ByteArray =
        "luminatv.credential.v1:$profileId".toByteArray(Charsets.UTF_8)

    companion object {
        private val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

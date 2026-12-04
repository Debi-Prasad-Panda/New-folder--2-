package com.luminatv.app.core.security

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.crypto.tink.Aead
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class ParentalPinManagerImpl(
    private val dataStore: DataStore<Preferences>,
    private val aead: Aead,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val iterations: Int = DEFAULT_ITERATIONS,
    private val secureRandom: SecureRandom = SecureRandom(),
    private val json: Json = DEFAULT_JSON
) : ParentalPinManager {

    @Serializable
    private data class StoredPinRecord(
        val version: Int = 1,
        val iterations: Int,
        val saltBase64: String,
        val hashBase64: String
    )

    override suspend fun isPinSet(): Boolean {
        return withContext(ioDispatcher) {
            val encoded = try {
                dataStore.data.first()[PIN_PREF_KEY]
            } catch (e: IOException) {
                throw SecurityStorageException(
                    message = "Failed to read parental PIN state from storage",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }
            !encoded.isNullOrBlank()
        }
    }

    override suspend fun setPin(pin: String) {
        require(VALID_PIN_REGEX.matches(pin)) { "Parental PIN must be 4 to 8 digits" }
        withContext(ioDispatcher) {
            val salt = ByteArray(SALT_BYTES)
            secureRandom.nextBytes(salt)
            val hash = deriveKey(pin, salt, iterations)
            val recordBytes = try {
                val record = StoredPinRecord(
                    version = 1,
                    iterations = iterations,
                    saltBase64 = Base64.getEncoder().encodeToString(salt),
                    hashBase64 = Base64.getEncoder().encodeToString(hash)
                )
                json.encodeToString(record).toByteArray(Charsets.UTF_8)
            } finally {
                salt.fill(0)
                hash.fill(0)
            }

            val encrypted = try {
                aead.encrypt(recordBytes, PIN_AAD)
            } catch (e: KeystoreUnavailableException) {
                throw SecurityStorageException(
                    message = "Secure keystore is unavailable while saving parental PIN",
                    reason = SecurityStorageException.Reason.KEYSTORE_UNAVAILABLE,
                    cause = e
                )
            } catch (e: GeneralSecurityException) {
                throw SecurityStorageException(
                    message = "Failed to encrypt parental PIN record",
                    reason = SecurityStorageException.Reason.ENCRYPTION_FAILED,
                    cause = e
                )
            } finally {
                recordBytes.fill(0)
            }

            val encoded = Base64.getEncoder().encodeToString(encrypted)
            try {
                dataStore.edit { prefs ->
                    prefs[PIN_PREF_KEY] = encoded
                }
            } catch (e: IOException) {
                throw SecurityStorageException(
                    message = "Failed to persist encrypted parental PIN",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }
        }
    }

    override suspend fun verifyPin(pin: String): Boolean {
        if (!VALID_PIN_REGEX.matches(pin)) return false
        return withContext(ioDispatcher) {
            val encoded = try {
                dataStore.data.first()[PIN_PREF_KEY]
            } catch (e: IOException) {
                throw SecurityStorageException(
                    message = "Failed to read parental PIN from storage",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            } ?: return@withContext false

            if (encoded.isBlank()) return@withContext false

            val cipherBytes = try {
                Base64.getDecoder().decode(encoded)
            } catch (e: IllegalArgumentException) {
                throw SecurityStorageException(
                    message = "Stored parental PIN payload is not valid Base64",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }

            val plaintext = try {
                aead.decrypt(cipherBytes, PIN_AAD)
            } catch (e: KeystoreUnavailableException) {
                throw SecurityStorageException(
                    message = "Secure keystore is unavailable while verifying parental PIN",
                    reason = SecurityStorageException.Reason.KEYSTORE_UNAVAILABLE,
                    cause = e
                )
            } catch (e: GeneralSecurityException) {
                throw SecurityStorageException(
                    message = "Failed to decrypt parental PIN record",
                    reason = SecurityStorageException.Reason.DECRYPTION_FAILED,
                    cause = e
                )
            }

            val record = try {
                json.decodeFromString<StoredPinRecord>(plaintext.toString(Charsets.UTF_8))
            } catch (e: SerializationException) {
                throw SecurityStorageException(
                    message = "Stored parental PIN record is malformed",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            } catch (e: IllegalArgumentException) {
                throw SecurityStorageException(
                    message = "Stored parental PIN record is invalid",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            } finally {
                plaintext.fill(0)
            }

            if (record.iterations <= 0) {
                throw SecurityStorageException(
                    message = "Stored parental PIN iteration count is invalid",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA
                )
            }

            val salt = try {
                Base64.getDecoder().decode(record.saltBase64)
            } catch (e: IllegalArgumentException) {
                throw SecurityStorageException(
                    message = "Stored parental PIN salt is corrupt",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }
            val expectedHash = try {
                Base64.getDecoder().decode(record.hashBase64)
            } catch (e: IllegalArgumentException) {
                throw SecurityStorageException(
                    message = "Stored parental PIN hash is corrupt",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }

            if (salt.isEmpty() || expectedHash.isEmpty()) {
                throw SecurityStorageException(
                    message = "Stored parental PIN cryptographic material is empty",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA
                )
            }

            val candidateHash = deriveKey(pin, salt, record.iterations)
            try {
                MessageDigest.isEqual(expectedHash, candidateHash)
            } finally {
                salt.fill(0)
                expectedHash.fill(0)
                candidateHash.fill(0)
            }
        }
    }

    override suspend fun clearPin() {
        withContext(ioDispatcher) {
            try {
                dataStore.edit { prefs ->
                    prefs.remove(PIN_PREF_KEY)
                }
            } catch (e: IOException) {
                throw SecurityStorageException(
                    message = "Failed to clear parental PIN from storage",
                    reason = SecurityStorageException.Reason.CORRUPT_DATA,
                    cause = e
                )
            }
        }
    }

    private fun deriveKey(pin: String, salt: ByteArray, iterationCount: Int): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterationCount, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(spec).encoded
        } catch (e: GeneralSecurityException) {
            throw SecurityStorageException(
                message = "Unable to derive parental PIN key",
                reason = SecurityStorageException.Reason.ENCRYPTION_FAILED,
                cause = e
            )
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    companion object {
        const val DEFAULT_ITERATIONS = 120_000
        private const val SALT_BYTES = 16
        private const val KEY_LENGTH_BITS = 256
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        private val VALID_PIN_REGEX = Regex("^\\d{4,8}$")
        private val PIN_PREF_KEY = stringPreferencesKey("parental_pin_record_v1")
        private val PIN_AAD = "luminatv.parental_pin.v1".toByteArray(Charsets.UTF_8)
        private val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

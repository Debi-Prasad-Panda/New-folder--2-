package com.luminatv.app.core.security

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.google.crypto.tink.Aead
import com.luminatv.app.core.model.ProfileSecret
import java.io.File
import java.security.GeneralSecurityException
import java.security.Security
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CredentialVaultTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var dataStoreFile: File
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var aead: SafeLazyAead
    private lateinit var vault: CredentialVaultImpl

    @Before
    fun setUp() {
        // Robolectric installs Conscrypt at position 1, whose OpenSSLX509Certificate.verify
        // fails JDK JarVerifier's built-in JCE cert check on JVM unit tests.
        Security.removeProvider("Conscrypt")
        context = ApplicationProvider.getApplicationContext()
        dataStoreFile = tempFolder.newFile("test_vault.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(
            produceFile = { dataStoreFile }
        )
        aead = SafeLazyAead(
            appContext = context,
            keysetName = "test_vault_keyset_${System.nanoTime()}",
            prefFileName = "test_vault_prefs_${System.nanoTime()}"
        )
        vault = CredentialVaultImpl(dataStore = dataStore, aead = aead)
    }

    @Test
    fun saveAndGetSecret_roundTripsAllProfileSecretFields() = runTest {
        val secret = ProfileSecret(
            apiKey = "sk-live-india-99887766",
            username = "viewer_in_01",
            password = "p@ss!word#2026₹",
            customHeaders = mapOf(
                "User-Agent" to "LuminaTV/1.0",
                "Referer" to "https://stream.example.in/"
            )
        )

        vault.saveSecret("profile-1", secret)
        val loaded = vault.getSecret("profile-1")

        assertEquals(secret, loaded)
    }

    @Test
    fun getSecret_returnsNullWhenMissingOrBlankProfileId() = runTest {
        assertNull(vault.getSecret("non-existent"))
        assertNull(vault.getSecret(""))
        assertNull(vault.getSecret("   "))
    }

    @Test
    fun saveSecret_rejectsBlankProfileId() = runTest {
        try {
            vault.saveSecret("   ", ProfileSecret(apiKey = "secret-key"))
            fail("Expected IllegalArgumentException for blank profileId")
        } catch (expected: IllegalArgumentException) {
            assertFalse(expected.message.orEmpty().contains("secret-key"))
        }
    }

    @Test
    fun deleteSecret_removesStoredEntryAndAllowsReSave() = runTest {
        val secret = ProfileSecret(apiKey = "token-abc")
        vault.saveSecret("profile-del", secret)
        assertEquals(secret, vault.getSecret("profile-del"))

        vault.deleteSecret("profile-del")
        assertNull(vault.getSecret("profile-del"))

        val updated = ProfileSecret(apiKey = "token-xyz")
        vault.saveSecret("profile-del", updated)
        assertEquals(updated, vault.getSecret("profile-del"))
    }

    @Test
    fun storedValueInDataStore_isEncryptedAndDoesNotContainPlaintextSecrets() = runTest {
        val secret = ProfileSecret(
            apiKey = "super_secret_api_key_918273",
            username = "secret_user_alpha",
            password = "secret_password_omega",
            customHeaders = mapOf("X-Token" to "header_secret_42")
        )
        vault.saveSecret("profile-enc", secret)

        val stored = dataStore.data.first()[stringPreferencesKey("secret_profile-enc")]
        assertNotNull(stored)
        val raw = stored!!
        assertFalse(raw.contains("super_secret_api_key_918273"))
        assertFalse(raw.contains("secret_user_alpha"))
        assertFalse(raw.contains("secret_password_omega"))
        assertFalse(raw.contains("header_secret_42"))
    }

    @Test
    fun saveSecret_withSamePlaintextProducesDistinctCiphertexts() = runTest {
        val secret = ProfileSecret(apiKey = "identical-api-key")
        vault.saveSecret("profile-iv-1", secret)
        val firstCipher = dataStore.data.first()[stringPreferencesKey("secret_profile-iv-1")]

        vault.saveSecret("profile-iv-1", secret)
        val secondCipher = dataStore.data.first()[stringPreferencesKey("secret_profile-iv-1")]

        assertNotNull(firstCipher)
        assertNotNull(secondCipher)
        assertNotEquals(firstCipher, secondCipher)
    }

    @Test
    fun getSecret_withSwappedCiphertextBetweenProfiles_throwsSecurityStorageException() = runTest {
        val secret = ProfileSecret(apiKey = "bound-to-profile-a")
        vault.saveSecret("profile-a", secret)
        val cipherA = dataStore.data.first()[stringPreferencesKey("secret_profile-a")]!!

        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("secret_profile-b")] = cipherA
        }

        try {
            vault.getSecret("profile-b")
            fail("Expected SecurityStorageException due to AAD mismatch")
        } catch (expected: SecurityStorageException) {
            assertEquals(SecurityStorageException.Reason.DECRYPTION_FAILED, expected.reason)
            assertFalse(expected.message.orEmpty().contains("bound-to-profile-a"))
        }
    }

    @Test
    fun getSecret_withCorruptBase64OrTamperedCiphertext_throwsAndDeleteRecovers() = runTest {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("secret_corrupt")] = "!!!not-base64!!!"
        }

        try {
            vault.getSecret("corrupt")
            fail("Expected SecurityStorageException for invalid Base64")
        } catch (expected: SecurityStorageException) {
            assertEquals(SecurityStorageException.Reason.CORRUPT_DATA, expected.reason)
        }

        vault.deleteSecret("corrupt")
        assertNull(vault.getSecret("corrupt"))
    }

    @Test
    fun saveAndGet_whenAeadThrows_surfacesTypedSecurityStorageExceptionWithoutSecrets() = runTest {
        val unavailableAead = SafeLazyAead(
            aeadFactory = { throw GeneralSecurityException("Keystore broken") }
        )
        val brokenVault = CredentialVaultImpl(dataStore = dataStore, aead = unavailableAead)

        try {
            brokenVault.saveSecret("p-err", ProfileSecret(apiKey = "top_secret_99"))
            fail("Expected KEYSTORE_UNAVAILABLE")
        } catch (expected: SecurityStorageException) {
            assertEquals(SecurityStorageException.Reason.KEYSTORE_UNAVAILABLE, expected.reason)
            assertFalse(expected.message.orEmpty().contains("top_secret_99"))
        }

        val failingEncryptAead = object : Aead {
            override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): ByteArray {
                throw GeneralSecurityException("Encrypt failed")
            }

            override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray {
                throw GeneralSecurityException("Decrypt failed")
            }
        }
        val failingVault = CredentialVaultImpl(dataStore = dataStore, aead = failingEncryptAead)
        try {
            failingVault.saveSecret("p-err2", ProfileSecret(password = "secret_pw_123"))
            fail("Expected ENCRYPTION_FAILED")
        } catch (expected: SecurityStorageException) {
            assertEquals(SecurityStorageException.Reason.ENCRYPTION_FAILED, expected.reason)
            assertFalse(expected.message.orEmpty().contains("secret_pw_123"))
        }
    }

    @Test
    fun keysetPersistsAcrossManagerReinstantiation_inRobolectric() = runTest {
        val keysetName = "persistent_keyset_${System.nanoTime()}"
        val prefFileName = "persistent_prefs_${System.nanoTime()}"
        val persistFile = tempFolder.newFile("persist_vault_${System.nanoTime()}.preferences_pb")
        val secret = ProfileSecret(apiKey = "persisted-key-123", username = "u1", password = "p1")

        val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dataStore1 = PreferenceDataStoreFactory.create(
            scope = scope1,
            produceFile = { persistFile }
        )
        val vault1 = CredentialVaultImpl(
            dataStore = dataStore1,
            aead = SafeLazyAead(context, keysetName, prefFileName)
        )
        vault1.saveSecret("profile-persist", secret)
        (scope1.coroutineContext[Job] as Job).cancelAndJoin()

        val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore2 = PreferenceDataStoreFactory.create(
                scope = scope2,
                produceFile = { persistFile }
            )
            val vault2 = CredentialVaultImpl(
                dataStore = dataStore2,
                aead = SafeLazyAead(context, keysetName, prefFileName)
            )

            assertEquals(secret, vault2.getSecret("profile-persist"))
            assertTrue(persistFile.exists())
        } finally {
            (scope2.coroutineContext[Job] as Job).cancelAndJoin()
        }
    }
}

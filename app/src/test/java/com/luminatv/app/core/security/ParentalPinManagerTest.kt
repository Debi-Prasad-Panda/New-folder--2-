package com.luminatv.app.core.security

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.Security
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
class ParentalPinManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataStoreFile: File
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var pinManager: ParentalPinManagerImpl

    @Before
    fun setUp() {
        Security.removeProvider("Conscrypt")
        val context = ApplicationProvider.getApplicationContext<Context>()
        dataStoreFile = tempFolder.newFile("test_pin.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(produceFile = { dataStoreFile })
        val aead = SafeLazyAead(
            appContext = context,
            keysetName = "test_pin_keyset_${System.nanoTime()}",
            prefFileName = "test_pin_prefs_${System.nanoTime()}"
        )
        pinManager = ParentalPinManagerImpl(
            dataStore = dataStore,
            aead = aead
        )
    }

    @Test
    fun isPinSet_falseInitially_trueAfterSetPin_falseAfterClearPin() = runTest {
        assertFalse(pinManager.isPinSet())

        pinManager.setPin("2580")
        assertTrue(pinManager.isPinSet())

        pinManager.clearPin()
        assertFalse(pinManager.isPinSet())
    }

    @Test
    fun verifyPin_returnsFalseWhenNoPinIsSet() = runTest {
        assertFalse(pinManager.verifyPin("1234"))
    }

    @Test
    fun setPin_andVerifyPin_supports4To8DigitPins() = runTest {
        val validPins = listOf("0000", "1234", "987654", "01234567")
        for (pin in validPins) {
            pinManager.setPin(pin)
            assertTrue("Expected $pin to verify", pinManager.verifyPin(pin))
            assertFalse(pinManager.verifyPin("9999"))
        }
    }

    @Test
    fun verifyPin_returnsFalseForWrongPinAndMalformedInputs() = runTest {
        pinManager.setPin("4321")

        assertFalse(pinManager.verifyPin("1234"))
        assertFalse(pinManager.verifyPin(""))
        assertFalse(pinManager.verifyPin("432"))
        assertFalse(pinManager.verifyPin("432109876"))
        assertFalse(pinManager.verifyPin("43ab"))
    }

    @Test
    fun setPin_rejectsInvalidPinsWithoutLeakingPinInMessage() = runTest {
        val invalidPins = listOf("", "   ", "123", "123456789", "12ab", "12 34")
        for (invalid in invalidPins) {
            try {
                pinManager.setPin(invalid)
                fail("Expected IllegalArgumentException for '$invalid'")
            } catch (expected: IllegalArgumentException) {
                if (invalid.isNotBlank()) {
                    assertFalse(expected.message.orEmpty().contains(invalid))
                }
            }
        }
    }

    @Test
    fun setPin_generatesDistinctCiphertextsAndDoesNotStoreRawPin() = runTest {
        pinManager.setPin("7531")
        val firstRaw = dataStore.data.first()[stringPreferencesKey("parental_pin_record_v1")]
        assertNotNull(firstRaw)
        assertFalse(firstRaw!!.contains("7531"))

        pinManager.setPin("7531")
        val secondRaw = dataStore.data.first()[stringPreferencesKey("parental_pin_record_v1")]
        assertNotNull(secondRaw)
        assertNotEquals(firstRaw, secondRaw)
        assertTrue(pinManager.verifyPin("7531"))
    }

    @Test
    fun setPin_overwritesExistingPinCleanly() = runTest {
        pinManager.setPin("1111")
        assertTrue(pinManager.verifyPin("1111"))

        pinManager.setPin("2222")
        assertFalse(pinManager.verifyPin("1111"))
        assertTrue(pinManager.verifyPin("2222"))
    }

    @Test
    fun verifyPin_withCorruptCiphertext_throwsSecurityStorageException_andClearPinRecovers() = runTest {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("parental_pin_record_v1")] = "corrupt-not-base64!!"
        }

        try {
            pinManager.verifyPin("1234")
            fail("Expected SecurityStorageException for corrupt PIN data")
        } catch (expected: SecurityStorageException) {
            assertEquals(SecurityStorageException.Reason.CORRUPT_DATA, expected.reason)
        }

        pinManager.clearPin()
        assertFalse(pinManager.isPinSet())
        assertFalse(pinManager.verifyPin("1234"))
    }
}

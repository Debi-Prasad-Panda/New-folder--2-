package com.luminatv.app.core.security

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luminatv.app.core.model.ProfileSecret
import java.security.Security
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SecurityModuleTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        Security.removeProvider("Conscrypt")
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun securityModule_providesDistinctWorkingVaultAndPinManagers() = runTest {
        val aead = SecurityModule.provideAead(context)
        val vaultStore = SecurityModule.provideVaultDataStore(context)
        val pinStore = SecurityModule.providePinDataStore(context)

        val vault = SecurityModule.provideCredentialVault(vaultStore, aead)
        val pinManager = SecurityModule.provideParentalPinManager(pinStore, aead)

        val secret = ProfileSecret(apiKey = "module-test-key", username = "u", password = "p")
        vault.saveSecret("module-profile", secret)
        assertEquals(secret, vault.getSecret("module-profile"))
        vault.deleteSecret("module-profile")

        assertFalse(pinManager.isPinSet())
        pinManager.setPin("2468")
        assertTrue(pinManager.isPinSet())
        assertTrue(pinManager.verifyPin("2468"))
        pinManager.clearPin()
        assertFalse(pinManager.isPinSet())
    }
}

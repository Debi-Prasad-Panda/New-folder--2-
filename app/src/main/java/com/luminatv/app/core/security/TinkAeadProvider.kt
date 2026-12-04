package com.luminatv.app.core.security

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplate
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

internal class KeystoreUnavailableException(
    message: String,
    cause: Throwable? = null
) : GeneralSecurityException(message, cause)

internal class SafeLazyAead(
    private val aeadFactory: () -> Aead
) : Aead {

    constructor(
        appContext: Context,
        keysetName: String = KEYSET_NAME,
        prefFileName: String = PREF_FILE_NAME,
        masterKeyUri: String = MASTER_KEY_URI
    ) : this(
        aeadFactory = {
            createAndroidKeysetAead(
                appContext = appContext.applicationContext,
                keysetName = keysetName,
                prefFileName = prefFileName,
                masterKeyUri = masterKeyUri
            )
        }
    )

    private val lock = Any()

    @Volatile
    private var delegate: Aead? = null

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): ByteArray {
        return getOrInitDelegate().encrypt(plaintext, associatedData)
    }

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray {
        return getOrInitDelegate().decrypt(ciphertext, associatedData)
    }

    private fun getOrInitDelegate(): Aead {
        delegate?.let { return it }
        synchronized(lock) {
            delegate?.let { return it }
            val created = try {
                aeadFactory()
            } catch (e: GeneralSecurityException) {
                throw KeystoreUnavailableException("Unable to initialize Tink AEAD keyset", e)
            } catch (e: IOException) {
                throw KeystoreUnavailableException("Unable to read or write Tink AEAD keyset", e)
            } catch (e: ProviderException) {
                throw KeystoreUnavailableException("Android Keystore provider unavailable", e)
            }
            delegate = created
            return created
        }
    }

    companion object {
        const val KEYSET_NAME = "luminatv_master_keyset"
        const val PREF_FILE_NAME = "luminatv_tink_keyset_prefs"
        const val MASTER_KEY_URI = "android-keystore://luminatv_master_key"

        private fun createAndroidKeysetAead(
            appContext: Context,
            keysetName: String,
            prefFileName: String,
            masterKeyUri: String
        ): Aead {
            AeadConfig.register()
            val manager = AndroidKeysetManager.Builder()
                .withSharedPref(appContext, keysetName, prefFileName)
                .withKeyTemplate(KeyTemplate.createFrom(PredefinedAeadParameters.AES256_GCM))
                .withMasterKeyUri(masterKeyUri)
                .build()
            return manager.keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        }
    }
}

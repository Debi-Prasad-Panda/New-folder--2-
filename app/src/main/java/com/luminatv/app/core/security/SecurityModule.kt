package com.luminatv.app.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.google.crypto.tink.Aead
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
internal annotation class VaultDataStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
internal annotation class PinDataStore

@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {

    private const val VAULT_DATASTORE_NAME = "luminatv_credential_vault"
    private const val PIN_DATASTORE_NAME = "luminatv_parental_pin"

    @Provides
    @Singleton
    fun provideAead(@ApplicationContext context: Context): Aead {
        return SafeLazyAead(context)
    }

    @Provides
    @Singleton
    @VaultDataStore
    fun provideVaultDataStore(@ApplicationContext context: Context): DataStore<Preferences> {
        return PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { context.preferencesDataStoreFile(VAULT_DATASTORE_NAME) }
        )
    }

    @Provides
    @Singleton
    @PinDataStore
    fun providePinDataStore(@ApplicationContext context: Context): DataStore<Preferences> {
        return PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { context.preferencesDataStoreFile(PIN_DATASTORE_NAME) }
        )
    }

    @Provides
    @Singleton
    fun provideCredentialVault(
        @VaultDataStore dataStore: DataStore<Preferences>,
        aead: Aead
    ): CredentialVault {
        return CredentialVaultImpl(
            dataStore = dataStore,
            aead = aead
        )
    }

    @Provides
    @Singleton
    fun provideParentalPinManager(
        @PinDataStore dataStore: DataStore<Preferences>,
        aead: Aead
    ): ParentalPinManager {
        return ParentalPinManagerImpl(
            dataStore = dataStore,
            aead = aead
        )
    }
}

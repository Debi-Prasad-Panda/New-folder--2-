package com.luminatv.app.data.classifier

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ClassifierModule {
    @Binds
    @Singleton
    abstract fun bindLanguageResolver(impl: DefaultLanguageResolver): LanguageResolver
}

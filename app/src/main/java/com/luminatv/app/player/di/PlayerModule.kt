package com.luminatv.app.player.di

import com.luminatv.app.player.engine.Media3PlayerController
import com.luminatv.app.player.engine.PlayerController
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PlayerModule {

    @Binds
    @Singleton
    abstract fun bindPlayerController(impl: Media3PlayerController): PlayerController
}

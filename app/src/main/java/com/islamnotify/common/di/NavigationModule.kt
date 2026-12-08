package com.islamnotify.common.di

import com.islamnotify.common.navigation.DeepLinkHandler
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds

/** Declares the deep-link handler set so it's valid even when no feature contributes one. */
@Module
@InstallIn(SingletonComponent::class)
abstract class NavigationModule {
    @Multibinds
    abstract fun deepLinkHandlers(): Set<DeepLinkHandler>
}
